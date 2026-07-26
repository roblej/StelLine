package com.stelline.notification.controller;

import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.stelline.naver.dto.CafeArticleSearchResult;
import com.stelline.naver.service.CafeArticleTitleSearchService;
import com.stelline.notification.dto.NaverCafeNotificationRequest;
import com.stelline.notification.dto.NaverCafeNotificationSearchResponse;
import com.stelline.notification.service.NaverCafeNotificationTitleExtractor;

import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/v1/notifications/naver-cafe")
public class NaverCafeNotificationController {

    private final CafeArticleTitleSearchService searchService;
    private final NaverCafeNotificationTitleExtractor titleExtractor;

    public NaverCafeNotificationController(
            CafeArticleTitleSearchService searchService,
            NaverCafeNotificationTitleExtractor titleExtractor
    ) {
        this.searchService = searchService;
        this.titleExtractor = titleExtractor;
    }

    @PostMapping
    public NaverCafeNotificationSearchResponse receive(
            @Valid @RequestBody NaverCafeNotificationRequest notification
    ) {
        String articleTitle = titleExtractor.extract(notification);
        CafeArticleSearchResult searchResult =
                searchService.searchExactTitle(articleTitle);
        return new NaverCafeNotificationSearchResponse(
                notification.payloadHash(),
                searchResult
        );
    }
}
