package com.stelline.timeline;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import com.stelline.naver.dto.CafeArticleCandidate;
import com.stelline.notice.repository.NoticeRepository;
import com.stelline.notice.service.CafeArticleDraftService;
import com.stelline.timeline.domain.TimelineCategory;
import com.stelline.timeline.domain.TimelineEventStatus;
import com.stelline.timeline.dto.PublishTimelineEventRequest;
import com.stelline.timeline.repository.TimelineEventRepository;
import com.stelline.timeline.service.TimelineEventService;

@SpringBootTest
@Transactional
class CafeArticlePersistenceIntegrationTest {

    private static final Instant DISCOVERED_AT =
            Instant.parse("2026-07-26T08:00:00Z");

    @Autowired
    private CafeArticleDraftService draftService;

    @Autowired
    private TimelineEventService timelineEventService;

    @Autowired
    private NoticeRepository noticeRepository;

    @Autowired
    private TimelineEventRepository timelineEventRepository;

    @Test
    void savesOnlyOneDraftForRepeatedArticle() {
        CafeArticleCandidate candidate = candidate(1044141L);

        var first = draftService.saveDraftIfAbsent(candidate, DISCOVERED_AT);
        var repeated = draftService.saveDraftIfAbsent(candidate, DISCOVERED_AT);

        assertThat(first.newlyCreated()).isTrue();
        assertThat(repeated.newlyCreated()).isFalse();
        assertThat(repeated.articleId()).isEqualTo(1044141L);
        assertThat(repeated.timelineEventId()).isEqualTo(first.timelineEventId());
        assertThat(repeated.status()).isEqualTo(TimelineEventStatus.DRAFT);
        assertThat(noticeRepository.count()).isOne();
        assertThat(timelineEventRepository.count()).isOne();
    }

    @Test
    void exposesEventOnlyAfterAdministratorPublishesDraft() {
        var stored = draftService.saveDraftIfAbsent(candidate(1044142L), DISCOVERED_AT);

        assertThat(timelineEventService.findPublished(null, null)).isEmpty();

        var published = timelineEventService.publish(
                stored.timelineEventId(),
                new PublishTimelineEventRequest(
                        "여름 팝업 스토어",
                        "관리자가 확인한 공개 설명",
                        TimelineCategory.OFFLINE_EVENT,
                        Instant.parse("2026-08-01T03:00:00Z"),
                        Instant.parse("2026-08-14T14:59:00Z"),
                        false,
                        "서울",
                        null,
                        0L
                )
        );

        assertThat(published.status()).isEqualTo(TimelineEventStatus.PUBLISHED);
        assertThat(published.version()).isEqualTo(1L);
        assertThat(timelineEventService.findDrafts()).isEmpty();
        assertThat(timelineEventService.findPublished(
                        Instant.parse("2026-08-10T00:00:00Z"),
                        Instant.parse("2026-08-11T00:00:00Z")
                ))
                .extracting(event -> event.articleId())
                .containsExactly(1044142L);
    }

    @Test
    void storesAuthorAndPublishedAtForBackfilledOrNewNotificationArticle() {
        Instant publishedAt = Instant.parse("2026-07-26T07:50:00Z");

        draftService.saveBackfillDraftIfAbsent(
                1044143L,
                "https://cafe.naver.com/f-e/cafes/29424353/articles/1044143",
                "새 공지",
                "공지 목록에서 받은 요약",
                publishedAt,
                "스텔라이브",
                DISCOVERED_AT
        );

        assertThat(timelineEventService.findDrafts())
                .singleElement()
                .satisfies(draft -> {
                    assertThat(draft.authorName()).isEqualTo("스텔라이브");
                    assertThat(draft.sourcePublishedAt()).isEqualTo(publishedAt);
                    assertThat(draft.sourceDescription())
                            .isEqualTo("공지 목록에서 받은 요약");
                });
    }

    private CafeArticleCandidate candidate(long articleId) {
        return new CafeArticleCandidate(
                "여름 팝업 스토어 안내",
                "https://cafe.naver.com/example-cafe/" + articleId,
                "검색 API가 반환한 일부 본문",
                "스텔라이브",
                "https://cafe.naver.com/example-cafe",
                true
        );
    }
}
