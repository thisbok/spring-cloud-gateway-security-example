package com.exec.api.gateway.util;

import lombok.experimental.UtilityClass;
import org.springframework.http.server.reactive.ServerHttpRequest;

import java.util.List;

/**
 * IP 주소 유틸리티
 * <p>
 * 클라이언트 IP 는 기본적으로 소켓의 상대 주소다. X-Forwarded-For / X-Real-IP 는 요청을 보낸 쪽이
 * 마음대로 쓸 수 있는 값이므로, 직접 연결한 상대가 신뢰하는 프록시(trusted-proxies)일 때만 읽는다.
 */
@UtilityClass
public class IpAddressUtil {

    /**
     * 클라이언트 IP 를 추출해 정규화한다.
     *
     * @param trustedProxies 신뢰하는 프록시의 IP 또는 CIDR 목록. 비어 있으면 전달 헤더를 보지 않는다.
     */
    public static String getClientIpAddressNormalized(ServerHttpRequest request, List<String> trustedProxies) {
        return normalizeIpAddress(getClientIpAddress(request, trustedProxies));
    }

    /**
     * 클라이언트 IP 를 추출한다 (정규화 없음).
     * <p>
     * 1. 직접 연결한 상대가 신뢰하는 프록시가 아니면 그 주소
     * 2. X-Forwarded-For 에서 오른쪽부터 처음 나오는, 신뢰하는 프록시가 아닌 주소
     * (왼쪽 값은 클라이언트가 지어낼 수 있다. 전부 신뢰하는 프록시면 가장 왼쪽 값)
     * 3. X-Real-IP
     * 4. 직접 연결한 상대의 주소
     */
    public static String getClientIpAddress(ServerHttpRequest request, List<String> trustedProxies) {
        String remote = request.getRemoteAddress() != null && request.getRemoteAddress().getAddress() != null
                ? request.getRemoteAddress().getAddress().getHostAddress()
                : "unknown";
        return resolveClientIp(remote,
                request.getHeaders().getFirst("X-Forwarded-For"),
                request.getHeaders().getFirst("X-Real-IP"),
                trustedProxies);
    }

    static String resolveClientIp(String remote, String forwardedFor, String realIp, List<String> trustedProxies) {
        if (trustedProxies == null || trustedProxies.isEmpty() || !matchesAny(normalizeIpAddress(remote), trustedProxies)) {
            return remote;
        }
        if (forwardedFor != null && !forwardedFor.isBlank()) {
            String[] hops = forwardedFor.split(",");
            for (int i = hops.length - 1; i >= 0; i--) {
                String hop = hops[i].trim();
                if (!hop.isEmpty() && !matchesAny(normalizeIpAddress(hop), trustedProxies)) {
                    return hop;
                }
            }
            String first = hops[0].trim();
            if (!first.isEmpty()) {
                return first;
            }
        }
        if (realIp != null && !realIp.isBlank()) {
            return realIp.trim();
        }
        return remote;
    }

    /**
     * IP 가 규칙 목록 중 하나에 맞는지 확인한다. 규칙은 IP 하나 또는 IPv4 CIDR(예: 192.168.1.0/24)이다.
     */
    public static boolean matchesAny(String ip, List<String> rules) {
        if (ip == null || rules == null) {
            return false;
        }
        for (String rule : rules) {
            if (matches(ip, rule)) {
                return true;
            }
        }
        return false;
    }

    public static boolean matches(String ip, String rule) {
        if (ip == null || rule == null) {
            return false;
        }
        String trimmed = rule.trim();
        if (trimmed.isEmpty()) {
            return false;
        }
        if (trimmed.contains("/")) {
            return isIpInCidrRange(ip, trimmed);
        }
        return ip.equalsIgnoreCase(normalizeIpAddress(trimmed));
    }

    /**
     * IP 가 IPv4 CIDR 범위에 속하는지 확인한다. 형식이 틀리면 false.
     */
    public static boolean isIpInCidrRange(String ip, String cidr) {
        try {
            String[] cidrParts = cidr.split("/");
            if (cidrParts.length != 2) {
                return false;
            }
            int prefixLength = Integer.parseInt(cidrParts[1].trim());
            if (prefixLength < 0 || prefixLength > 32) {
                return false;
            }
            long ipLong = ipToLong(ip);
            long networkLong = ipToLong(cidrParts[0].trim());
            // 자바의 long 시프트는 64 로 나눈 나머지를 쓰므로 /0 도 따로 처리할 필요가 없다
            long mask = (0xFFFFFFFFL << (32 - prefixLength)) & 0xFFFFFFFFL;
            return (ipLong & mask) == (networkLong & mask);
        } catch (Exception e) {
            return false;
        }
    }

    private static long ipToLong(String ip) {
        String[] parts = ip.split("\\.");
        if (parts.length != 4) {
            throw new IllegalArgumentException("not an IPv4 address: " + ip);
        }
        long result = 0;
        for (int i = 0; i < 4; i++) {
            int part = Integer.parseInt(parts[i]);
            if (part < 0 || part > 255) {
                throw new IllegalArgumentException("not an IPv4 address: " + ip);
            }
            result = (result << 8) + part;
        }
        return result;
    }

    /**
     * IP 주소 정규화. IPv6 loopback 은 127.0.0.1 로 맞춘다.
     */
    public static String normalizeIpAddress(String ip) {
        if (ip == null || ip.isEmpty()) {
            return ip;
        }
        if (ip.equalsIgnoreCase("0:0:0:0:0:0:0:1") || ip.equalsIgnoreCase("::1")) {
            return "127.0.0.1";
        }
        if (ip.contains(":")) {
            return ip.replaceAll("(^|:) 0+(:|$)", "$1$2")
                    .replaceAll(":{2,}", "::")
                    .toLowerCase();
        }
        return ip;
    }
}
