package com.stelline.timeline;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import com.stelline.analysis.CafeAnalysisPersistence;
import com.stelline.naver.dto.CafeArticleCandidate;
import com.stelline.naver.dto.CafeNoticeArticle;
import com.stelline.notice.repository.NoticeRepository;
import com.stelline.notice.service.CafeArticleDraftService;
import com.stelline.timeline.domain.TimelineCategory;
import com.stelline.timeline.domain.TimelineEventStatus;
import com.stelline.timeline.dto.PublishTimelineEventRequest;
import com.stelline.timeline.repository.TimelineEventRepository;
import com.stelline.timeline.exception.TimelineEventStateConflictException;

import tools.jackson.databind.json.JsonMapper;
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
    void exposesEventBetweenPublicationAndRejection() {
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
                .extracting(event -> event.displayTitle())
                .containsExactly("여름 팝업 스토어");

        var rejected = timelineEventService.reject(published.id(),
                new com.stelline.timeline.dto.RejectTimelineEventRequest(published.version()));
        assertThat(rejected.status()).isEqualTo(TimelineEventStatus.REJECTED);
        assertThat(rejected.publishedAt()).isEqualTo(published.publishedAt());
        assertThat(timelineEventService.findPublished(null, null)).isEmpty();
    }

    @Test
    void republishesRejectedEventWithVersionAndPublishedAtUpdated() {
        var stored = draftService.saveDraftIfAbsent(candidate(1044144L), DISCOVERED_AT);
        var request = new PublishTimelineEventRequest(
                "재게시 팝업",
                "관리자가 다시 확인한 공개 설명",
                TimelineCategory.MUSIC_RELEASE,
                Instant.parse("2026-08-01T03:00:00Z"),
                Instant.parse("2026-08-14T14:59:00Z"),
                false,
                "서울",
                null,
                0L
        );

        var published = timelineEventService.publish(stored.timelineEventId(), request);
        assertThat(published.status()).isEqualTo(TimelineEventStatus.PUBLISHED);
        assertThat(published.version()).isEqualTo(1L);
        assertThat(published.publishedAt()).isNotNull();

        var rejected = timelineEventService.reject(published.id(),
                new com.stelline.timeline.dto.RejectTimelineEventRequest(published.version()));
        assertThat(rejected.status()).isEqualTo(TimelineEventStatus.REJECTED);
        assertThat(rejected.version()).isEqualTo(published.version() + 1);
        assertThat(rejected.publishedAt()).isEqualTo(published.publishedAt());

        var republished = timelineEventService.publish(rejected.id(), new PublishTimelineEventRequest(
                request.displayTitle(),
                request.description(),
                request.category(),
                request.startsAt(),
                request.endsAt(),
                request.allDay(),
                request.location(),
                request.salesChannel(),
                rejected.version()
        ));
        assertThat(republished.status()).isEqualTo(TimelineEventStatus.PUBLISHED);
        assertThat(republished.version()).isEqualTo(rejected.version() + 1);
        assertThat(republished.publishedAt()).isNotNull();
        assertThat(republished.publishedAt()).isAfterOrEqualTo(published.publishedAt());
        assertThat(timelineEventService.findPublished(null, null))
                .extracting(event -> event.id())
                .containsExactly(republished.id());
    }

    @Test
    void rejectsRepublishingRejectedEventWithStaleVersion() {
        var stored = draftService.saveDraftIfAbsent(candidate(1044145L), DISCOVERED_AT);
        var published = timelineEventService.publish(stored.timelineEventId(),
                new PublishTimelineEventRequest(
                        "재게시 팝업",
                        null,
                        TimelineCategory.OFFLINE_EVENT,
                        Instant.parse("2026-08-01T03:00:00Z"),
                        null,
                        false,
                        null,
                        null,
                        0L
                ));
        var rejected = timelineEventService.reject(published.id(),
                new com.stelline.timeline.dto.RejectTimelineEventRequest(published.version()));

        assertThatThrownBy(() -> timelineEventService.publish(rejected.id(),
                new PublishTimelineEventRequest(
                        "재게시 팝업",
                        null,
                        TimelineCategory.OFFLINE_EVENT,
                        Instant.parse("2026-08-01T03:00:00Z"),
                        null,
                        false,
                        null,
                        null,
                        rejected.version() - 1
                )))
                .isInstanceOf(TimelineEventStateConflictException.class);
    }

    @Test
    void rejectsRepublishingRejectedEventFromTestSource() {
        var article = new CafeNoticeArticle(10, "테스트 신곡 발매", "", "작성자", DISCOVERED_AT,
                "https://cafe.naver.com/tokenreffast/10");
        analysis.prepareReview(31763278, true, article);
        var draft = timelineEventRepository.findAll().getFirst();
        var rejected = timelineEventService.reject(draft.getId(),
                new com.stelline.timeline.dto.RejectTimelineEventRequest(draft.getVersion()));
        assertThat(rejected.status()).isEqualTo(TimelineEventStatus.REJECTED);

        assertThatThrownBy(() -> timelineEventService.publish(rejected.id(),
                new PublishTimelineEventRequest(
                        "테스트 신곡 발매",
                        null,
                        TimelineCategory.MUSIC_RELEASE,
                        Instant.parse("2026-08-01T03:00:00Z"),
                        null,
                        false,
                        null,
                        null,
                        rejected.version()
                )))
                .isInstanceOf(TimelineEventStateConflictException.class);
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

    @Autowired
    private CafeAnalysisPersistence analysis;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private JsonMapper mapper;

    @Test
    void savesGroundedDayAndPeriodAsDraftsAndKeepsTestCafeSeparate() {
        long articleId = 4;
        draftService.saveDraftIfAbsent(candidate(articleId), DISCOVERED_AT);
        String body = "신곡은 8월 1일 발매합니다. 판매는 8월 2일부터 8월 4일까지입니다.";
        var article = new CafeNoticeArticle(articleId, "신곡 및 판매 안내", "", "작성자",
                DISCOVERED_AT, "https://cafe.naver.com/tokenreffast/4");
        String output = """
                {"events":[
                  {"displayTitle":"신곡","category":"MUSIC_RELEASE","startsAt":"2026-08-01T00:00:00Z",
                   "endsAt":null,"allDay":false,"evidence":"신곡은 8월 1일 발매합니다."},
                  {"displayTitle":"판매","category":"GOODS_SALE","startsAt":"2026-08-02",
                   "endsAt":"2026-08-04","allDay":true,"evidence":"판매는 8월 2일부터 8월 4일까지입니다."},
                  {"displayTitle":"추측한 일정","category":"OFFLINE_EVENT","startsAt":"2026-08-03",
                   "endsAt":null,"allDay":true,"evidence":"신곡은 8월 1일 발매합니다."}
                ]}
                """;
        String hash = "a".repeat(64);
        jdbc.update("INSERT INTO cafe_analysis_job (payload_hash, article_title) VALUES (?, ?)",
                hash, article.title());
        analysis.complete(hash, 31763278, true, article, body, mapper.readTree(output), output);
        analysis.complete(hash, 31763278, true, article, body, mapper.readTree(output), output);

        assertThat(noticeRepository.count()).isEqualTo(2);
        var testNotice = noticeRepository.findBySourceCafeIdAndSourceArticleId(31763278, articleId)
                .orElseThrow();
        assertThat(testNotice.getSourceBody()).isEqualTo(body);
        var drafts = timelineEventRepository.findAllByNoticeOrderById(testNotice);
        assertThat(drafts).extracting(event -> event.getCategory())
                .containsExactly(TimelineCategory.MUSIC_RELEASE, TimelineCategory.GOODS_SALE);
        var song = drafts.getFirst();
        assertThat(song.isAllDay()).isTrue();
        assertThat(song.getStartsAt()).isEqualTo(Instant.parse("2026-07-31T15:00:00Z"));
        assertThat(song.getEndsAt()).isNull();
        assertThatThrownBy(() -> timelineEventService.publish(song.getId(),
                new PublishTimelineEventRequest("신곡", null, TimelineCategory.MUSIC_RELEASE,
                        song.getStartsAt(), null, true, null, null, song.getVersion())))
                .isInstanceOf(TimelineEventStateConflictException.class);
        assertThat(jdbc.queryForObject("SELECT completed_at IS NOT NULL FROM cafe_analysis_job WHERE payload_hash = ?",
                Boolean.class, hash)).isTrue();
    }

    @Test
    void createsAnUnscheduledReviewDraftWhenNoDateIsSupported() {
        var article = new CafeNoticeArticle(5, "테스트", "", "작성자", DISCOVERED_AT,
                "https://cafe.naver.com/tokenreffast/5");
        String output = """
                {"events":[{"displayTitle":"테스트","category":"OTHER","startsAt":null,
                "endsAt":null,"allDay":false,"evidence":"테스트"}]}
                """;
        String hash = "b".repeat(64);
        jdbc.update("INSERT INTO cafe_analysis_job (payload_hash, article_title) VALUES (?, ?)",
                hash, article.title());

        analysis.complete(hash, 31763278, true, article, "테스트", mapper.readTree(output), output);

        assertThat(noticeRepository.count()).isOne();
        assertThat(timelineEventRepository.findAll()).singleElement().satisfies(draft -> {
            assertThat(draft.getStartsAt()).isNull();
            assertThat(draft.getCategory()).isNull();
            assertThat(draft.getStatus()).isEqualTo(TimelineEventStatus.DRAFT);
        });
        assertThat(jdbc.queryForObject("SELECT completed_at IS NOT NULL FROM cafe_analysis_job WHERE payload_hash = ?",
                Boolean.class, hash)).isTrue();
    }

    @Test
    void revalidatesLocalAndEnglishTimesWithoutDuplicatingOrInventingDrafts() {
        var article = new CafeNoticeArticle(7, "신곡 및 판매", "", "작성자", DISCOVERED_AT,
                "https://cafe.naver.com/tokenreffast/7");
        String body = "Digital Release: 2026.07.27 (월) PM 6시\n"
                + "굿즈 판매: 2026-07-28 12:00부터 2026-07-30 21:00까지\n"
                + "팝업은 2026-07-29에 열립니다.";
        String hash = "c".repeat(64);
        jdbc.update("INSERT INTO cafe_analysis_job (payload_hash, article_title) VALUES (?, ?)",
                hash, article.title());
        String empty = "{\"events\":[]}";
        analysis.complete(hash, 31763278, true, article, body, mapper.readTree(empty), empty);
        var output = mapper.readTree("""
                {"events":[
                  {"displayTitle":"신곡","category":"MUSIC_RELEASE","startsAt":"2026-07-27T00:00:00Z",
                   "allDay":true,"evidence":"Digital Release: 2026.07.27 (월) PM 6시"},
                  {"displayTitle":"굿즈","category":"GOODS_SALE","startsAt":"2026-07-28T12:00:00Z",
                   "endsAt":"2026-07-30T21:00:00","allDay":false,"evidence":"굿즈 판매: 2026-07-28 12:00부터 2026-07-30 21:00까지"},
                  {"displayTitle":"팝업","category":"OFFLINE_EVENT","startsAt":null,
                   "allDay":true,"evidence":"팝업은 2026-07-29에 열립니다."},
                  {"displayTitle":"잘못된 날짜","category":"OFFLINE_EVENT","startsAt":"2026-07-30",
                   "allDay":true,"evidence":"팝업은 2026-07-29에 열립니다."},
                  {"displayTitle":"없는 근거","category":"OFFLINE_EVENT","startsAt":"2026-07-30",
                   "allDay":true,"evidence":"팝업은 2026-07-30에 열립니다."}
                ]}
                """);

        assertThat(analysis.revalidate(31763278, article.articleId(), output)).isEqualTo(3);
        assertThat(analysis.revalidate(31763278, article.articleId(), output)).isZero();
        var notice = noticeRepository.findBySourceCafeIdAndSourceArticleId(31763278, 7).orElseThrow();
        var drafts = timelineEventRepository.findAllByNoticeOrderById(notice).stream()
                .filter(event -> event.getStartsAt() != null).toList();
        assertThat(drafts).extracting(event -> event.getStartsAt()).containsExactly(
                Instant.parse("2026-07-27T09:00:00Z"), Instant.parse("2026-07-28T03:00:00Z"),
                Instant.parse("2026-07-28T15:00:00Z"));
        assertThat(drafts).extracting(event -> event.isAllDay()).containsExactly(false, false, true);
    }

    @Test
    void persistsCandidateDescriptionInsteadOfEvidence() {
        var article = new CafeNoticeArticle(11, "연말 공연", "", "작성자", DISCOVERED_AT,
                "https://cafe.naver.com/tokenreffast/11");
        String body = "12월 30일 오후 6시 연말 공연이 열립니다.";
        String output = """
                {"events":[{
                  "displayTitle":"연말 공연",
                  "description":"스텔라이브 채널에서 연말 공연을 생중계합니다.",
                  "category":"BROADCAST",
                  "startsAt":"2026-12-30T18:00:00+09:00",
                  "endsAt":null,
                  "allDay":false,
                  "evidence":"12월 30일 오후 6시"
                }]}
                """;
        String hash = "f".repeat(64);
        jdbc.update("INSERT INTO cafe_analysis_job (payload_hash, article_title) VALUES (?, ?)",
                hash, article.title());

        analysis.complete(hash, 31763278, true, article, body, mapper.readTree(output), output);

        var notice = noticeRepository.findBySourceCafeIdAndSourceArticleId(31763278, 11).orElseThrow();
        assertThat(timelineEventRepository.findAllByNoticeOrderById(notice)).singleElement()
                .satisfies(event -> assertThat(event.getDescription())
                        .isEqualTo("스텔라이브 채널에서 연말 공연을 생중계합니다."));
    }

    @Test
    void revalidatesLegacyDescriptionMatchingEvidence() {
        var article = new CafeNoticeArticle(12, "연말 공연", "", "작성자", DISCOVERED_AT,
                "https://cafe.naver.com/tokenreffast/12");
        String body = "12월 30일 오후 6시 연말 공연이 열립니다.";
        String output = """
                {"events":[{
                  "displayTitle":"연말 공연",
                  "description":"스텔라이브 채널에서 연말 공연을 생중계합니다.",
                  "category":"BROADCAST",
                  "startsAt":"2026-12-30T18:00:00+09:00",
                  "endsAt":null,
                  "allDay":false,
                  "evidence":"12월 30일 오후 6시"
                }]}
                """;
        String hash = "1".repeat(64);
        jdbc.update("INSERT INTO cafe_analysis_job (payload_hash, article_title) VALUES (?, ?)",
                hash, article.title());
        var legacyOutput = mapper.readTree(output.replace(
                "스텔라이브 채널에서 연말 공연을 생중계합니다.", "12월 30일 오후 6시"));
        analysis.complete(hash, 31763278, true, article, body, legacyOutput, legacyOutput.toString());

        assertThat(analysis.revalidate(31763278, 12, mapper.readTree(output))).isZero();
        var notice = noticeRepository.findBySourceCafeIdAndSourceArticleId(31763278, 12).orElseThrow();
        assertThat(timelineEventRepository.findAllByNoticeOrderById(notice)).singleElement()
                .satisfies(event -> assertThat(event.getDescription()).isEqualTo("12월 30일 오후 6시"));
    }

    @Test
    void doesNotDeduplicateDistinctSameDayEventsSharingGeneratedDescription() {
        var article = new CafeNoticeArticle(13, "연말 방송", "", "작성자", DISCOVERED_AT,
                "https://cafe.naver.com/tokenreffast/13");
        String body = "2026년 12월 30일 오후 6시 첫 번째 방송이 생중계됩니다. "
                + "2026년 12월 30일 오후 8시 두 번째 방송이 생중계됩니다.";
        String empty = "{\"events\":[]}";
        analysis.complete("2".repeat(64), 31763278, true, article, body,
                mapper.readTree(empty), empty);
        var output = mapper.readTree("""
                {"events":[
                  {"displayTitle":"첫 번째 방송",
                   "description":"공식 채널에서 생중계됩니다.",
                   "category":"BROADCAST",
                   "startsAt":"2026-12-30T18:00:00+09:00",
                   "endsAt":null,"allDay":false,
                   "evidence":"2026년 12월 30일 오후 6시 첫 번째 방송"},
                  {"displayTitle":"두 번째 방송",
                   "description":"공식 채널에서 생중계됩니다.",
                   "category":"BROADCAST",
                   "startsAt":"2026-12-30T20:00:00+09:00",
                   "endsAt":null,"allDay":false,
                   "evidence":"2026년 12월 30일 오후 8시 두 번째 방송"}
                ]}
                """);

        assertThat(analysis.revalidate(31763278, 13, output)).isEqualTo(2);
        var notice = noticeRepository.findBySourceCafeIdAndSourceArticleId(31763278, 13).orElseThrow();
        var scheduled = timelineEventRepository.findAllByNoticeOrderById(notice).stream()
                .filter(event -> event.getStartsAt() != null).toList();
        assertThat(scheduled)
                .hasSize(2)
                .extracting(event -> event.getStartsAt())
                .containsExactly(Instant.parse("2026-12-30T09:00:00Z"),
                        Instant.parse("2026-12-30T11:00:00Z"));
    }

    @Test
    void doesNotRestoreANoticeAfterItsUnscheduledDraftWasRejected() {
        var article = new CafeNoticeArticle(8, "신곡 발매", "", "작성자", DISCOVERED_AT,
                "https://cafe.naver.com/tokenreffast/8");
        analysis.prepareReview(31763278, true, article);
        var draft = timelineEventRepository.findAll().getFirst();
        timelineEventService.reject(draft.getId(),
                new com.stelline.timeline.dto.RejectTimelineEventRequest(draft.getVersion()));
        String output = """
                {"events":[{"displayTitle":"신곡 발매","category":"MUSIC_RELEASE","startsAt":"2026-07-30",
                "allDay":true,"evidence":"2026년 7월 30일 신곡이 공개됩니다."}]}
                """;
        analysis.complete("d".repeat(64), 31763278, true, article,
                "2026년 7월 30일 신곡이 공개됩니다.", mapper.readTree(output), output);
        assertThat(analysis.revalidate(31763278, 8, mapper.readTree(output))).isZero();
        assertThat(timelineEventRepository.findAll()).singleElement()
                .satisfies(event -> assertThat(event.getStatus()).isEqualTo(TimelineEventStatus.REJECTED));
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void recordsLateAnalysisWithoutAddingADuplicateAfterManualReview(boolean publish) {
        var article = new CafeNoticeArticle(9, "리제의 생일", "", "작성자", DISCOVERED_AT,
                "https://cafe.naver.com/tteokbokk1/9");
        analysis.prepareReview(29424353, false, article);
        var draft = timelineEventRepository.findAll().getFirst();
        var start = Instant.parse("2026-10-01T06:00:00Z");
        var review = new PublishTimelineEventRequest("리제 생일 방송", null, TimelineCategory.BROADCAST,
                start, null, false, null, null, draft.getVersion());
        if (publish) {
            timelineEventService.publish(draft.getId(), review);
        } else {
            timelineEventService.update(draft.getId(), review);
        }
        String output = """
                {"events":[{"displayTitle":"리제의 네 번째 생일 파티","category":"ONLINE_EVENT",
                "startsAt":"2026-10-01T15:00:00+09:00","allDay":false,"evidence":"10월 1일 오후 3시"}]}
                """;
        String hash = "e".repeat(64);
        jdbc.update("INSERT INTO cafe_analysis_job (payload_hash, article_title) VALUES (?, ?)",
                hash, article.title());

        analysis.complete(hash, 29424353, false, article, "10월 1일 오후 3시", mapper.readTree(output), output);

        assertThat(analysis.revalidate(29424353, 9, mapper.readTree(output))).isZero();
        assertThat(timelineEventRepository.findAll()).singleElement().satisfies(event -> {
            assertThat(event.getId()).isEqualTo(draft.getId());
            assertThat(event.getDisplayTitle()).isEqualTo("리제 생일 방송");
            assertThat(event.getCategory()).isEqualTo(TimelineCategory.BROADCAST);
            assertThat(event.getStatus()).isEqualTo(
                    publish ? TimelineEventStatus.PUBLISHED : TimelineEventStatus.DRAFT);
        });
        assertThat(jdbc.queryForObject("SELECT result_json FROM cafe_analysis_job WHERE payload_hash = ?",
                String.class, hash)).isEqualTo(output);
        assertThat(jdbc.queryForObject("SELECT completed_at IS NOT NULL FROM cafe_analysis_job WHERE payload_hash = ?",
                Boolean.class, hash)).isTrue();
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
