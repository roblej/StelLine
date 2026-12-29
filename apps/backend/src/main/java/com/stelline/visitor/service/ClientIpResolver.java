package com.stelline.visitor.service;

import org.springframework.stereotype.Component;

import jakarta.servlet.http.HttpServletRequest;

@Component
public class ClientIpResolver {

    private static final String UNKNOWN = "unknown";

    public String resolve(HttpServletRequest request) {
        if (request == null) {
            return UNKNOWN;
        }

        String cfConnectingIp = firstNonBlank(request.getHeader("CF-Connecting-IP"));
        if (cfConnectingIp != null) {
            return cfConnectingIp;
        }

        String realIp = firstNonBlank(request.getHeader("X-Real-IP"));
        if (realIp != null) {
            return realIp;
        }

        String forwardedFor = request.getHeader("X-Forwarded-For");
        if (forwardedFor != null) {
            String first = firstNonBlank(forwardedFor.split(",", 2)[0]);
            if (first != null) {
                return first;
            }
        }

        String remoteAddr = firstNonBlank(request.getRemoteAddr());
        if (remoteAddr != null) {
            return remoteAddr;
        }

        return UNKNOWN;
    }

    private static String firstNonBlank(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
