package com.exec.api.gateway.service;

import com.exec.api.gateway.security.SecurityLayerConfig;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RateLimitServiceTest {

    @Test
    void theRequestThatReachesTheLimitPassesAndTheNextOneDoesNot() {
        RateLimitService.Decision last = RateLimitService.decide(5, 5, 120);
        assertTrue(last.allowed());
        assertEquals(0, last.remaining());

        RateLimitService.Decision over = RateLimitService.decide(5, 6, 120);
        assertFalse(over.allowed());
        assertEquals(0, over.remaining());
        assertEquals(5, over.limit());
    }

    @Test
    void retryAfterIsTheTimeLeftInTheMinute() {
        assertEquals(60, RateLimitService.decide(5, 6, 120).retryAfterSeconds());
        assertEquals(1, RateLimitService.decide(5, 6, 179).retryAfterSeconds());
    }

    @Test
    void aMissingOrUnknownTierGetsTheBasicLimit() {
        SecurityLayerConfig.Authentication.APIKey.RateLimit config = new SecurityLayerConfig.Authentication.APIKey.RateLimit();
        assertEquals(60, config.limitFor(null));
        assertEquals(60, config.limitFor("GOLD"));
        assertEquals(1000, config.limitFor("premium"));
        assertEquals(5000, config.limitFor("ENTERPRISE"));
    }
}
