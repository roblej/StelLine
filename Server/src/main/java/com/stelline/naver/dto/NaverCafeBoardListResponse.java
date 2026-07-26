package com.stelline.naver.dto;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

@JsonIgnoreProperties(ignoreUnknown = true)
public record NaverCafeBoardListResponse(Result result) {

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Result(List<ArticleEntry> articleList, PageInfo pageInfo) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ArticleEntry(String type, ArticleItem item) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ArticleItem(
            long articleId,
            String subject,
            String summary,
            long writeDateTimestamp,
            WriterInfo writerInfo
    ) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record WriterInfo(String nickName) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record PageInfo(
            int lastNavigationPageNumber,
            boolean visibleNextButton
    ) {
    }
}
