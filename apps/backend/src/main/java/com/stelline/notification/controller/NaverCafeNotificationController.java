package com.stelline.notification.controller;

import java.time.Instant;

import org.springframework.beans.factory.ObjectProvider;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.stelline.analysis.CafeAnalysisWorker;
import com.stelline.monitoring.StelLinePipelineMetrics;
import com.stelline.naver.dto.CafeArticleSearchResult;
import com.stelline.naver.dto.CafeNoticeArticle;
import com.stelline.naver.exception.NaverSearchException;
import com.stelline.naver.service.CafeArticleTitleSearchService;
import com.stelline.naver.service.NaverCafeNoticeBoardService;
import com.stelline.notification.dto.NaverCafeNotificationRequest;
import com.stelline.notification.dto.NaverCafeNotificationSearchResponse;
import com.stelline.notification.service.NaverCafeNotificationTitleExtractor;
import com.stelline.notice.dto.StoredCafeArticle;
import com.stelline.notice.service.CafeArticleDraftService;

import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/v1/notifications/naver-cafe")
public class NaverCafeNotificationController {

    private static final Logger log =
            LoggerFactory.getLogger(NaverCafeNotificationController.class);

    private final CafeArticleTitleSearchService searchService;
    private final NaverCafeNoticeBoardService noticeBoardService;
    private final NaverCafeNotificationTitleExtractor titleExtractor;
    private final CafeArticleDraftService draftService;
    private final ObjectProvider<CafeAnalysisWorker> analysisWorker;
    private final StelLinePipelineMetrics metrics;

    public NaverCafeNotificationController(
            CafeArticleTitleSearchService searchService,
            NaverCafeNoticeBoardService noticeBoardService,
            NaverCafeNotificationTitleExtractor titleExtractor,
            CafeArticleDraftService draftService,
            ObjectProvider<CafeAnalysisWorker> analysisWorker,
            StelLinePipelineMetrics metrics
    ) {
        this.searchService = searchService;
        this.noticeBoardService = noticeBoardService;
        this.titleExtractor = titleExtractor;
        this.draftService = draftService;
        this.analysisWorker = analysisWorker;
        this.metrics = metrics;
    }

    @PostMapping
    public NaverCafeNotificationSearchResponse receive(
            @Valid @RequestBody NaverCafeNotificationRequest notification
    ) {
        var article = titleExtractor.extractArticle(notification);
        CafeAnalysisWorker worker = analysisWorker.getIfAvailable();
        if (worker != null && worker.accepts(notification.title())) {
            boolean enqueued = worker.enqueue(notification.payloadHash(), article.title(), article.author(),
                    notification.postedAtEpochMillis(), notification.title());
            if (enqueued) {
                metrics.recordNotificationEnqueued();
            } else {
                metrics.recordNotificationDuplicate();
            }
            return new NaverCafeNotificationSearchResponse(notification.payloadHash(), null, null);
        }
        metrics.recordNotificationFallbackSearch();
        CafeArticleSearchResult searchResult =
                searchService.searchExactTitle(article.title());
        StoredCafeArticle storedArticle = storeExactMatch(searchResult);
        return new NaverCafeNotificationSearchResponse(
                notification.payloadHash(),
                searchResult,
                storedArticle
        );
    }

    private StoredCafeArticle storeExactMatch(CafeArticleSearchResult searchResult) {
        if (searchResult.exactMatch() == null) {
            return null;
        }

        long articleId = draftService.articleIdFromLink(
                searchResult.exactMatch().link()
        );
        try {
            return noticeBoardService.findRecentArticle(articleId)
                    .map(article -> saveEnrichedDraft(
                            article,
                            searchResult.searchedAt()
                    ))
                    .orElseGet(() -> draftService.saveDraftIfAbsent(
                            searchResult.exactMatch(),
                            searchResult.searchedAt()
                    ));
        } catch (NaverSearchException exception) {
            log.warn(
                    "Cafe notice metadata lookup failed for article {}: {}",
                    articleId,
                    exception.getMessage()
            );
            return draftService.saveDraftIfAbsent(
                    searchResult.exactMatch(),
                    searchResult.searchedAt()
            );
        }
    }

    private StoredCafeArticle saveEnrichedDraft(
            CafeNoticeArticle article,
            Instant discoveredAt
    ) {
        return draftService.saveBackfillDraftIfAbsent(
                article.articleId(),
                article.sourceUrl(),
                article.title(),
                article.summary(),
                article.publishedAt(),
                article.authorName(),
                discoveredAt
        );
    }
}
