package com.stelline.naver.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "stelline.naver")
public record NaverSearchProperties(
        String clientId,
        String clientSecret,
        String searchUrl,
        String targetCafeUrl,
        int display
) {
}
