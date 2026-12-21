package com.exec.api.gateway.filter;

import com.exec.api.gateway.constants.ExchangeAttributes;
import com.exec.api.gateway.security.SecurityLayerConfig;
import com.exec.common.exception.ErrorCode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.core.io.buffer.DataBufferLimitException;
import org.springframework.core.io.buffer.DataBufferUtils;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.http.server.reactive.ServerHttpRequestDecorator;
import org.springframework.http.server.reactive.ServerHttpResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.util.Optional;

/**
 * Request Body 캐싱 필터
 * <p>
 * Body 는 한 번만 읽을 수 있으므로 가장 먼저 읽어 ExchangeAttributes.REQUEST_BODY 에 넣어 두고,
 * 서명 검증과 로깅, 라우팅이 같은 내용을 쓰게 한다.
 * <p>
 * Content-Length 가 없는 chunked 요청도 읽는다. 읽지 않으면 서명이 빈 Body 로 검증되어,
 * 서명과 무관한 Body 가 downstream 으로 넘어간다.
 * 메모리에 올리는 크기는 max-request-size 로 제한하고, 넘으면 413 으로 거절한다.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class RequestBodyCacheFilter implements GlobalFilter, Ordered {

    private final SecurityLayerConfig securityConfig;

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        ServerHttpRequest request = exchange.getRequest();
        HttpHeaders headers = request.getHeaders();
        long contentLength = headers.getContentLength();
        int maxSize = securityConfig.getPreValidation().getInputValidation().getMaxRequestSize();

        boolean hasBody = contentLength > 0
                || (contentLength < 0 && headers.containsKey(HttpHeaders.TRANSFER_ENCODING));
        if (!hasBody) {
            exchange.getAttributes().put(ExchangeAttributes.REQUEST_BODY, "");
            return chain.filter(exchange);
        }
        // Content-Length 가 한도를 넘어도 여기서 바로 끊지 않는다. Body 를 보내는 도중에 연결이 끊기면
        // 클라이언트는 413 응답을 읽지 못한다. 한도까지만 읽고 거절한다.
        return DataBufferUtils.join(request.getBody(), maxSize)
                .map(RequestBodyCacheFilter::toBytes)
                .defaultIfEmpty(new byte[0])
                .map(Optional::of)
                .onErrorResume(DataBufferLimitException.class, e -> Mono.just(Optional.empty()))
                .flatMap(body -> body.isEmpty()
                        ? rejectTooLarge(exchange)
                        : continueWithCachedBody(exchange, chain, body.get()));
    }

    private static byte[] toBytes(DataBuffer dataBuffer) {
        try {
            byte[] bytes = new byte[dataBuffer.readableByteCount()];
            dataBuffer.read(bytes);
            return bytes;
        } finally {
            DataBufferUtils.release(dataBuffer);
        }
    }

    private Mono<Void> continueWithCachedBody(ServerWebExchange exchange, GatewayFilterChain chain, byte[] bytes) {
        exchange.getAttributes().put(ExchangeAttributes.REQUEST_BODY, new String(bytes, StandardCharsets.UTF_8));
        log.debug("Request body cached: {} bytes", bytes.length);

        // Body 를 다시 읽을 수 있도록 Request 재구성
        ServerHttpRequest mutatedRequest = new ServerHttpRequestDecorator(exchange.getRequest()) {
            @Override
            public Flux<DataBuffer> getBody() {
                return Flux.defer(() -> Flux.just(exchange.getResponse().bufferFactory().wrap(bytes)));
            }
        };
        return chain.filter(exchange.mutate().request(mutatedRequest).build());
    }

    private Mono<Void> rejectTooLarge(ServerWebExchange exchange) {
        log.warn("Request body exceeds max-request-size: {} {}", exchange.getRequest().getMethod(), exchange.getRequest().getPath());
        ServerHttpResponse response = exchange.getResponse();
        response.setStatusCode(HttpStatus.PAYLOAD_TOO_LARGE);
        response.getHeaders().setContentType(MediaType.APPLICATION_JSON);
        // 읽지 않은 Body 가 남은 연결은 재사용할 수 없다
        response.getHeaders().set(HttpHeaders.CONNECTION, "close");
        byte[] body = ("{\"errorMessage\":\"" + ErrorCode.PAYLOAD_TOO_LARGE.getMessage() + "\"}").getBytes(StandardCharsets.UTF_8);
        return response.writeWith(Mono.just(response.bufferFactory().wrap(body)));
    }

    @Override
    public int getOrder() {
        // 모든 필터 중 가장 먼저 실행 (가장 작은 Order 값)
        return Ordered.HIGHEST_PRECEDENCE;
    }
}
