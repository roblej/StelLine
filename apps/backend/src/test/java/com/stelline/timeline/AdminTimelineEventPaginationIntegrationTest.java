package com.stelline.timeline;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import com.stelline.notice.domain.Notice;
import com.stelline.notice.domain.SourceCompleteness;
import com.stelline.notice.repository.NoticeRepository;
import com.stelline.timeline.domain.TimelineCategory;
import com.stelline.timeline.domain.TimelineEvent;
import com.stelline.timeline.domain.TimelineEventStatus;
import com.stelline.timeline.dto.AdminTimelineEventPageResponse;
import com.stelline.timeline.repository.TimelineEventRepository;
import com.stelline.timeline.service.TimelineEventService;

@SpringBootTest
@Transactional
class AdminTimelineEventPaginationIntegrationTest {

    private static final Instant BASE = Instant.parse("2026-08-01T00:00:00Z");

    @Autowired
    private TimelineEventService timelineEventService;

    @Autowired
    private NoticeRepository noticeRepository;

    @Autowired
    private TimelineEventRepository timelineEventRepository;

    private long nextArticleId = 1000L;

    @BeforeEach
    void clearEvents() {
        timelineEventRepository.deleteAll();
    }

    @Test
    void paginatesAndReportsCountsAcrossStatuses() {
        for (int i = 0; i < 12; i++) {
            saveEvent("초안 " + i, BASE.plusSeconds(i * 60L), TimelineEventStatus.DRAFT);
        }
        saveEvent("게시 1", BASE.plusSeconds(1000), TimelineEventStatus.PUBLISHED);
        saveEvent("게시 2", BASE.plusSeconds(2000), TimelineEventStatus.PUBLISHED);
        saveEvent("반려 1", BASE.plusSeconds(3000), TimelineEventStatus.REJECTED);

        AdminTimelineEventPageResponse first =
                timelineEventService.findPageForAdmin(TimelineEventStatus.DRAFT, 0, 10);
        AdminTimelineEventPageResponse second =
                timelineEventService.findPageForAdmin(TimelineEventStatus.DRAFT, 1, 10);

        assertThat(first.page()).isZero();
        assertThat(first.size()).isEqualTo(10);
        assertThat(first.items()).hasSize(10);
        assertThat(first.totalElements()).isEqualTo(12);
        assertThat(first.totalPages()).isEqualTo(2);
        assertThat(first.counts().total()).isEqualTo(15);
        assertThat(first.counts().draft()).isEqualTo(12);
        assertThat(first.counts().published()).isEqualTo(2);
        assertThat(first.counts().rejected()).isEqualTo(1);

        assertThat(second.page()).isEqualTo(1);
        assertThat(second.items()).hasSize(2);
        assertThat(second.totalElements()).isEqualTo(12);
        assertThat(second.totalPages()).isEqualTo(2);
        assertThat(second.items())
                .allSatisfy(item -> assertThat(item.status())
                        .isEqualTo(TimelineEventStatus.DRAFT));
    }

    @Test
    void filtersByStatus() {
        saveEvent("초안", BASE, TimelineEventStatus.DRAFT);
        saveEvent("게시", BASE.plusSeconds(60), TimelineEventStatus.PUBLISHED);
        saveEvent("반려", BASE.plusSeconds(120), TimelineEventStatus.REJECTED);

        AdminTimelineEventPageResponse published =
                timelineEventService.findPageForAdmin(TimelineEventStatus.PUBLISHED, 0, 10);
        AdminTimelineEventPageResponse rejected =
                timelineEventService.findPageForAdmin(TimelineEventStatus.REJECTED, 0, 10);

        assertThat(published.items())
                .extracting(item -> item.displayTitle())
                .containsExactly("게시");
        assertThat(rejected.items())
                .extracting(item -> item.displayTitle())
                .containsExactly("반려");
        assertThat(published.counts().total()).isEqualTo(3);
        assertThat(published.counts().draft()).isEqualTo(1);
        assertThat(published.counts().published()).isEqualTo(1);
        assertThat(published.counts().rejected()).isEqualTo(1);
    }

    @Test
    void includesHiddenAndCancelledEventsInTotalCount() {
        saveEvent("초안", BASE, TimelineEventStatus.DRAFT);
        saveEvent("게시", BASE.plusSeconds(60), TimelineEventStatus.PUBLISHED);
        saveEvent("숨김", BASE.plusSeconds(120), TimelineEventStatus.HIDDEN);
        saveEvent("취소", BASE.plusSeconds(180), TimelineEventStatus.CANCELLED);

        AdminTimelineEventPageResponse response =
                timelineEventService.findPageForAdmin(TimelineEventStatus.DRAFT, 0, 10);

        assertThat(response.counts().total()).isEqualTo(4);
        assertThat(response.counts().draft()).isEqualTo(1);
        assertThat(response.counts().published()).isEqualTo(1);
        assertThat(response.counts().rejected()).isZero();
    }

    @Test
    void clampsOutOfRangePageToLastPage() {
        for (int i = 0; i < 12; i++) {
            saveEvent("초안 " + i, BASE.plusSeconds(i * 60L), TimelineEventStatus.DRAFT);
        }

        AdminTimelineEventPageResponse clamped =
                timelineEventService.findPageForAdmin(TimelineEventStatus.DRAFT, 5, 10);

        assertThat(clamped.page()).isEqualTo(1);
        assertThat(clamped.items()).hasSize(2);
        assertThat(clamped.totalPages()).isEqualTo(2);
    }

    @Test
    void ordersByCreatedAtDescThenIdDesc() {
        TimelineEvent oldest = saveEvent("가장 오래된 일정", BASE.plusSeconds(100), TimelineEventStatus.DRAFT);
        TimelineEvent tieFirst = saveEvent("동시 생성 1", BASE.plusSeconds(300), TimelineEventStatus.DRAFT);
        TimelineEvent tieSecond = saveEvent("동시 생성 2", BASE.plusSeconds(200), TimelineEventStatus.DRAFT);
        TimelineEvent newest = saveEvent("가장 최근 일정", null, TimelineEventStatus.DRAFT);

        updateCreatedAt(oldest, BASE.plusSeconds(100));
        updateCreatedAt(tieFirst, BASE.plusSeconds(200));
        updateCreatedAt(tieSecond, BASE.plusSeconds(200));
        updateCreatedAt(newest, BASE.plusSeconds(300));

        AdminTimelineEventPageResponse response =
                timelineEventService.findPageForAdmin(TimelineEventStatus.DRAFT, 0, 10);

        List<Long> expectedIds = new ArrayList<>(List.of(
                newest.getId(),
                tieSecond.getId(),
                tieFirst.getId(),
                oldest.getId()
        ));
        assertThat(response.items())
                .extracting(item -> item.id())
                .containsExactlyElementsOf(expectedIds);
    }

    private void updateCreatedAt(TimelineEvent event, Instant createdAt) {
        org.springframework.test.util.ReflectionTestUtils.setField(
                event, "createdAt", createdAt);
        timelineEventRepository.saveAndFlush(event);
    }

    private TimelineEvent saveEvent(
            String title,
            Instant startsAt,
            TimelineEventStatus status
    ) {
        long articleId = nextArticleId++;
        Notice notice = noticeRepository.save(new Notice(
                29424353L,
                articleId,
                false,
                "https://cafe.naver.com/example-cafe/" + articleId,
                title,
                null,
                SourceCompleteness.PARTIAL,
                BASE,
                "스텔라이브",
                BASE
        ));
        TimelineEvent event = TimelineEvent.draft(notice, title);
        if (status == TimelineEventStatus.HIDDEN || status == TimelineEventStatus.CANCELLED) {
            org.springframework.test.util.ReflectionTestUtils.setField(event, "status", status);
            return timelineEventRepository.saveAndFlush(event);
        }
        if (status == TimelineEventStatus.DRAFT) {
            event.updateDetails(
                    title,
                    null,
                    TimelineCategory.ANNOUNCEMENT,
                    startsAt,
                    null,
                    false,
                    null,
                    null
            );
        } else {
            event.updateDetails(
                    title,
                    null,
                    TimelineCategory.ANNOUNCEMENT,
                    startsAt,
                    null,
                    false,
                    null,
                    null
            );
            if (status == TimelineEventStatus.PUBLISHED) {
                event.publish(
                        title,
                        null,
                        TimelineCategory.ANNOUNCEMENT,
                        startsAt,
                        null,
                        false,
                        null,
                        null,
                        BASE
                );
            } else {
                event.reject();
            }
        }
        return timelineEventRepository.saveAndFlush(event);
    }
}
