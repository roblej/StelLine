package com.stelline.auth.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "stelline.collector")
public record CollectorAuthProperties(String apiToken) {

    public String normalizedToken() {
        return apiToken == null ? "" : apiToken.trim();
    }

    public boolean isEnabled() {
        return !normalizedToken().isEmpty();
    }
}
