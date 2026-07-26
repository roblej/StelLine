package com.stelline.notification.dto;

import com.stelline.naver.dto.CafeArticleSearchResult;

public record NaverCafeNotificationSearchResponse(
        String payloadHash,
        CafeArticleSearchResult searchResult
) {
}
