package com.stelline.analysis;

import java.net.URI;
import java.net.http.HttpClient;
import java.text.Normalizer;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import com.stelline.monitoring.StelLinePipelineMetrics;
import com.stelline.naver.config.NaverCafeBoardProperties;
import com.stelline.naver.dto.CafeNoticeArticle;
import com.stelline.naver.exception.NaverSessionExpiredException;
import com.stelline.naver.service.NaverCafeNoticeBoardService;
import com.stelline.naver.service.NaverCafeArticleDetailService;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@Component
@EnableScheduling
@ConditionalOnProperty(name = "stelline.analysis.worker-enabled", havingValue = "true")
public class CafeAnalysisWorker {

    private static final Logger log = LoggerFactory.getLogger(CafeAnalysisWorker.class);
    private static final Pattern WHITESPACE = Pattern.compile("\\s+");

    private final JdbcTemplate jdbc;
    private final NaverCafeNoticeBoardService board;
    private final NaverCafeArticleDetailService details;
    private final CafeAnalysisPersistence persistence;
    private final RestClient llm;
    private final JsonMapper mapper;
    private final Cafe testCafe;
    private final Cafe productionCafe;
    private final URI llmUrl;
    private final String model;
    private final StelLinePipelineMetrics metrics;

    public CafeAnalysisWorker(
            JdbcTemplate jdbc,
            NaverCafeNoticeBoardService board,
            NaverCafeArticleDetailService details,
            CafeAnalysisPersistence persistence,
            JsonMapper mapper,
            NaverCafeBoardProperties productionBoard,
            @Value("${stelline.analysis.cafe-name}") String testName,
            @Value("${stelline.analysis.cafe-id}") long testId,
            @Value("${stelline.analysis.production-cafe-name}") String productionName,
            @Value("${stelline.analysis.llm-url}") URI llmUrl,
            @Value("${stelline.analysis.model}") String model,
            StelLinePipelineMetrics metrics
    ) {
        this.jdbc = jdbc;
        this.board = board;
        this.details = details;
        this.persistence = persistence;
        this.mapper = mapper;
        if (testName.isBlank() || productionName.isBlank() || testId <= 0
                || testId == productionBoard.cafeId() || model.isBlank()) {
            throw new IllegalArgumentException("Missing cafe analysis worker configuration");
        }
        this.testCafe = new Cafe(testId, 0, testName.strip(), true);
        this.productionCafe = new Cafe(
                productionBoard.cafeId(), productionBoard.noticeMenuId(), productionName.strip(), false);
        this.llmUrl = llmUrl;
        this.model = model;
        this.metrics = metrics;
        this.llm = client(Duration.ofMinutes(4));
    }

    public boolean accepts(String notificationTitle) {
        return route(notificationTitle) != null;
    }

    public boolean enqueue(String hash, String title, String author, long postedAt, String notificationTitle) {
        var cafe = route(notificationTitle);
        if (cafe == null) {
            throw new IllegalArgumentException("Cafe name is not configured for analysis");
        }
        return jdbc.update("""
                INSERT INTO cafe_analysis_job
                    (payload_hash, article_title, author_name, notification_posted_at, source_cafe_id)
                VALUES (?, ?, ?, ?, ?) ON CONFLICT (payload_hash) DO NOTHING
                """, hash.toLowerCase(java.util.Locale.ROOT), title, author, postedAt, cafe.id()) > 0;
    }

    private Cafe route(String name) {
        if (testCafe.name().equalsIgnoreCase(name.strip())) {
            return testCafe;
        }
        return productionCafe.name().equalsIgnoreCase(name.strip()) ? productionCafe : null;
    }

    @Scheduled(fixedDelay = 5000)
    public void processNext() {
        jdbc.query("""
                UPDATE cafe_analysis_job
                SET next_attempt_at = ?, source_cafe_id = COALESCE(source_cafe_id, ?)
                WHERE payload_hash = (
                    SELECT payload_hash FROM cafe_analysis_job
                    WHERE completed_at IS NULL AND notification_posted_at > 0
                    AND (source_cafe_id IS NOT NULL OR author_name IS NOT NULL)
                    AND next_attempt_at <= CURRENT_TIMESTAMP
                    ORDER BY next_attempt_at LIMIT 1 FOR UPDATE SKIP LOCKED
                )
                RETURNING payload_hash, article_title, author_name, notification_posted_at, source_cafe_id, source_article_id
                """, (row, index) -> new Job(row.getString(1), row.getString(2),
                        row.getString(3), row.getLong(4), row.getLong(5), row.getObject(6, Long.class)),
                OffsetDateTime.now().plusMinutes(10), testCafe.id()).stream().findFirst().ifPresent(this::process);
        metrics.updatePendingJobs(countPendingJobs());
    }

    private long countPendingJobs() {
        Long count = jdbc.queryForObject("""
                SELECT COUNT(*) FROM cafe_analysis_job
                WHERE completed_at IS NULL AND notification_posted_at > 0
                AND (source_cafe_id IS NOT NULL OR author_name IS NOT NULL)
                """, Long.class);
        return count == null ? 0L : count;
    }

    void process(Job job) {
        try {
            Cafe cafe = job.cafeId() == testCafe.id() ? testCafe : productionCafe;
            if (cafe.id() != job.cafeId()) {
                throw new IllegalStateException("Queued cafe is no longer configured");
            }
            analyze(job, cafe);
            metrics.recordJobSuccess();
        } catch (NaverSessionExpiredException ex) {
            metrics.recordJobSessionExpired();
            log.error("Naver browser login session expired while processing cafe analysis job {} (cafeId={}). Re-login the dedicated Chromium profile.", job.hash(), job.cafeId());
        } catch (RuntimeException ex) {
            metrics.recordJobError();
            log.warn("Cafe analysis job {} will retry ({}: {})", job.hash(), ex.getClass().getSimpleName(), ex.getMessage());
        }
    }

    private void analyze(Job job, Cafe cafe) {
        var match = job.articleId() == null ? resolveArticle(job, cafe) : knownArticle(job, cafe);
        long articleId = match.articleId();
        persistence.prepareReview(cafe.id(), cafe.test(), match);
        var detail = details.fetch(cafe.id(), articleId)
                .orElseThrow(() -> new IllegalStateException("Full cafe article body is unavailable"));
        String body = detail.body() == null ? "" : detail.body();
        String source = CafeAnalysisPrompt.formatUserMessage(match.title(), match.publishedAt(), body);
        String response;
        var sample = metrics.startLlmRequest();
        boolean llmSucceeded = false;
        try {
            response = llm.post().uri(llmUrl).contentType(MediaType.APPLICATION_JSON)
                    .body(CafeAnalysisPrompt.buildChatRequest(model, source)).retrieve().body(String.class);
            llmSucceeded = true;
        } finally {
            metrics.finishLlmRequest(sample, llmSucceeded);
        }
        JsonNode output = CafeAnalysisPrompt.parseChatResponse(mapper, response);
        var result = mapper.writeValueAsString(Map.of("articleId", articleId, "model", model,
                "sourceCompleteness", "FULL", "analysis", output));
        persistence.complete(job.hash(), cafe.id(), cafe.test(), match, body, output, result);
    }

    private CafeNoticeArticle knownArticle(Job job, Cafe cafe) {
        return new CafeNoticeArticle(job.articleId(), job.title(), null, job.author(),
                Instant.ofEpochMilli(job.postedAt()),
                "https://cafe.naver.com/f-e/cafes/" + cafe.id() + "/articles/" + job.articleId());
    }

    private CafeNoticeArticle resolveArticle(Job job, Cafe cafe) {
        return resolveArticle(job.title(), job.author(), job.postedAt(), cafe.id(), cafe.menu());
    }

    CafeNoticeArticle resolveArticle(String title, String author, long postedAt, long cafeId, long menuId) {
        if (postedAt <= 0) {
            throw new IllegalStateException("Notification lacks a posting time");
        }
        String normalizedJobTitle = normalizeTitle(title);
        String truncatedPrefix = truncatedPrefix(normalizedJobTitle);
        Instant notified = Instant.ofEpochMilli(postedAt);
        Instant earliest = notified.minus(Duration.ofMinutes(15));
        Instant latest = notified.plusSeconds(5);
        Map<Long, CafeNoticeArticle> exactMatches = new LinkedHashMap<>();
        Map<Long, CafeNoticeArticle> prefixMatches = new LinkedHashMap<>();
        for (int page = 1; page <= 3; page++) {
            var articles = board.fetchPage(cafeId, menuId, page);
            if (articles.isEmpty()) {
                break;
            }
            for (var article : articles) {
                if ((author != null && !author.equals(article.authorName()))
                        || article.publishedAt().isBefore(earliest)
                        || article.publishedAt().isAfter(latest)) {
                    continue;
                }
                String normalizedArticleTitle = normalizeTitle(article.title());
                if (normalizedArticleTitle.equals(normalizedJobTitle)) {
                    exactMatches.putIfAbsent(article.articleId(), article);
                } else if (truncatedPrefix != null && normalizedArticleTitle.startsWith(truncatedPrefix)) {
                    prefixMatches.putIfAbsent(article.articleId(), article);
                }
            }
        }
        if (exactMatches.size() == 1) {
            return exactMatches.values().iterator().next();
        }
        if (exactMatches.isEmpty() && prefixMatches.size() == 1) {
            return prefixMatches.values().iterator().next();
        }
        throw new IllegalStateException("Expected one article matching the notification");
    }

    private static String normalizeTitle(String value) {
        if (value == null) {
            return "";
        }
        String normalized = Normalizer.normalize(value, Normalizer.Form.NFKC);
        return WHITESPACE.matcher(normalized).replaceAll(" ").strip();
    }

    private static String truncatedPrefix(String normalizedTitle) {
        if (normalizedTitle == null || !normalizedTitle.endsWith("...")) {
            return null;
        }
        String prefix = normalizedTitle.substring(0, normalizedTitle.length() - 3).stripTrailing();
        return prefix.isEmpty() ? null : prefix;
    }

    private static RestClient client(Duration timeout) {
        var factory = new JdkClientHttpRequestFactory(
                HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build());
        factory.setReadTimeout(timeout);
        return RestClient.builder().requestFactory(factory).build();
    }

    private record Cafe(long id, long menu, String name, boolean test) {
    }

    record Job(String hash, String title, String author, long postedAt, long cafeId, Long articleId) {
    }
}
