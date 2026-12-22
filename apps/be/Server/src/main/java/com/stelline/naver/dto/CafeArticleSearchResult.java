package com.stelline.naver.dto;

import java.time.Instant;
import java.util.List;

import org.jspecify.annotations.Nullable;

public record CafeArticleSearchResult(
        String queryTitle,
        String normalizedQueryTitle,
        String targetCafeUrl,
        @Nullable CafeArticleCandidate exactMatch,
        List<CafeArticleCandidate> candidates,
        Instant searchedAt
) {
}
