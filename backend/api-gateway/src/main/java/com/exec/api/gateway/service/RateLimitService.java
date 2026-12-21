package com.exec.api.gateway.service;

import com.exec.api.gateway.security.SecurityLayerConfig;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.time.Duration;

/**
 * 키 등급별 분당 요청 한도 (고정 창).
 * <p>
 * Redis 의 {@code ratelimit:{accessKey}:{분}} 카운터를 INCR 한다. 분은 epoch 초를 60 으로 나눈 값이라
 * 같은 Redis 를 쓰는 게이트웨이들이 한 카운터를 함께 센다. 카운터는 처음 만들 때 60 초 뒤 만료시킨다.
 * <p>
 * Redis 에 닿지 못하면 요청을 통과시킨다(한도보다 가용성). 이때는 한도 헤더도 붙지 않는다.
 */
@Service
@Slf4j
public class RateLimitService {

    public static final String KEY_PREFIX = "ratelimit:";
    public static final long WINDOW_SECONDS = 60;

    private final ReactiveStringRedisTemplate redisTemplate;
    private final SecurityLayerConfig securityConfig;

    public RateLimitService(ReactiveStringRedisTemplate redisTemplate, SecurityLayerConfig securityConfig) {
        this.redisTemplate = redisTemplate;
        this.securityConfig = securityConfig;
    }

    /**
     * 요청 하나를 세고 판정한다. 한도 검사가 꺼져 있거나 Redis 에 닿지 못하면 빈 Mono.
     */
    public Mono<Decision> check(String accessKey, String tier) {
        SecurityLayerConfig.Authentication.APIKey.RateLimit config =
                securityConfig.getAuthentication().getApiKey().getRateLimit();
        if (!config.isEnabled()) {
            return Mono.empty();
        }
        int limit = config.limitFor(tier);
        long nowSeconds = System.currentTimeMillis() / 1000;
        String key = KEY_PREFIX + accessKey + ":" + (nowSeconds / WINDOW_SECONDS);

        return redisTemplate.opsForValue().increment(key)
                .flatMap(count -> count == 1
                        ? redisTemplate.expire(key, Duration.ofSeconds(WINDOW_SECONDS)).thenReturn(count)
                        : Mono.just(count))
                .map(count -> decide(limit, count, nowSeconds))
                .onErrorResume(error -> {
                    log.warn("Rate limit check failed, allowing the request: accessKey={}, error={}",
                            accessKey, error.getMessage());
                    return Mono.empty();
                });
    }

    static Decision decide(int limit, long count, long nowSeconds) {
        return new Decision(count <= limit, limit, Math.max(0, limit - count),
                WINDOW_SECONDS - (nowSeconds % WINDOW_SECONDS));
    }

    /**
     * @param allowed           한도 안인가
     * @param limit             이 키의 분당 한도
     * @param remaining         이번 창에서 남은 요청 수
     * @param retryAfterSeconds 창이 끝날 때까지 남은 초 (1~60)
     */
    public record Decision(boolean allowed, int limit, long remaining, long retryAfterSeconds) {
    }
}
