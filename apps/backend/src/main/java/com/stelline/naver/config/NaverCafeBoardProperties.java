package com.stelline.naver.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "stelline.naver-board")
public record NaverCafeBoardProperties(
        String apiUrl,
        long cafeId,
        long noticeMenuId,
        int pageSize,
        int notificationLookupPages
) {
}
