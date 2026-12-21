package com.exec.api.gateway.service;

import com.exec.api.gateway.dto.ApiKeyDto;
import com.exec.api.gateway.exception.ApiKeyExpiredException;
import com.exec.api.gateway.exception.ApiKeyInactiveException;
import com.exec.api.gateway.exception.ApiKeyNotFoundException;
import com.exec.api.gateway.exception.ServiceUnavailableException;
import com.exec.api.gateway.security.SecurityLayerConfig;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.exec.common.dto.ApiResponse;
import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.data.redis.core.ReactiveRedisTemplate;
import org.springframework.http.HttpStatusCode;
import org.springframework.stereotype.Service;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientRequestException;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.util.Map;

@Service
@Slf4j
public class ApiKeyCacheService {

    private static final String API_KEY_CACHE_PREFIX = "api_key:";
    private static final String SERVICE_UNAVAILABLE_MESSAGE = "API Key Service is temporarily unavailable. Please try again later.";

    private final ReactiveRedisTemplate<String, Object> reactiveRedisTemplate;
    private final ObjectMapper objectMapper;
    private final SecurityLayerConfig securityConfig;
    private WebClient webClient;
    @Value("${services.api-key-service.url:http://localhost:18081}")
    private String apiKeyServiceUrl;

    public ApiKeyCacheService(ReactiveRedisTemplate<String, Object> reactiveRedisTemplate,
                              ObjectMapper objectMapper,
                              SecurityLayerConfig securityConfig) {
        this.reactiveRedisTemplate = reactiveRedisTemplate;
        this.objectMapper = objectMapper;
        this.securityConfig = securityConfig;
    }

    @PostConstruct
    public void initWebClient() {
        this.webClient = WebClient.builder()
                .baseUrl(apiKeyServiceUrl)
                .defaultHeader("Content-Type", "application/json")
                .build();
    }

    public Mono<ApiKeyDto> findByAccessKey(String accessKey) {

        String cacheKey = API_KEY_CACHE_PREFIX + accessKey;

        return reactiveRedisTemplate.opsForValue().get(cacheKey)
                .map(this::convertToApiKeyDto)
                .switchIfEmpty(
                        // 캐시 미스 시 API Key 서비스에서 조회
                        loadFromApiKeyService(accessKey)
                                .flatMap(apiKey ->
                                        // 캐시에 저장 후 반환 (SecurityLayerConfig 의 timestamp-tolerance-seconds 값 사용)
                                        reactiveRedisTemplate.opsForValue()
                                                .set(cacheKey, apiKey, Duration.ofSeconds(
                                                        securityConfig.getAuthentication().getApiKey().getTimestampToleranceSeconds()))
                                                .then(Mono.just(apiKey))
                                )
                )
                .doOnNext(apiKey -> {
                    log.debug("API key found for access key: {}", accessKey);
                    log.debug("Client ID: {}, API Key ID: {}", apiKey.getClientId(), apiKey.getId());
                })
                .doOnError(error -> {
                    log.error("Failed to find API key for access key: {}", accessKey, error);
                });
    }

    // API Key 서비스에서 조회
    private Mono<ApiKeyDto> loadFromApiKeyService(String accessKey) {
        return webClient.get()
                .uri("/api/v1/api-keys/access/{accessKey}", accessKey)
                .retrieve()
                .onStatus(HttpStatusCode::isError, response -> response.bodyToMono(String.class)
                        .defaultIfEmpty("")
                        .flatMap(errorBody -> {
                            log.warn("API Key Service returned {} for access key {}: {}", response.statusCode(), accessKey, errorBody);
                            return Mono.error(toLookupFailure(response.statusCode(), errorMessageOf(errorBody)));
                        }))
                .bodyToMono(new ParameterizedTypeReference<ApiResponse<ApiKeyDto>>() {
                })
                .flatMap(response -> {
                    ApiKeyDto data = response.getData();
                    if (data != null) {
                        return Mono.just(data);
                    }
                    if (response.getErrorMessage() != null) {
                        log.warn("API Key Service returned error for access key {}: {}", accessKey, response.getErrorMessage());
                        return Mono.<ApiKeyDto>error(toLookupFailure(HttpStatusCode.valueOf(400), response.getErrorMessage()));
                    }
                    log.warn("API Key Service returned null data for access key: {}", accessKey);
                    return Mono.<ApiKeyDto>empty();
                })
                // 연결 실패·타임아웃: 키가 없는 것이 아니라 확인할 수 없는 것이다
                .onErrorMap(WebClientRequestException.class,
                        e -> new ServiceUnavailableException(SERVICE_UNAVAILABLE_MESSAGE, e));
    }

    /**
     * 조회 실패를 원인별 예외로 바꾼다.
     * 5xx 는 서비스 장애(503), 그 밖에는 api-key-service 가 알려 준 사유(비활성, 만료, 없음)를 따른다.
     */
    private RuntimeException toLookupFailure(HttpStatusCode status, String errorMessage) {
        if (status.is5xxServerError()) {
            return new ServiceUnavailableException(SERVICE_UNAVAILABLE_MESSAGE);
        }
        String lower = errorMessage == null ? "" : errorMessage.toLowerCase();
        if (lower.contains("not active")) {
            return new ApiKeyInactiveException("API key is not active");
        }
        if (lower.contains("expired")) {
            return new ApiKeyExpiredException("API key has expired");
        }
        return new ApiKeyNotFoundException("API key not found");
    }

    private String errorMessageOf(String body) {
        try {
            return objectMapper.readTree(body).path("errorMessage").asText("");
        } catch (Exception e) {
            return "";
        }
    }

    private ApiKeyDto convertToApiKeyDto(Object data) {
        if (data == null) {
            return null;
        }

        try {
            // 이미 ApiKeyDto 인 경우
            if (data instanceof ApiKeyDto) {
                return (ApiKeyDto) data;
            }

            // Redis 에서 가져온 데이터를 ObjectMapper 로 변환
            if (data instanceof Map) {
                return objectMapper.convertValue(data, ApiKeyDto.class);
            }

            log.warn("Unknown data type for conversion: {}", data.getClass().getName());
            return null;

        } catch (Exception e) {
            log.error("Failed to convert data to ApiKeyDto: {}", data, e);
            return null;
        }
    }

}