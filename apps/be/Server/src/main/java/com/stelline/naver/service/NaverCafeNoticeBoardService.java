package com.stelline.naver.service;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import com.stelline.naver.config.NaverCafeBoardProperties;
import com.stelline.naver.dto.CafeNoticeArticle;
import com.stelline.naver.dto.NaverCafeBoardListResponse;
import com.stelline.naver.dto.NaverCafeBoardListResponse.ArticleEntry;
import com.stelline.naver.exception.NaverSearchException;

@Service
public class NaverCafeNoticeBoardService {

    private final RestClient restClient;
    private final NaverCafeBoardProperties properties;

    public NaverCafeNoticeBoardService(
            RestClient naverRestClient,
            NaverCafeBoardProperties properties
    ) {
        this.restClient = naverRestClient;
        this.properties = properties;
    }

    public Optional<CafeNoticeArticle> findRecentArticle(long articleId) {
        for (int page = 1; page <= properties.notificationLookupPages(); page++) {
            Optional<CafeNoticeArticle> found = fetchPage(page).stream()
                    .filter(article -> article.articleId() == articleId)
                    .findFirst();
            if (found.isPresent()) {
                return found;
            }
        }
        return Optional.empty();
    }

    public List<CafeNoticeArticle> fetchPage(int page) {
        return fetchPage(properties.cafeId(), properties.noticeMenuId(), page);
    }

    public List<CafeNoticeArticle> fetchPage(long cafeId, long menuId, int page) {
        try {
            NaverCafeBoardListResponse response = restClient.get()
                    .uri(properties.apiUrl(), uriBuilder -> uriBuilder
                            .path("/v1/cafes/{cafeId}/menus/{menuId}/articles")
                            .queryParam("page", page)
                            .queryParam("pageSize", properties.pageSize())
                            .queryParam("viewType", "L")
                            .build(cafeId, menuId))
                    .header("User-Agent", "StelLine-Server/0.0.1")
                    .retrieve()
                    .body(NaverCafeBoardListResponse.class);

            if (response == null
                    || response.result() == null
                    || response.result().articleList() == null) {
                return List.of();
            }
            return response.result().articleList().stream()
                    .filter(Objects::nonNull)
                    .filter(entry -> "ARTICLE".equals(entry.type()))
                    .map(ArticleEntry::item)
                    .filter(Objects::nonNull)
                    .map(item -> new CafeNoticeArticle(
                            item.articleId(),
                            item.subject(),
                            item.summary(),
                            item.writerInfo() == null
                                    ? null
                                    : item.writerInfo().nickName(),
                            Instant.ofEpochMilli(item.writeDateTimestamp()),
                            articleUrl(cafeId, item.articleId())
                    ))
                    .toList();
        } catch (RuntimeException exception) {
            throw new NaverSearchException(exception);
        }
    }

    public int pageSize() {
        return properties.pageSize();
    }

    private String articleUrl(long cafeId, long articleId) {
        return "https://cafe.naver.com/f-e/cafes/"
                + cafeId
                + "/articles/"
                + articleId;
    }
}
