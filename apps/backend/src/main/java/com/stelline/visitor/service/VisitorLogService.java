package com.stelline.visitor.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import com.stelline.visitor.config.VisitorLogProperties;
import com.stelline.visitor.domain.DeviceType;
import com.stelline.visitor.domain.VisitorLog;
import com.stelline.visitor.repository.VisitorLogRepository;

@Service
public class VisitorLogService {

    private static final Logger log =
            LoggerFactory.getLogger(VisitorLogService.class);

    private static final String DEFAULT_SALT = "stelline-default-visitor-salt";
    private static final int MAX_PATH_LENGTH = 255;
    private static final int MAX_TEXT_LENGTH = 512;
    private static final int RANDOM_SALT_BYTES = 32;

    private static final List<String> BOT_KEYWORDS = List.of(
            "bot",
            "crawler",
            "spider",
            "slurp",
            "curl",
            "wget",
            "python-requests",
            "headless",
            "lighthouse",
            "uptime",
            "monitor",
            "pingdom",
            "facebookexternalhit",
            "kakaotalk-scrap",
            "slackbot",
            "discordbot",
            "go-http-client",
            "axios"
    );
    private static final List<String> MOBILE_KEYWORDS = List.of(
            "mobile",
            "android",
            "iphone",
            "ipad",
            "ipod"
    );

    private final VisitorLogRepository repository;
    private final VisitorMetrics visitorMetrics;
    private final VisitorLogProperties properties;
    private final JdbcTemplate jdbcTemplate;
    private final Clock clock;
    private final ZoneId zoneId;
    private final String hashSalt;
    private final Object metricsSyncLock = new Object();

    @Autowired
    public VisitorLogService(
            VisitorLogRepository repository,
            VisitorMetrics visitorMetrics,
            VisitorLogProperties properties,
            JdbcTemplate jdbcTemplate
    ) {
        this(repository, visitorMetrics, properties, jdbcTemplate, Clock.systemUTC());
    }

    public VisitorLogService(
            VisitorLogRepository repository,
            VisitorMetrics visitorMetrics,
            VisitorLogProperties properties,
            JdbcTemplate jdbcTemplate,
            Clock clock
    ) {
        this.repository = repository;
        this.visitorMetrics = visitorMetrics;
        this.properties = properties;
        this.jdbcTemplate = jdbcTemplate;
        this.clock = clock;
        this.zoneId = ZoneId.of(properties.timezone());
        String configuredSalt = properties.hashSalt();
        if (configuredSalt == null || configuredSalt.isBlank()) {
            this.hashSalt = generateRandomSalt();
            log.error("VISITOR_HASH_SALT is not configured; generated an ephemeral "
                    + "random salt for this process. Set VISITOR_HASH_SALT for production.");
        } else {
            this.hashSalt = configuredSalt;
        }
    }

    @EventListener(ApplicationReadyEvent.class)
    public void syncOnStartup() {
        if (DEFAULT_SALT.equals(hashSalt)) {
            log.warn("Visitor log hash salt is using the development default value. "
                    + "Set VISITOR_HASH_SALT for production.");
        }
        try {
            syncDailyCounts(currentDate());
        } catch (RuntimeException exception) {
            log.warn("Skipped syncing visitor daily counts on startup: {}",
                    exception.getClass().getSimpleName());
        }
    }

    @Transactional
    public void recordVisit(
            String rawPath,
            String rawReferrer,
            String rawUserAgent,
            String clientIp
    ) {
        LocalDate visitDate = currentDate();

        String path = normalizePath(rawPath);
        String referrer = normalizeText(rawReferrer);
        String userAgent = normalizeText(rawUserAgent);
        Classification classification = classify(userAgent);
        String normalizedIp = normalizeIp(clientIp);
        String visitorHash = hashVisitor(hashSalt, visitDate, normalizedIp);

        int insertedUnique = jdbcTemplate.update(
                "INSERT INTO visitor_daily_unique (visit_date, visitor_hash, bot) "
                        + "VALUES (?, ?, ?) ON CONFLICT DO NOTHING",
                visitDate,
                visitorHash,
                classification.bot()
        );
        boolean firstVisitToday = insertedUnique == 1;

        VisitorLog entry = VisitorLog.record(
                visitDate,
                visitorHash,
                path,
                referrer,
                userAgent,
                classification.deviceType(),
                classification.bot(),
                Instant.now(clock)
        );
        repository.save(entry);

        updateDailySummary(
                visitDate,
                classification.bot(),
                firstVisitToday
        );

        recordMetricsAfterCommit(
                visitDate,
                classification.deviceType(),
                classification.bot(),
                firstVisitToday
        );
    }

    private void recordMetricsAfterCommit(
            LocalDate visitDate,
            DeviceType deviceType,
            boolean bot,
            boolean firstVisitToday
    ) {
        Runnable metricsUpdate = () -> {
            synchronized (metricsSyncLock) {
                visitorMetrics.recordVisit(
                        visitDate,
                        deviceType,
                        bot,
                        firstVisitToday
                );
            }
        };

        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            TransactionSynchronizationManager.registerSynchronization(
                    new TransactionSynchronization() {
                        @Override
                        public void afterCommit() {
                            metricsUpdate.run();
                        }
                    }
            );
        } else {
            metricsUpdate.run();
        }
    }

    @Transactional
    @Scheduled(cron = "0 0 4 * * *", zone = "${stelline.visitor.timezone:Asia/Seoul}")
    public long purgeExpiredLogs() {
        LocalDate cutoffDate = currentDate().minusDays(properties.retentionDays());
        int deletedLogs = repository.deleteOlderThan(cutoffDate);
        jdbcTemplate.update(
                "DELETE FROM visitor_daily_unique WHERE visit_date < ?",
                cutoffDate
        );
        return deletedLogs;
    }

    private void updateDailySummary(
            LocalDate visitDate,
            boolean bot,
            boolean firstVisitToday
    ) {
        int viewsDelta = bot ? 0 : 1;
        int uniqueDelta = (!bot && firstVisitToday) ? 1 : 0;
        int botViewsDelta = bot ? 1 : 0;

        jdbcTemplate.update(
                "INSERT INTO visitor_daily_summary "
                        + "(visit_date, views, unique_visitors, bot_views, updated_at) "
                        + "VALUES (?, 0, 0, 0, CURRENT_TIMESTAMP) ON CONFLICT DO NOTHING",
                visitDate
        );
        jdbcTemplate.update(
                "UPDATE visitor_daily_summary "
                        + "SET views = views + ?, unique_visitors = unique_visitors + ?, "
                        + "bot_views = bot_views + ?, updated_at = CURRENT_TIMESTAMP "
                        + "WHERE visit_date = ?",
                viewsDelta,
                uniqueDelta,
                botViewsDelta,
                visitDate
        );
    }

    private void syncDailyCounts(LocalDate today) {
        synchronized (metricsSyncLock) {
            long dailyViews = repository.countByVisitDateAndBotFalse(today);
            long dailyUnique =
                    repository.countDistinctVisitorsByVisitDateAndBotFalse(today);
            long dailyBotViews = repository.countByVisitDateAndBotTrue(today);
            CumulativeCounts counts = loadCumulativeCounts();
            visitorMetrics.syncDailyCounts(
                    today,
                    dailyViews,
                    dailyUnique,
                    dailyBotViews
            );
            visitorMetrics.syncCumulativeCounts(
                    counts.views(),
                    counts.uniqueVisitors(),
                    counts.botViews()
            );
        }
    }

    private CumulativeCounts loadCumulativeCounts() {
        CumulativeCounts counts = jdbcTemplate.queryForObject(
                "SELECT COALESCE(SUM(views), 0), "
                        + "COALESCE(SUM(unique_visitors), 0), "
                        + "COALESCE(SUM(bot_views), 0) "
                        + "FROM visitor_daily_summary",
                (rs, rowNum) -> new CumulativeCounts(
                        rs.getLong(1),
                        rs.getLong(2),
                        rs.getLong(3)
                )
        );
        return counts == null ? new CumulativeCounts(0L, 0L, 0L) : counts;
    }

    private LocalDate currentDate() {
        return LocalDate.now(clock.withZone(zoneId));
    }

    private static String generateRandomSalt() {
        byte[] bytes = new byte[RANDOM_SALT_BYTES];
        new SecureRandom().nextBytes(bytes);
        return HexFormat.of().formatHex(bytes);
    }

    private static String normalizePath(String rawPath) {
        if (rawPath == null) {
            return "/";
        }
        String trimmed = rawPath.trim();
        if (trimmed.isEmpty()) {
            return "/";
        }
        String path = trimmed.startsWith("/") ? trimmed : "/" + trimmed;
        return truncate(path, MAX_PATH_LENGTH);
    }

    private static String normalizeText(String rawValue) {
        if (rawValue == null) {
            return null;
        }
        String trimmed = rawValue.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        return truncate(trimmed, MAX_TEXT_LENGTH);
    }

    private static String normalizeIp(String rawIp) {
        if (rawIp == null) {
            return "unknown";
        }
        String trimmed = rawIp.trim();
        return trimmed.isEmpty() ? "unknown" : trimmed;
    }

    private static Classification classify(String userAgent) {
        if (userAgent == null) {
            return new Classification(DeviceType.UNKNOWN, false);
        }
        String lower = userAgent.toLowerCase(Locale.ROOT);
        for (String keyword : BOT_KEYWORDS) {
            if (lower.contains(keyword)) {
                return new Classification(DeviceType.BOT, true);
            }
        }
        for (String keyword : MOBILE_KEYWORDS) {
            if (lower.contains(keyword)) {
                return new Classification(DeviceType.MOBILE, false);
            }
        }
        return new Classification(DeviceType.DESKTOP, false);
    }

    private static String hashVisitor(
            String salt,
            LocalDate visitDate,
            String normalizedIp
    ) {
        String source = salt + ":" + visitDate + ":" + normalizedIp;
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(source.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }

    private static String truncate(String value, int maxLength) {
        return value.length() <= maxLength
                ? value
                : value.substring(0, maxLength);
    }

    private record Classification(DeviceType deviceType, boolean bot) {
    }

    private record CumulativeCounts(long views, long uniqueVisitors, long botViews) {
    }
}
