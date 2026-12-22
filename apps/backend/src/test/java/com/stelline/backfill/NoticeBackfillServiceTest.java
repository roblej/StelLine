package com.stelline.backfill;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.never;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.stelline.naver.dto.CafeNoticeArticle;
import com.stelline.naver.service.NaverCafeNoticeBoardService;
import com.stelline.notice.dto.StoredCafeArticle;
import com.stelline.notice.service.CafeArticleDraftService;
import com.stelline.timeline.domain.TimelineEventStatus;

@ExtendWith(MockitoExtension.class)
class NoticeBackfillServiceTest {

    private static final Instant NOW = Instant.parse("2026-07-26T12:00:00Z");

    @Mock
    private NaverCafeNoticeBoardService noticeBoardService;

    @Mock
    private CafeArticleDraftService draftService;

    @Test
    void readsUntilLastPartialPageAndCountsExistingArticles() {
        var first = article(1L);
        var second = article(2L);
        var third = article(3L);
        given(noticeBoardService.pageSize()).willReturn(2);
        given(noticeBoardService.fetchPage(1)).willReturn(List.of(first, second));
        given(noticeBoardService.fetchPage(2)).willReturn(List.of(third));
        givenStoreResult(first, true);
        givenStoreResult(second, false);
        givenStoreResult(third, true);
        var service = new NoticeBackfillService(
                noticeBoardService,
                draftService,
                Clock.fixed(NOW, ZoneOffset.UTC)
        );

        NoticeBackfillResult result = service.backfillAll();

        assertThat(result).isEqualTo(new NoticeBackfillResult(3, 2, 1, 2));
        verify(noticeBoardService).fetchPage(1);
        verify(noticeBoardService).fetchPage(2);
        verify(noticeBoardService, never()).fetchPage(3);
    }

    private void givenStoreResult(CafeNoticeArticle article, boolean created) {
        given(draftService.saveBackfillDraftIfAbsent(
                article.articleId(),
                article.sourceUrl(),
                article.title(),
                article.summary(),
                article.publishedAt(),
                article.authorName(),
                NOW
        )).willReturn(new StoredCafeArticle(
                article.articleId(),
                article.articleId(),
                TimelineEventStatus.DRAFT,
                created
        ));
    }

    private CafeNoticeArticle article(long id) {
        return new CafeNoticeArticle(
                id,
                "공지 " + id,
                "요약",
                "스텔라이브",
                Instant.parse("2026-07-26T08:00:00Z"),
                "https://cafe.naver.com/f-e/cafes/29424353/articles/" + id
        );
    }
}
