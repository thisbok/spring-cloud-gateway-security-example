package com.exec.api.gateway.util;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class IpAddressUtilTest {

    @Test
    void forwardedHeadersCountOnlyBehindATrustedProxy() {
        // 신뢰하는 프록시가 없으면 헤더는 무시한다 (클라이언트가 마음대로 쓸 수 있는 값)
        assertEquals("198.51.100.7", IpAddressUtil.resolveClientIp("198.51.100.7", "203.0.113.5", null, List.of()));
        assertEquals("198.51.100.7", IpAddressUtil.resolveClientIp("198.51.100.7", "203.0.113.5", null, List.of("10.0.0.0/8")));
        // 프록시를 거쳐 온 요청: 오른쪽부터 처음 나오는, 프록시가 아닌 주소
        assertEquals("203.0.113.5", IpAddressUtil.resolveClientIp("10.0.0.2", "203.0.113.5", null, List.of("10.0.0.0/8")));
        assertEquals("203.0.113.5", IpAddressUtil.resolveClientIp("10.0.0.2", "1.2.3.4, 203.0.113.5, 10.0.0.9", null, List.of("10.0.0.0/8")));
        assertEquals("10.0.0.9", IpAddressUtil.resolveClientIp("10.0.0.2", "10.0.0.9, 10.0.0.3", null, List.of("10.0.0.0/8")));
        assertEquals("203.0.113.8", IpAddressUtil.resolveClientIp("10.0.0.2", null, "203.0.113.8", List.of("10.0.0.2")));
        assertEquals("10.0.0.2", IpAddressUtil.resolveClientIp("10.0.0.2", null, null, List.of("10.0.0.2")));
    }

    @Test
    void rulesAreASingleAddressOrACidrRange() {
        assertTrue(IpAddressUtil.matches("192.168.1.25", "192.168.1.0/24"));
        assertTrue(IpAddressUtil.matches("192.168.1.25", " 192.168.1.25 "));
        assertTrue(IpAddressUtil.matches("8.8.8.8", "0.0.0.0/0"));
        assertTrue(IpAddressUtil.matches("10.1.2.3", "10.1.2.3/32"));
        assertTrue(IpAddressUtil.matches("127.0.0.1", "::1"));

        assertFalse(IpAddressUtil.matches("192.168.2.25", "192.168.1.0/24"));
        assertFalse(IpAddressUtil.matches("10.1.2.4", "10.1.2.3/32"));
        assertFalse(IpAddressUtil.matches("1.2.3.4", "1.2.3.0/33"));
        assertFalse(IpAddressUtil.matches("1.2.3.4", "1.2.3/24"));
        assertFalse(IpAddressUtil.matches("fe80::1", "10.0.0.0/8"));
        assertFalse(IpAddressUtil.matches("1.2.3.4", ""));
    }
}
