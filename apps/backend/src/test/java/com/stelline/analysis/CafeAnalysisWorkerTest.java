package com.stelline.analysis;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import com.stelline.monitoring.StelLinePipelineMetrics;
import com.stelline.naver.config.NaverCafeBoardProperties;
import com.stelline.naver.dto.CafeArticleDetail;
import com.stelline.naver.dto.CafeNoticeArticle;
import com.stelline.naver.exception.NaverSessionExpiredException;
import com.stelline.naver.service.NaverCafeArticleDetailService;
import com.stelline.naver.service.NaverCafeNoticeBoardService;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import tools.jackson.databind.json.JsonMapper;

class CafeAnalysisWorkerTest {

    private static final long CAFE_ID = 29424353L;
    private static final long MENU_ID = 33L;
    private static final Instant PUBLISHED_AT = Instant.parse("2026-07-26T07:55:00Z");
    private static final long POSTED_AT = Instant.parse("2026-07-26T08:00:00Z").toEpochMilli();

    private static final long TEST_CAFE_ID = 99999999L;

    private NaverCafeNoticeBoardService board;
    private NaverCafeArticleDetailService details;
    private CafeAnalysisPersistence persistence;
    private JdbcTemplate jdbc;
    private SimpleMeterRegistry registry;
    private StelLinePipelineMetrics metrics;
    private CafeAnalysisWorker worker;

    @BeforeEach
    void setUp() {
        board = mock(NaverCafeNoticeBoardService.class);
        details = mock(NaverCafeArticleDetailService.class);
        persistence = mock(CafeAnalysisPersistence.class);
        jdbc = mock(JdbcTemplate.class);
        registry = new SimpleMeterRegistry();
        metrics = new StelLinePipelineMetrics(registry);
        worker = worker(URI.create("http://localhost:11434/api/chat"));
    }

    private CafeAnalysisWorker worker(URI llmUrl) {
        return new CafeAnalysisWorker(
                jdbc,
                board,
                details,
                persistence,
                JsonMapper.builder().build(),
                new NaverCafeBoardProperties("https://apis.naver.com", CAFE_ID, MENU_ID, 20, 2),
                "test-cafe",
                TEST_CAFE_ID,
                "production-cafe",
                llmUrl,
                "test-model",
                metrics
        );
    }

    @Test
    void enqueueReturnsTrueForNewJobAndFalseForDuplicate() {
        when(jdbc.update(anyString(), any(), any(), any(), any(), any()))
                .thenReturn(1, 0);

        boolean first = worker.enqueue("a".repeat(64), "일정", "작성자", POSTED_AT, "test-cafe");
        boolean duplicate = worker.enqueue("a".repeat(64), "일정", "작성자", POSTED_AT, "test-cafe");

        assertThat(first).isTrue();
        assertThat(duplicate).isFalse();
    }

    @Test
    void recordsJobErrorMetricOnRuntimeFailure() {
        var job = new CafeAnalysisWorker.Job("b".repeat(64), "제목", "작성자", POSTED_AT,
                TEST_CAFE_ID, null);
        when(board.fetchPage(TEST_CAFE_ID, 0L, 1)).thenReturn(List.of());

        worker.process(job);

        assertThat(registry.get("stelline.analysis.jobs.processed")
                .tag("outcome", "error").counter().count()).isOne();
    }

    @Test
    void recordsSessionExpiredMetricWhenBrowserSessionExpires() {
        var job = new CafeAnalysisWorker.Job("c".repeat(64), "제목", "작성자", POSTED_AT,
                TEST_CAFE_ID, 101L);
        var article = new CafeNoticeArticle(101L, "제목", null, "작성자",
                PUBLISHED_AT, "https://cafe.naver.com/f-e/cafes/" + TEST_CAFE_ID + "/articles/101");
        when(details.fetch(TEST_CAFE_ID, 101L)).thenThrow(new NaverSessionExpiredException("expired"));

        worker.process(job);

        assertThat(registry.get("stelline.analysis.jobs.processed")
                .tag("outcome", "session_expired").counter().count()).isOne();
    }

    @Test
    void analyzesImageOnlyArticleUsingTitleAndPublishedDate() throws Exception {
        var requestBody = new AtomicReference<String>();
        var server = com.sun.net.httpserver.HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/chat", exchange -> {
            requestBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] response = "{\"message\":{\"content\":\"{\\\"events\\\":[]}\"}}"
                    .getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, response.length);
            exchange.getResponseBody().write(response);
            exchange.close();
        });
        server.start();
        try {
            var llmUrl = URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/api/chat");
            worker = worker(llmUrl);
            var job = new CafeAnalysisWorker.Job("d".repeat(64), "제목", "작성자", POSTED_AT,
                    TEST_CAFE_ID, 101L);
            when(details.fetch(TEST_CAFE_ID, 101L)).thenReturn(Optional.of(
                    new CafeArticleDetail(101L, "제목", "", "작성자")));

            worker.process(job);

            assertThat(requestBody.get())
                    .contains("Title: 제목")
                    .contains("Published: " + Instant.ofEpochMilli(POSTED_AT))
                    .contains("displayTitle, description")
                    .contains("존댓말");
            verify(persistence).complete(eq(job.hash()), eq(TEST_CAFE_ID), eq(true), any(),
                    eq(""), any(), anyString());
            assertThat(registry.get("stelline.analysis.jobs.processed")
                    .tag("outcome", "success").counter().count()).isOne();
        } finally {
            server.stop(0);
        }
    }

    @Test
    void recordsErrorWhenArticleDetailIsUnavailable() {
        var job = new CafeAnalysisWorker.Job("e".repeat(64), "제목", "작성자", POSTED_AT,
                TEST_CAFE_ID, 101L);
        when(details.fetch(TEST_CAFE_ID, 101L)).thenReturn(Optional.empty());

        worker.process(job);

        assertThat(registry.get("stelline.analysis.jobs.processed")
                .tag("outcome", "error").counter().count()).isOne();
        verify(persistence, never()).complete(any(), anyLong(), eq(true), any(), any(),
                any(), any());
    }

    @Test
    void resolvesExactTitleMatch() {
        var article = article(101L, "스텔라이브 콜라보 카페 안내");
        stubPage1(article);

        var resolved = worker.resolveArticle("스텔라이브 콜라보 카페 안내", "작성자", POSTED_AT, CAFE_ID, MENU_ID);

        assertThat(resolved).isEqualTo(article);
    }

    @Test
    void resolvesTruncatedAsciiEllipsisTitleToFullArticle() {
        var article = article(102L, "스텔라이브 콜라보 카페 사전 예약 및 굿즈 판매 일정 안내");
        stubPage1(article);

        var resolved = worker.resolveArticle("스텔라이브 콜라보 카페 사전 예약...", "작성자", POSTED_AT, CAFE_ID, MENU_ID);

        assertThat(resolved).isEqualTo(article);
    }

    @Test
    void resolvesTruncatedUnicodeEllipsisTitleToFullArticle() {
        var article = article(103L, "스텔라이브 콜라보 카페 사전 예약 및 굿즈 판매 일정 안내");
        stubPage1(article);

        var resolved = worker.resolveArticle("스텔라이브 콜라보 카페 사전 예약…", "작성자", POSTED_AT, CAFE_ID, MENU_ID);

        assertThat(resolved).isEqualTo(article);
    }

    @Test
    void prefersExactMatchOverPrefixMatchWhenBothExist() {
        var exact = article(104L, "공지...");
        var longer = article(105L, "공지... 추가 안내");
        stubPage1(longer, exact);

        var resolved = worker.resolveArticle("공지...", "작성자", POSTED_AT, CAFE_ID, MENU_ID);

        assertThat(resolved).isEqualTo(exact);
    }

    @Test
    void doesNotPrefixMatchWhenTitleIsNotTruncated() {
        stubPage1(article(106L, "새 굿즈 이벤트 추가 안내"));

        assertThatThrownBy(() -> worker.resolveArticle("새 굿즈 이벤트", "작성자", POSTED_AT, CAFE_ID, MENU_ID))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void doesNotMatchArbitraryArticleWhenTitleIsOnlyEllipsis() {
        stubPage1(article(107L, "아무 공지 제목"));

        assertThatThrownBy(() -> worker.resolveArticle("...", "작성자", POSTED_AT, CAFE_ID, MENU_ID))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> worker.resolveArticle("…", "작성자", POSTED_AT, CAFE_ID, MENU_ID))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void rejectsAmbiguousTruncatedPrefixMatches() {
        stubPage1(
                article(108L, "스텔라이브 팝업스토어 입장 안내"),
                article(109L, "스텔라이브 팝업스토어 굿즈 목록")
        );

        assertThatThrownBy(() -> worker.resolveArticle("스텔라이브 팝업스토어...", "작성자", POSTED_AT, CAFE_ID, MENU_ID))
                .isInstanceOf(IllegalStateException.class);
    }

    private void stubPage1(CafeNoticeArticle... articles) {
        when(board.fetchPage(CAFE_ID, MENU_ID, 1)).thenReturn(List.of(articles));
        when(board.fetchPage(CAFE_ID, MENU_ID, 2)).thenReturn(List.of());
        when(board.fetchPage(CAFE_ID, MENU_ID, 3)).thenReturn(List.of());
    }

    private CafeNoticeArticle article(long id, String title) {
        return new CafeNoticeArticle(
                id,
                title,
                "요약",
                "작성자",
                PUBLISHED_AT,
                "https://cafe.naver.com/f-e/cafes/" + CAFE_ID + "/articles/" + id
        );
    }
}
