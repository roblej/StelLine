package com.stelline.visitor.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import io.micrometer.core.instrument.MeterRegistry;

@SpringBootTest
@Transactional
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

        // Use the persisted hash for exact per-IP assertions within this test transaction.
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
    }

    private double uniqueCount(String bot) {
        return registry.get("stelline.visitor.unique")
                .tags("bot", bot)
                .counter()
                .count();
    }
}
