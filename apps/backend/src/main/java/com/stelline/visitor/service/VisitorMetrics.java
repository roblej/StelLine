package com.stelline.visitor.service;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import com.stelline.visitor.config.VisitorLogProperties;
import com.stelline.visitor.domain.DeviceType;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;

@Component
public class VisitorMetrics {

    private final MeterRegistry registry;
    private final ZoneId zoneId;
    private final Clock clock;

    private final AtomicReference<LocalDate> trackedDate = new AtomicReference<>();
    private final AtomicLong dailyViews = new AtomicLong(0L);
    private final AtomicLong dailyUnique = new AtomicLong(0L);
    private final AtomicLong dailyBotViews = new AtomicLong(0L);
    private final AtomicLong cumulativeViews = new AtomicLong(0L);
    private final AtomicLong cumulativeUnique = new AtomicLong(0L);
    private final AtomicLong cumulativeBotViews = new AtomicLong(0L);

    @Autowired
    public VisitorMetrics(MeterRegistry registry, VisitorLogProperties properties) {
        this(registry, properties, Clock.systemUTC());
    }

    public VisitorMetrics(
            MeterRegistry registry,
            VisitorLogProperties properties,
            Clock clock
    ) {
        this.registry = registry;
        this.zoneId = ZoneId.of(properties.timezone());
        this.clock = clock;

        registerCounter("stelline.visitor.views", "false", "desktop");
        registerCounter("stelline.visitor.views", "false", "mobile");
        registerCounter("stelline.visitor.views", "false", "unknown");
        registerCounter("stelline.visitor.views", "true", "bot");

        registry.counter("stelline.visitor.unique", "bot", "false");
        registry.counter("stelline.visitor.unique", "bot", "true");

        Gauge.builder("stelline.visitor.daily.views", this, VisitorMetrics::dailyViewsForToday)
                .description("Non-bot page views today")
                .register(registry);
        Gauge.builder("stelline.visitor.daily.unique", this, VisitorMetrics::dailyUniqueForToday)
                .description("Non-bot unique visitors today")
                .register(registry);
        Gauge.builder("stelline.visitor.daily.bot.views", this, VisitorMetrics::dailyBotViewsForToday)
                .description("Bot page views today")
                .register(registry);
        Gauge.builder("stelline.visitor.cumulative.views", cumulativeViews, AtomicLong::get)
                .description("Non-bot cumulative page views")
                .register(registry);
        Gauge.builder("stelline.visitor.cumulative.unique", cumulativeUnique, AtomicLong::get)
                .description("Non-bot cumulative unique visitors (sum of daily unique visitors)")
                .register(registry);
        Gauge.builder("stelline.visitor.cumulative.bot.views", cumulativeBotViews, AtomicLong::get)
                .description("Bot cumulative page views")
                .register(registry);
    }

    private void registerCounter(String name, String botTag, String deviceTag) {
        registry.counter(
                name,
                "bot", botTag,
                "device", deviceTag
        );
    }

    public synchronized void syncDailyCounts(
            LocalDate today,
            long dailyViews,
            long dailyUnique,
            long dailyBotViews
    ) {
        this.trackedDate.set(today);
        this.dailyViews.set(dailyViews);
        this.dailyUnique.set(dailyUnique);
        this.dailyBotViews.set(dailyBotViews);
    }

    public synchronized void syncCumulativeCounts(
            long cumulativeViews,
            long cumulativeUnique,
            long cumulativeBotViews
    ) {
        this.cumulativeViews.set(cumulativeViews);
        this.cumulativeUnique.set(cumulativeUnique);
        this.cumulativeBotViews.set(cumulativeBotViews);
    }

    public synchronized void recordVisit(
            LocalDate visitDate,
            DeviceType deviceType,
            boolean bot,
            boolean firstVisitToday
    ) {
        DeviceType effectiveDevice = deviceType == null ? DeviceType.UNKNOWN : deviceType;
        String botTag = Boolean.toString(bot);
        String deviceTag = effectiveDevice.name().toLowerCase(Locale.ROOT);

        registry.counter("stelline.visitor.views", "bot", botTag, "device", deviceTag)
                .increment();
        if (firstVisitToday) {
            registry.counter("stelline.visitor.unique", "bot", botTag).increment();
        }

        LocalDate previous = trackedDate.get();
        if (previous != null && !previous.equals(visitDate)) {
            dailyViews.set(0L);
            dailyUnique.set(0L);
            dailyBotViews.set(0L);
        }
        trackedDate.set(visitDate);

        if (bot) {
            dailyBotViews.incrementAndGet();
            cumulativeBotViews.incrementAndGet();
        } else {
            dailyViews.incrementAndGet();
            cumulativeViews.incrementAndGet();
            if (firstVisitToday) {
                dailyUnique.incrementAndGet();
                cumulativeUnique.incrementAndGet();
            }
        }
    }

    public double dailyViewsForToday() {
        return currentGaugeValue(trackedDate, dailyViews);
    }

    public double dailyUniqueForToday() {
        return currentGaugeValue(trackedDate, dailyUnique);
    }

    public double dailyBotViewsForToday() {
        return currentGaugeValue(trackedDate, dailyBotViews);
    }

    private double currentGaugeValue(
            AtomicReference<LocalDate> dateRef,
            AtomicLong value
    ) {
        LocalDate today = LocalDate.now(clock.withZone(zoneId));
        if (!today.equals(dateRef.get())) {
            return 0.0;
        }
        return value.get();
    }
}
