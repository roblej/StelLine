package com.stelline.notification.dto;

import com.stelline.naver.dto.CafeArticleSearchResult;
import com.stelline.notice.dto.StoredCafeArticle;

import org.jspecify.annotations.Nullable;

public record NaverCafeNotificationSearchResponse(
        String payloadHash,
        CafeArticleSearchResult searchResult,
        @Nullable StoredCafeArticle storedArticle
) {
}
