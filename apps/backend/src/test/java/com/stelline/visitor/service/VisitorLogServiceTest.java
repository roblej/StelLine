package com.stelline.visitor.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcTemplate;

import com.stelline.visitor.config.VisitorLogProperties;
import com.stelline.visitor.domain.DeviceType;
import com.stelline.visitor.domain.VisitorLog;
import com.stelline.visitor.repository.VisitorLogRepository;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

class VisitorLogServiceTest {

    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");
    private static final Instant NOW = Instant.parse("2026-12-29T01:00:00Z");
    private static final String DESKTOP_UA =
            "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) Chime/1.0";

    private VisitorLogRepository repository;
    private JdbcTemplate jdbcTemplate;
    private SimpleMeterRegistry registry;
    private VisitorLogProperties properties;
    private VisitorMetrics metrics;

    @BeforeEach
    void setUp() {
        repository = mock(VisitorLogRepository.class);
        jdbcTemplate = mock(JdbcTemplate.class);
        given(jdbcTemplate.update(anyString(), any(), any(), any())).willReturn(1);
        properties = new VisitorLogProperties("test-salt", 30, "Asia/Seoul");
    }

    private VisitorLogService serviceAt(Instant instant) {
        registry = new SimpleMeterRegistry();
        Clock clock = Clock.fixed(instant, ZoneOffset.UTC);
        metrics = new VisitorMetrics(registry, properties, clock);
        return new VisitorLogService(repository, metrics, properties, jdbcTemplate, clock);
    }

    private List<VisitorLog> captureSaved(int times) {
        ArgumentCaptor<VisitorLog> captor = ArgumentCaptor.forClass(VisitorLog.class);
        verify(repository, times(times)).save(captor.capture());
        return new ArrayList<>(captor.getAllValues());
    }

    @Test
    void hashesVisitorPerDayAndChangesHashOnDateRollover() {
        VisitorLogService dayOne = serviceAt(NOW);
        dayOne.recordVisit("/", null, DESKTOP_UA, "203.0.113.10");
        dayOne.recordVisit("/", null, DESKTOP_UA, "203.0.113.10");

        VisitorLogService dayTwo = serviceAt(Instant.parse("2026-12-29T16:00:00Z"));
        dayTwo.recordVisit("/", null, DESKTOP_UA, "203.0.113.10");

        List<VisitorLog> saved = captureSaved(3);
        String hashDayOne = saved.get(0).getVisitorHash();
        assertThat(hashDayOne).matches("[0-9a-f]{64}");
        assertThat(saved.get(1).getVisitorHash()).isEqualTo(hashDayOne);
        assertThat(saved.get(2).getVisitDate())
                .isEqualTo(LocalDate.of(2026, 12, 30));
        assertThat(saved.get(2).getVisitorHash()).isNotEqualTo(hashDayOne);
    }

    @Test
    void classifiesBotMobileDesktopAndUnknownUserAgents() {
        VisitorLogService service = serviceAt(NOW);
        service.recordVisit("/", null, "Mozilla/5.0 (compatible; Googlebot/2.1)", "1.1.1.1");
        service.recordVisit("/", null, "Mozilla/5.0 (iPhone; CPU iPhone OS 17_0)", "1.1.1.2");
        service.recordVisit("/", null, DESKTOP_UA, "1.1.1.3");
        service.recordVisit("/", null, null, "1.1.1.4");

        List<VisitorLog> saved = captureSaved(4);
        assertThat(saved.get(0).getDeviceType()).isEqualTo(DeviceType.BOT);
        assertThat(saved.get(0).isBot()).isTrue();
        assertThat(saved.get(1).getDeviceType()).isEqualTo(DeviceType.MOBILE);
        assertThat(saved.get(1).isBot()).isFalse();
        assertThat(saved.get(2).getDeviceType()).isEqualTo(DeviceType.DESKTOP);
        assertThat(saved.get(2).isBot()).isFalse();
        assertThat(saved.get(3).getDeviceType()).isEqualTo(DeviceType.UNKNOWN);
        assertThat(saved.get(3).isBot()).isFalse();
    }

    @Test
    void deduplicatesUniqueVisitorsWithinTheSameDay() {
        given(jdbcTemplate.update(anyString(), any(), any(), any())).willReturn(1, 0);

        VisitorLogService service = serviceAt(NOW);
        service.recordVisit("/", null, DESKTOP_UA, "198.51.100.1");
        service.recordVisit("/", null, DESKTOP_UA, "198.51.100.1");

        assertThat(registry.get("stelline.visitor.views")
                .tags("bot", "false", "device", "desktop")
                .counter().count()).isEqualTo(2.0);
        assertThat(registry.get("stelline.visitor.unique")
                .tags("bot", "false")
                .counter().count()).isEqualTo(1.0);
        assertThat(registry.get("stelline.visitor.daily.views").gauge().value())
                .isEqualTo(2.0);
        assertThat(registry.get("stelline.visitor.daily.unique").gauge().value())
                .isEqualTo(1.0);
    }

    @Test
    void normalizesAndTruncatesPathAndReferrer() {
        VisitorLogService service = serviceAt(NOW);
        service.recordVisit("events/abc", "   ", " x ", "1.2.3.4");
        String longPath = "/" + "a".repeat(400);
        String longReferrer = "https://example.com/" + "b".repeat(600);
        service.recordVisit(longPath, longReferrer, DESKTOP_UA, "1.2.3.5");

        List<VisitorLog> saved = captureSaved(2);
        assertThat(saved.get(0).getPath()).isEqualTo("/events/abc");
        assertThat(saved.get(0).getReferrer()).isNull();
        assertThat(saved.get(0).getUserAgent()).isEqualTo("x");
        assertThat(saved.get(1).getPath()).hasSize(255).startsWith("/");
        assertThat(saved.get(1).getReferrer()).hasSize(512);
        assertThat(saved.get(1).getPath()).isEqualTo(longPath.substring(0, 255));
    }

    @Test
    void updatesMetricsCountersAndGaugesForBotsAndNonBots() {
        VisitorLogService service = serviceAt(NOW);
        service.recordVisit("/", null, DESKTOP_UA, "10.0.0.1");
        service.recordVisit("/", null, "curl/8.0", "10.0.0.2");

        assertThat(registry.get("stelline.visitor.daily.views").gauge().value())
                .isEqualTo(1.0);
        assertThat(registry.get("stelline.visitor.daily.unique").gauge().value())
                .isEqualTo(1.0);
        assertThat(registry.get("stelline.visitor.daily.bot.views").gauge().value())
                .isEqualTo(1.0);
        assertThat(registry.get("stelline.visitor.views")
                .tags("bot", "true", "device", "bot")
                .counter().count()).isEqualTo(1.0);
        assertThat(registry.get("stelline.visitor.unique")
                .tags("bot", "true")
                .counter().count()).isEqualTo(1.0);

        // Ensure all pre-registered series exist on startup.
        assertThat(registry.get("stelline.visitor.views")
                .tags("bot", "false", "device", "desktop").counter().count()).isEqualTo(1.0);
        assertThat(registry.get("stelline.visitor.views")
                .tags("bot", "false", "device", "mobile").counter().count()).isZero();
        assertThat(registry.get("stelline.visitor.views")
                .tags("bot", "false", "device", "unknown").counter().count()).isZero();
        assertThat(registry.get("stelline.visitor.daily.bot.views").gauge()).isNotNull();
    }

    @Test
    void purgesLogsOlderThanRetentionWindow() {
        given(repository.deleteOlderThan(any())).willReturn(3);

        VisitorLogService service = serviceAt(NOW);
        long deleted = service.purgeExpiredLogs();

        assertThat(deleted).isEqualTo(3L);
        verify(repository).deleteOlderThan(LocalDate.of(2026, 11, 29));
        verify(jdbcTemplate).update(
                "DELETE FROM visitor_daily_unique WHERE visit_date < ?",
                LocalDate.of(2026, 11, 29)
        );
    }

    @Test
    void incrementsCumulativeGaugesForHumanAndBotVisits() {
        given(jdbcTemplate.update(anyString(), any(), any(), any())).willReturn(1, 0, 1, 0, 1);

        VisitorLogService service = serviceAt(NOW);
        service.recordVisit("/", null, DESKTOP_UA, "203.0.113.20");
        service.recordVisit("/", null, DESKTOP_UA, "203.0.113.20");
        service.recordVisit("/", null, "curl/8.0", "203.0.113.21");

        assertThat(registry.get("stelline.visitor.cumulative.views").gauge().value())
                .isEqualTo(2.0);
        assertThat(registry.get("stelline.visitor.cumulative.unique").gauge().value())
                .isEqualTo(1.0);
        assertThat(registry.get("stelline.visitor.cumulative.bot.views").gauge().value())
                .isEqualTo(1.0);
    }

    @Test
    void resetsDailyGaugesOnMidnightRolloverButKeepsCumulativeGauges() {
        Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
        registry = new SimpleMeterRegistry();
        metrics = new VisitorMetrics(registry, properties, clock);
        metrics.syncDailyCounts(LocalDate.of(2026, 12, 29), 0, 0, 0);

        metrics.recordVisit(LocalDate.of(2026, 12, 29), DeviceType.DESKTOP, false, true);
        metrics.recordVisit(LocalDate.of(2026, 12, 29), DeviceType.BOT, true, true);
        assertThat(registry.get("stelline.visitor.cumulative.views").gauge().value())
                .isEqualTo(1.0);
        assertThat(registry.get("stelline.visitor.cumulative.unique").gauge().value())
                .isEqualTo(1.0);
        assertThat(registry.get("stelline.visitor.cumulative.bot.views").gauge().value())
                .isEqualTo(1.0);

        metrics.recordVisit(LocalDate.of(2026, 12, 30), DeviceType.DESKTOP, false, true);

        assertThat(registry.get("stelline.visitor.daily.views").gauge().value())
                .isEqualTo(0.0);
        assertThat(registry.get("stelline.visitor.daily.unique").gauge().value())
                .isEqualTo(0.0);
        assertThat(registry.get("stelline.visitor.daily.bot.views").gauge().value())
                .isEqualTo(0.0);
        assertThat(registry.get("stelline.visitor.cumulative.views").gauge().value())
                .isEqualTo(2.0);
        assertThat(registry.get("stelline.visitor.cumulative.unique").gauge().value())
                .isEqualTo(2.0);
        assertThat(registry.get("stelline.visitor.cumulative.bot.views").gauge().value())
                .isEqualTo(1.0);
    }

    @Test
    void doesNotDeleteVisitorDailySummaryWhenPurgingExpiredLogs() {
        given(repository.deleteOlderThan(any())).willReturn(2);

        VisitorLogService service = serviceAt(NOW);
        service.purgeExpiredLogs();

        verify(jdbcTemplate, never()).update(
                contains("visitor_daily_summary"),
                any(Object.class)
        );
    }

    @Test
    void usesRandomFallbackSaltWhenConfiguredSaltIsBlank() {
        properties = new VisitorLogProperties("  ", 30, "Asia/Seoul");

        VisitorLogService first = serviceAt(NOW);
        first.recordVisit("/", null, DESKTOP_UA, "192.0.2.10");
        VisitorLogService second = serviceAt(NOW);
        second.recordVisit("/", null, DESKTOP_UA, "192.0.2.10");

        List<VisitorLog> saved = captureSaved(2);
        assertThat(saved.get(0).getVisitorHash()).matches("[0-9a-f]{64}");
        assertThat(saved.get(1).getVisitorHash())
                .matches("[0-9a-f]{64}")
                .isNotEqualTo(saved.get(0).getVisitorHash());
    }
}
