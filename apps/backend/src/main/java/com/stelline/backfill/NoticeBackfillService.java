package com.stelline.backfill;

import java.time.Clock;
import java.time.Instant;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import com.stelline.naver.service.NaverCafeNoticeBoardService;
import com.stelline.notice.service.CafeArticleDraftService;

@Service
public class NoticeBackfillService {

    private static final int MAX_PAGES = 1_000;

    private final NaverCafeNoticeBoardService noticeBoardService;
    private final CafeArticleDraftService draftService;
    private final Clock clock;

    @Autowired
    public NoticeBackfillService(
            NaverCafeNoticeBoardService noticeBoardService,
            CafeArticleDraftService draftService
    ) {
        this(noticeBoardService, draftService, Clock.systemUTC());
    }

    NoticeBackfillService(
            NaverCafeNoticeBoardService noticeBoardService,
            CafeArticleDraftService draftService,
            Clock clock
    ) {
        this.noticeBoardService = noticeBoardService;
        this.draftService = draftService;
        this.clock = clock;
    }

    public NoticeBackfillResult backfillAll() {
        int scannedCount = 0;
        int createdCount = 0;
        int pageCount = 0;

        for (int page = 1; page <= MAX_PAGES; page++) {
            var articles = noticeBoardService.fetchPage(page);
            if (articles.isEmpty()) {
                break;
            }
            pageCount++;

            for (var article : articles) {
                var stored = draftService.saveBackfillDraftIfAbsent(
                        article.articleId(),
                        article.sourceUrl(),
                        article.title(),
                        article.summary(),
                        article.publishedAt(),
                        article.authorName(),
                        Instant.now(clock)
                );
                scannedCount++;
                if (stored.newlyCreated()) {
                    createdCount++;
                }
            }

            if (articles.size() < noticeBoardService.pageSize()) {
                break;
            }
        }

        return new NoticeBackfillResult(
                scannedCount,
                createdCount,
                scannedCount - createdCount,
                pageCount
        );
    }
}
