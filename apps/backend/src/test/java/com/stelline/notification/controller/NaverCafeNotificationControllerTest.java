package com.stelline.notification.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Bean;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.web.servlet.MockMvc;

import com.stelline.analysis.CafeAnalysisWorker;
import com.stelline.monitoring.StelLinePipelineMetrics;
import com.stelline.naver.dto.CafeArticleCandidate;
import com.stelline.naver.dto.CafeArticleSearchResult;
import com.stelline.naver.dto.CafeNoticeArticle;
import com.stelline.naver.service.CafeArticleTitleSearchService;
import com.stelline.naver.service.NaverCafeNoticeBoardService;
import com.stelline.notification.service.NaverCafeNotificationTitleExtractor;
import com.stelline.notice.dto.StoredCafeArticle;
import com.stelline.notice.service.CafeArticleDraftService;
import com.stelline.timeline.domain.TimelineEventStatus;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

@WebMvcTest(NaverCafeNotificationController.class)
@AutoConfigureMockMvc(addFilters = false)
@Import({NaverCafeNotificationTitleExtractor.class, StelLinePipelineMetrics.class,
        NaverCafeNotificationControllerTest.MetricsConfig.class})
class NaverCafeNotificationControllerTest {

    private static final String ENDPOINT = "/api/v1/notifications/naver-cafe";
    private static final String PAYLOAD_HASH =
            "6f86d081884c7d659a2feaa0c55ad015"
                    + "a3f85e8c0e3038a6cbaa4e0c04a2d9a7";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private CafeArticleTitleSearchService searchService;

    @MockitoBean
    private NaverCafeNoticeBoardService noticeBoardService;

    @MockitoBean
    private CafeArticleDraftService draftService;

    @MockitoBean
    private CafeAnalysisWorker analysisWorker;

    @Autowired
    private MeterRegistry meterRegistry;

    static class MetricsConfig {
        @Bean
        MeterRegistry meterRegistry() {
            return new SimpleMeterRegistry();
        }
    }

    private double notificationCount(String outcome) {
        return meterRegistry.get("stelline.notification.received")
                .tag("outcome", outcome).counter().count();
    }

    @Test
    void triggersExactTitleSearchFromAndroidNotification() throws Exception {
        double before = notificationCount("fallback_search");
        String title = "새 굿즈 안내";
        var candidate = new CafeArticleCandidate(
                title,
                "https://cafe.naver.com/example-cafe/1",
                "본문",
                "스텔라이브",
                "https://cafe.naver.com/example-cafe",
                true
        );
        given(searchService.searchExactTitle(title))
                .willReturn(new CafeArticleSearchResult(
                        title,
                        title,
                        "https://cafe.naver.com/example-cafe",
                        candidate,
                        List.of(candidate),
                        Instant.parse("2026-07-26T08:00:00Z")
                ));
        given(draftService.articleIdFromLink(candidate.link())).willReturn(1L);
        given(noticeBoardService.findRecentArticle(1L))
                .willReturn(Optional.empty());
        given(draftService.saveDraftIfAbsent(
                candidate,
                Instant.parse("2026-07-26T08:00:00Z")
        )).willReturn(new StoredCafeArticle(
                1L,
                10L,
                TimelineEventStatus.DRAFT,
                true
        ));

        mockMvc.perform(post(ENDPOINT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(validPayload(
                                "테스트 카페",
                                "테스트작성자님의 새글: " + title
                        )))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.payloadHash").value(PAYLOAD_HASH))
                .andExpect(jsonPath("$.searchResult.exactMatch.title").value(title))
                .andExpect(jsonPath("$.searchResult.exactMatch.exactTitleMatch")
                        .value(true))
                .andExpect(jsonPath("$.storedArticle.articleId").value(1))
                .andExpect(jsonPath("$.storedArticle.timelineEventId").value(10))
                .andExpect(jsonPath("$.storedArticle.status").value("DRAFT"))
                .andExpect(jsonPath("$.storedArticle.newlyCreated").value(true));

        verify(searchService).searchExactTitle(title);
        verify(draftService).saveDraftIfAbsent(
                candidate,
                Instant.parse("2026-07-26T08:00:00Z")
        );
        assertThat(notificationCount("fallback_search")).isEqualTo(before + 1);
    }

    @Test
    void enrichesNewNotificationWithNoticeBoardMetadata() throws Exception {
        String title = "새 굿즈 안내";
        var candidate = new CafeArticleCandidate(
                title,
                "https://cafe.naver.com/tteokbokk1/1044141",
                "검색 설명",
                "스텔라이브",
                "https://cafe.naver.com/tteokbokk1",
                true
        );
        Instant searchedAt = Instant.parse("2026-07-26T08:00:00Z");
        Instant publishedAt = Instant.parse("2026-07-26T07:50:00Z");
        var boardArticle = new CafeNoticeArticle(
                1044141L,
                title,
                "공지 목록 요약",
                "스텔라이브",
                publishedAt,
                "https://cafe.naver.com/f-e/cafes/29424353/articles/1044141"
        );
        given(searchService.searchExactTitle(title))
                .willReturn(new CafeArticleSearchResult(
                        title,
                        title,
                        "https://cafe.naver.com/tteokbokk1",
                        candidate,
                        List.of(candidate),
                        searchedAt
                ));
        given(draftService.articleIdFromLink(candidate.link()))
                .willReturn(1044141L);
        given(noticeBoardService.findRecentArticle(1044141L))
                .willReturn(Optional.of(boardArticle));
        given(draftService.saveBackfillDraftIfAbsent(
                1044141L,
                boardArticle.sourceUrl(),
                title,
                boardArticle.summary(),
                publishedAt,
                "스텔라이브",
                searchedAt
        )).willReturn(new StoredCafeArticle(
                1044141L,
                10L,
                TimelineEventStatus.DRAFT,
                true
        ));

        mockMvc.perform(post(ENDPOINT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(validPayload(
                                "테스트 카페",
                                "테스트작성자님의 새글: " + title
                        )))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.storedArticle.articleId")
                        .value(1044141L))
                .andExpect(jsonPath("$.storedArticle.status").value("DRAFT"));

        verify(draftService).saveBackfillDraftIfAbsent(
                1044141L,
                boardArticle.sourceUrl(),
                title,
                boardArticle.summary(),
                publishedAt,
                "스텔라이브",
                searchedAt
        );
    }

    @Test
    void queuesConfiguredCafeWithoutUsingProductionStorage() throws Exception {
        given(analysisWorker.accepts("configured cafe")).willReturn(true);
        given(analysisWorker.enqueue(
                PAYLOAD_HASH, "일정 공지", "작성자", 1785052800000L, "configured cafe"))
                .willReturn(true);
        double before = notificationCount("enqueued");

        mockMvc.perform(post(ENDPOINT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(validPayload("configured cafe", "작성자님의 새글: 일정 공지")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.payloadHash").value(PAYLOAD_HASH))
                .andExpect(jsonPath("$.storedArticle").doesNotExist());

        verify(analysisWorker).enqueue(PAYLOAD_HASH, "일정 공지", "작성자", 1785052800000L, "configured cafe");
        verifyNoInteractions(searchService, noticeBoardService, draftService);
        assertThat(notificationCount("enqueued")).isEqualTo(before + 1);
    }

    @Test
    void countsDuplicateWhenWorkerIgnoresExistingJob() throws Exception {
        given(analysisWorker.accepts("configured cafe")).willReturn(true);
        given(analysisWorker.enqueue(
                PAYLOAD_HASH, "일정 공지", "작성자", 1785052800000L, "configured cafe"))
                .willReturn(false);
        double before = notificationCount("duplicate");

        mockMvc.perform(post(ENDPOINT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(validPayload("configured cafe", "작성자님의 새글: 일정 공지")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.storedArticle").doesNotExist());

        assertThat(notificationCount("duplicate")).isEqualTo(before + 1);
        verifyNoInteractions(searchService, noticeBoardService, draftService);
    }

    @Test
    void rejectsBlankNotificationCafeTitleWithoutSearching() throws Exception {
        mockMvc.perform(post(ENDPOINT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(validPayload(
                                " ",
                                "테스트작성자님의 새글: 제목"
                        )))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(searchService);
    }

    @Test
    void rejectsMalformedPayloadHashWithoutSearching() throws Exception {
        mockMvc.perform(post(ENDPOINT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(validPayload(
                                "테스트 카페",
                                "테스트작성자님의 새글: 제목"
                        ).replace(PAYLOAD_HASH, "not-a-hash")))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(searchService);
    }

    @Test
    void rejectsNotificationWhenArticleTitleCannotBeExtracted() throws Exception {
        mockMvc.perform(post(ENDPOINT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(validPayload("테스트 카페", "일반 알림")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value(
                        "https://stelline.local/problems/"
                                + "notification-title-extraction-failed"
                ));

        verifyNoInteractions(searchService);
    }

    private String validPayload(String cafeTitle, String text) {
        return """
                {
                  "schemaVersion": 1,
                  "sourcePackage": "com.nhn.android.navercafe",
                  "title": "%s",
                  "text": "%s",
                  "bigText": "",
                  "textLines": [],
                  "payloadHash": "%s",
                  "postedAtEpochMillis": 1785052800000,
                  "receivedAtEpochMillis": 1785052801000,
                  "unknownAndroidField": "ignored"
                }
                """.formatted(cafeTitle, text, PAYLOAD_HASH);
    }
}
