package com.stelline.naver.dto;

import java.time.Instant;

public record CafeNoticeArticle(
        long articleId,
        String title,
        String summary,
        String authorName,
        Instant publishedAt,
        String sourceUrl
) {
}
