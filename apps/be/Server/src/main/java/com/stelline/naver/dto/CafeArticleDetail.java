package com.stelline.naver.dto;

public record CafeArticleDetail(
        long articleId,
        String title,
        String body,
        String authorName
) {
}
