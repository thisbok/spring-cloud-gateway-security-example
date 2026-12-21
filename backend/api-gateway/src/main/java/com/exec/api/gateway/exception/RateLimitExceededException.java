package com.exec.api.gateway.exception;

/**
 * 키 등급의 분당 요청 한도를 넘음
 */
public class RateLimitExceededException extends ApiKeyException {

    public RateLimitExceededException(String message) {
        super(message);
    }
}
