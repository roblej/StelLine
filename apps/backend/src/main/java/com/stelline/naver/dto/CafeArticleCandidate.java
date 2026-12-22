package com.stelline.naver.dto;

public record CafeArticleCandidate(
        String title,
        String link,
        String description,
        String cafeName,
        String cafeUrl,
        boolean exactTitleMatch
) {
}
