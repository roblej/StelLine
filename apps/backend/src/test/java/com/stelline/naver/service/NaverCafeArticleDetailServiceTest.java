package com.stelline.naver.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import com.stelline.naver.exception.NaverSearchException;
import com.stelline.naver.exception.NaverSessionExpiredException;

import tools.jackson.databind.json.JsonMapper;

class NaverCafeArticleDetailServiceTest {

    private static final long CAFE_ID = 29424353L;
    private static final long ARTICLE_ID = 123L;

    private HttpServer browserServer;
    private MockRestServiceServer naverServer;
    private NaverCafeArticleDetailService service;
    private NaverSessionMetrics metrics;
    private SimpleMeterRegistry registry;
    private final AtomicReference<BrowserResponse> browserResponse = new AtomicReference<>();

    @BeforeEach
    void setUp() throws IOException {
        browserServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        browserServer.createContext("/articles", this::handleBrowserRequest);
        browserServer.start();

        var builder = RestClient.builder();
        naverServer = MockRestServiceServer.bindTo(builder).build();
        registry = new SimpleMeterRegistry();
        metrics = new NaverSessionMetrics(registry);
        service = new NaverCafeArticleDetailService(
                builder.build(),
                JsonMapper.builder().build(),
                metrics,
                "http://127.0.0.1:" + browserServer.getAddress().getPort(),
                "browser-token"
        );
    }

    @AfterEach
    void tearDown() {
        browserServer.stop(0);
    }

    @Test
    void initialGaugeIsNaNBeforeAnyBrowserCall() {
        assertThat(metrics.isExpired()).isFalse();
        assertThat(registry.get("stelline.naver.session.expired").gauge().value()).isNaN();
        assertThat(registry.get("stelline.naver.session.expired.events").counter().count())
                .isEqualTo(0.0);
    }

    @Test
    void sessionExpired503ThrowsNaverSessionExpiredAndRecordsMetrics() {
        assertThat(registry.get("stelline.naver.session.expired").gauge().value()).isNaN();
        expectNaverUnauthorized();
        browserResponse.set(new BrowserResponse(503,
                "{\"code\":\"NAVER_SESSION_EXPIRED\",\"message\":\"expired\"}"));

        assertThatThrownBy(() -> service.fetch(CAFE_ID, ARTICLE_ID))
                .isInstanceOf(NaverSessionExpiredException.class);

        assertThat(metrics.isExpired()).isTrue();
        assertThat(registry.get("stelline.naver.session.expired").gauge().value()).isEqualTo(1.0);
        assertThat(registry.get("stelline.naver.session.expired.events").counter().count())
                .isEqualTo(1.0);
    }

    @Test
    void other503BodyThrowsNaverSearchException() {
        expectNaverUnauthorized();
        browserResponse.set(new BrowserResponse(503,
                "{\"code\":\"UPSTREAM_UNAVAILABLE\",\"message\":\"retry later\"}"));

        assertThatThrownBy(() -> service.fetch(CAFE_ID, ARTICLE_ID))
                .isInstanceOf(NaverSearchException.class);

        assertThat(metrics.isExpired()).isFalse();
        assertThat(registry.get("stelline.naver.session.expired").gauge().value()).isNaN();
        assertThat(registry.get("stelline.naver.session.expired.events").counter().count())
                .isEqualTo(0.0);
    }

    @Test
    void notFoundReturnsEmptyWithoutTrippingSessionExpiredMetric() {
        expectNaverUnauthorized();
        browserResponse.set(new BrowserResponse(404, ""));

        Optional<?> result = service.fetch(CAFE_ID, ARTICLE_ID);

        assertThat(result).isEmpty();
        assertThat(metrics.isExpired()).isFalse();
        assertThat(registry.get("stelline.naver.session.expired").gauge().value()).isNaN();
        assertThat(registry.get("stelline.naver.session.expired.events").counter().count())
                .isEqualTo(0.0);
    }

    @Test
    void successfulArticleAfterExpiryResetsGauge() {
        expectNaverUnauthorized();
        browserResponse.set(new BrowserResponse(503,
                "{\"code\":\"NAVER_SESSION_EXPIRED\",\"message\":\"expired\"}"));
        assertThatThrownBy(() -> service.fetch(CAFE_ID, ARTICLE_ID))
                .isInstanceOf(NaverSessionExpiredException.class);
        assertThat(metrics.isExpired()).isTrue();
        assertThat(registry.get("stelline.naver.session.expired").gauge().value()).isEqualTo(1.0);

        naverServer.reset();
        expectNaverUnauthorized();
        browserResponse.set(new BrowserResponse(200, """
                {"result":{"article":{
                  "subject":"제목",
                  "contentHtml":"<p>본문</p>",
                  "writer":{"nick":"작성자"}
                }}}
                """));

        var article = service.fetch(CAFE_ID, ARTICLE_ID);

        assertThat(article).isPresent();
        assertThat(article.get().title()).isEqualTo("제목");
        assertThat(article.get().body()).isEqualTo("본문");
        assertThat(metrics.isExpired()).isFalse();
        assertThat(registry.get("stelline.naver.session.expired").gauge().value()).isEqualTo(0.0);
        assertThat(registry.get("stelline.naver.session.expired.events").counter().count())
                .isEqualTo(1.0);
    }

    @Test
    void cleansInvisibleCharactersAndNbspWhilePreservingParagraphBreaks() {
        expectNaverUnauthorized();
        browserResponse.set(new BrowserResponse(200, """
                {"result":{"article":{
                  "subject":"제목",
                  "contentHtml":"<p>첫\\u200b문단&nbsp;입니다\\ufeff</p><p>둘째&nbsp;\\u2060문단</p>",
                  "writer":{"nick":"작성자"}
                }}}
                """));

        var article = service.fetch(CAFE_ID, ARTICLE_ID);

        assertThat(article).isPresent();
        assertThat(article.get().body()).isEqualTo("첫문단 입니다\n\n둘째 문단");
    }

    private void expectNaverUnauthorized() {
        naverServer.expect(requestTo(org.hamcrest.Matchers.containsString(
                        "/cafes/" + CAFE_ID + "/articles/" + ARTICLE_ID)))
                .andRespond(withStatus(HttpStatus.UNAUTHORIZED));
    }

    private void handleBrowserRequest(HttpExchange exchange) throws IOException {
        BrowserResponse configured = browserResponse.get();
        BrowserResponse response = configured == null
                ? new BrowserResponse(404, "")
                : configured;
        byte[] body = response.body().getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.sendResponseHeaders(response.status(), body.length);
        try (OutputStream output = exchange.getResponseBody()) {
            output.write(body);
        }
    }

    private record BrowserResponse(int status, String body) {
    }
}
