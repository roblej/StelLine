package com.stelline.visitor.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.stelline.visitor.config.VisitorLogProperties;
import com.stelline.visitor.repository.VisitorLogRepository;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

@SpringBootTest
class VisitorLogServiceIntegrationTest {

    private static final String DESKTOP_UA =
            "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7)";
    private static final String BOT_UA = "curl/8.0";

    @Autowired
    private VisitorLogService visitorLogService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private MeterRegistry registry;

    @Autowired
    private VisitorLogRepository visitorLogRepository;

    @Autowired
    private VisitorLogProperties visitorLogProperties;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @AfterEach
    void cleanUpVisitorData() {
        jdbcTemplate.update("DELETE FROM visitor_log");
        jdbcTemplate.update("DELETE FROM visitor_daily_unique");
        jdbcTemplate.update("DELETE FROM visitor_daily_summary");
    }

    @Test
    void updatesDailySummaryForFirstRepeatAndBotVisits() {
        VisitorLogService service = serviceWithClock(
                new SimpleMeterRegistry(),
                Instant.parse("2026-12-29T01:00:00Z")
        );
        LocalDate today = LocalDate.of(2026, 12, 29);
        SummaryCounts before = summaryFor(today);

        service.recordVisit("/", null, DESKTOP_UA, "198.51.100.21");
        service.recordVisit("/", null, DESKTOP_UA, "198.51.100.21");
        service.recordVisit("/", null, DESKTOP_UA, "198.51.100.22");
        service.recordVisit("/", null, BOT_UA, "198.51.100.23");
        service.recordVisit("/", null, BOT_UA, "198.51.100.23");

        SummaryCounts after = summaryFor(today);
        assertThat(after.views() - before.views()).isEqualTo(3L);
        assertThat(after.uniqueVisitors() - before.uniqueVisitors()).isEqualTo(2L);
        assertThat(after.botViews() - before.botViews()).isEqualTo(2L);
    }

    @Test
    void keepsCumulativeGaugesAcrossMidnightWhileResettingDailyGauges() {
        MutableClock clock = new MutableClock(
                Instant.parse("2026-12-29T01:00:00Z"),
                ZoneOffset.UTC
        );
        SimpleMeterRegistry targetRegistry = new SimpleMeterRegistry();
        VisitorMetrics metrics = new VisitorMetrics(
                targetRegistry,
                visitorLogProperties,
                clock
        );
        VisitorLogService service = new VisitorLogService(
                visitorLogRepository,
                metrics,
                visitorLogProperties,
                jdbcTemplate,
                clock
        );
        service.recordVisit("/", null, DESKTOP_UA, "198.51.100.31");
        service.recordVisit("/", null, BOT_UA, "198.51.100.32");

        clock.set(Instant.parse("2026-12-29T16:00:00Z"));
        service.recordVisit("/", null, DESKTOP_UA, "198.51.100.31");

        assertThat(targetRegistry.get("stelline.visitor.daily.views").gauge().value())
                .isEqualTo(1.0);
        assertThat(targetRegistry.get("stelline.visitor.daily.unique").gauge().value())
                .isEqualTo(1.0);
        assertThat(targetRegistry.get("stelline.visitor.daily.bot.views").gauge().value())
                .isEqualTo(0.0);
        assertThat(targetRegistry.get("stelline.visitor.cumulative.views").gauge().value())
                .isEqualTo(2.0);
        assertThat(targetRegistry.get("stelline.visitor.cumulative.unique").gauge().value())
                .isEqualTo(2.0);
        assertThat(targetRegistry.get("stelline.visitor.cumulative.bot.views").gauge().value())
                .isEqualTo(1.0);

        SummaryCounts dayOneSummary = summaryFor(LocalDate.of(2026, 12, 29));
        SummaryCounts dayTwoSummary = summaryFor(LocalDate.of(2026, 12, 30));
        assertThat(dayOneSummary.views()).isEqualTo(1L);
        assertThat(dayOneSummary.botViews()).isEqualTo(1L);
        assertThat(dayTwoSummary.views()).isEqualTo(1L);
        assertThat(dayTwoSummary.uniqueVisitors()).isEqualTo(1L);
    }

    @Test
    void tracksBotAndHumanFromSameIpSeparately() {
        String ip = "198.51.100.77";
        double humanUniqueBefore = uniqueCount("false");
        double botUniqueBefore = uniqueCount("true");

        visitorLogService.recordVisit("/", null, DESKTOP_UA, ip);
        visitorLogService.recordVisit("/", null, BOT_UA, ip);

        String hash = jdbcTemplate.queryForObject(
                "SELECT visitor_hash FROM visitor_log WHERE user_agent = ? "
                        + "ORDER BY id DESC LIMIT 1",
                String.class,
                BOT_UA
        );
        List<Boolean> botFlags = jdbcTemplate.queryForList(
                "SELECT bot FROM visitor_daily_unique WHERE visitor_hash = ?",
                Boolean.class,
                hash
        );
        assertThat(botFlags).containsExactlyInAnyOrder(false, true);
        assertThat(uniqueCount("false") - humanUniqueBefore).isEqualTo(1.0);
        assertThat(uniqueCount("true") - botUniqueBefore).isEqualTo(1.0);
    }

    @Test
    void duplicateVisitsDoNotDoubleCountUniqueVisitors() {
        String ip = "198.51.100.88";
        double humanUniqueBefore = uniqueCount("false");

        visitorLogService.recordVisit("/", null, DESKTOP_UA, ip);
        visitorLogService.recordVisit("/", null, DESKTOP_UA, ip);

        // Use the persisted hash for exact per-IP assertions.
        String hash = jdbcTemplate.queryForObject(
                "SELECT visitor_hash FROM visitor_log WHERE user_agent = ? "
                        + "ORDER BY id DESC LIMIT 1",
                String.class,
                DESKTOP_UA
        );
        Integer logsForHash = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM visitor_log WHERE visitor_hash = ?",
                Integer.class,
                hash
        );
        Integer uniqueForHash = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM visitor_daily_unique WHERE visitor_hash = ? AND bot = false",
                Integer.class,
                hash
        );
        assertThat(logsForHash).isEqualTo(2);
        assertThat(uniqueForHash).isEqualTo(1);
        assertThat(uniqueCount("false") - humanUniqueBefore).isEqualTo(1.0);
    }

    @Test
    void updatesMetricsOnlyAfterTransactionCommits() {
        TransactionTemplate transactionTemplate =
                new TransactionTemplate(transactionManager);
        double dailyViewsBefore = dailyGauge("stelline.visitor.daily.views");
        double dailyUniqueBefore = dailyGauge("stelline.visitor.daily.unique");
        double cumulativeViewsBefore = cumulativeGauge("stelline.visitor.cumulative.views");
        double uniqueBefore = uniqueCount("false");

        transactionTemplate.executeWithoutResult(status -> {
            visitorLogService.recordVisit(
                    "/",
                    null,
                    DESKTOP_UA,
                    "198.51.100.90"
            );
            assertThat(dailyGauge("stelline.visitor.daily.views"))
                    .isEqualTo(dailyViewsBefore);
            assertThat(dailyGauge("stelline.visitor.daily.unique"))
                    .isEqualTo(dailyUniqueBefore);
            assertThat(cumulativeGauge("stelline.visitor.cumulative.views"))
                    .isEqualTo(cumulativeViewsBefore);
            assertThat(uniqueCount("false")).isEqualTo(uniqueBefore);
        });

        assertThat(dailyGauge("stelline.visitor.daily.views"))
                .isEqualTo(dailyViewsBefore + 1.0);
        assertThat(dailyGauge("stelline.visitor.daily.unique"))
                .isEqualTo(dailyUniqueBefore + 1.0);
        assertThat(cumulativeGauge("stelline.visitor.cumulative.views"))
                .isEqualTo(cumulativeViewsBefore + 1.0);
        assertThat(uniqueCount("false")).isEqualTo(uniqueBefore + 1.0);
    }

    @Test
    void doesNotUpdateMetricsWhenTransactionRollsBack() {
        TransactionTemplate transactionTemplate =
                new TransactionTemplate(transactionManager);
        double dailyViewsBefore = dailyGauge("stelline.visitor.daily.views");
        double dailyUniqueBefore = dailyGauge("stelline.visitor.daily.unique");
        double cumulativeViewsBefore = cumulativeGauge("stelline.visitor.cumulative.views");
        double cumulativeUniqueBefore = cumulativeGauge("stelline.visitor.cumulative.unique");
        double uniqueBefore = uniqueCount("false");

        transactionTemplate.executeWithoutResult(status -> {
            visitorLogService.recordVisit(
                    "/",
                    null,
                    DESKTOP_UA,
                    "198.51.100.91"
            );
            status.setRollbackOnly();
        });

        assertThat(dailyGauge("stelline.visitor.daily.views"))
                .isEqualTo(dailyViewsBefore);
        assertThat(dailyGauge("stelline.visitor.daily.unique"))
                .isEqualTo(dailyUniqueBefore);
        assertThat(cumulativeGauge("stelline.visitor.cumulative.views"))
                .isEqualTo(cumulativeViewsBefore);
        assertThat(cumulativeGauge("stelline.visitor.cumulative.unique"))
                .isEqualTo(cumulativeUniqueBefore);
        assertThat(uniqueCount("false")).isEqualTo(uniqueBefore);
    }

    @Test
    void purgesExpiredVisitorLogsAndDailyUniqueRows() {
        LocalDate oldDate = LocalDate.of(2000, 1, 1);
        String oldHash = "expired-purge-hash";
        jdbcTemplate.update(
                "INSERT INTO visitor_log "
                        + "(visit_date, visitor_hash, path, device_type, bot, visited_at) "
                        + "VALUES (?, ?, ?, ?, ?, CURRENT_TIMESTAMP)",
                oldDate,
                oldHash,
                "/",
                "DESKTOP",
                false
        );
        jdbcTemplate.update(
                "INSERT INTO visitor_daily_unique (visit_date, visitor_hash, bot) "
                        + "VALUES (?, ?, ?)",
                oldDate,
                oldHash,
                false
        );
        jdbcTemplate.update(
                "INSERT INTO visitor_daily_summary "
                        + "(visit_date, views, unique_visitors, bot_views) "
                        + "VALUES (?, ?, ?, ?)",
                oldDate,
                7L,
                3L,
                2L
        );

        long deleted = visitorLogService.purgeExpiredLogs();

        assertThat(deleted).isGreaterThanOrEqualTo(1L);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM visitor_log WHERE visitor_hash = ?",
                Integer.class,
                oldHash
        )).isZero();
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM visitor_daily_unique WHERE visitor_hash = ?",
                Integer.class,
                oldHash
        )).isZero();
        SummaryCounts summary = summaryFor(oldDate);
        assertThat(summary.views()).isEqualTo(7L);
        assertThat(summary.uniqueVisitors()).isEqualTo(3L);
        assertThat(summary.botViews()).isEqualTo(2L);

        // Re-syncing metrics from the permanent summary restores the cumulative totals.
        SimpleMeterRegistry resyncRegistry = new SimpleMeterRegistry();
        VisitorLogService resyncService = serviceWithClock(
                resyncRegistry,
                Instant.parse("2026-12-29T01:00:00Z")
        );
        resyncService.syncOnStartup();
        assertThat(resyncRegistry.get("stelline.visitor.cumulative.views").gauge().value())
                .isGreaterThanOrEqualTo(7.0);
        assertThat(resyncRegistry.get("stelline.visitor.cumulative.unique").gauge().value())
                .isGreaterThanOrEqualTo(3.0);
        assertThat(resyncRegistry.get("stelline.visitor.cumulative.bot.views").gauge().value())
                .isGreaterThanOrEqualTo(2.0);
    }

    private VisitorLogService serviceWithClock(
            SimpleMeterRegistry targetRegistry,
            Instant instant
    ) {
        Clock clock = Clock.fixed(instant, ZoneOffset.UTC);
        VisitorMetrics metrics = new VisitorMetrics(
                targetRegistry,
                visitorLogProperties,
                clock
        );
        return new VisitorLogService(
                visitorLogRepository,
                metrics,
                visitorLogProperties,
                jdbcTemplate,
                clock
        );
    }

    private SummaryCounts summaryFor(LocalDate date) {
        List<SummaryCounts> rows = jdbcTemplate.query(
                "SELECT views, unique_visitors, bot_views "
                        + "FROM visitor_daily_summary WHERE visit_date = ?",
                (rs, rowNum) -> new SummaryCounts(
                        rs.getLong("views"),
                        rs.getLong("unique_visitors"),
                        rs.getLong("bot_views")
                ),
                date
        );
        return rows.isEmpty() ? new SummaryCounts(0L, 0L, 0L) : rows.get(0);
    }

    private double uniqueCount(String bot) {
        return registry.get("stelline.visitor.unique")
                .tags("bot", bot)
                .counter()
                .count();
    }

    private double dailyGauge(String name) {
        return registry.get(name).gauge().value();
    }

    private double cumulativeGauge(String name) {
        return registry.get(name).gauge().value();
    }

    private record SummaryCounts(long views, long uniqueVisitors, long botViews) {
    }

    private static final class MutableClock extends Clock {

        private final AtomicReference<Instant> instant;
        private final ZoneId zone;

        private MutableClock(Instant initial, ZoneId zone) {
            this.instant = new AtomicReference<>(initial);
            this.zone = zone;
        }

        private void set(Instant next) {
            instant.set(next);
        }

        @Override
        public ZoneId getZone() {
            return zone;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return new MutableClock(instant.get(), zone);
        }

        @Override
        public Instant instant() {
            return instant.get();
        }
    }
}
