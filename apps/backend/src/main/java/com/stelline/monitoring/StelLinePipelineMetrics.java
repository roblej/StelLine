package com.stelline.monitoring;

import java.time.Instant;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.FunctionCounter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.springframework.stereotype.Component;

@Component
public class StelLinePipelineMetrics {

    private final AtomicReference<HeartbeatSnapshot> heartbeat =
            new AtomicReference<>();
    private final AtomicLong lastNotificationReceivedEpochSeconds =
            new AtomicLong(-1L);
    private final AtomicLong pendingJobs = new AtomicLong(0L);
    private final AtomicInteger llmActiveRequests = new AtomicInteger(0);
    private final AtomicLong lastLlmSuccessEpochSeconds = new AtomicLong(-1L);

    private final Counter notificationEnqueued;
    private final Counter notificationDuplicate;
    private final Counter notificationFallbackSearch;
    private final Counter jobSuccess;
    private final Counter jobSessionExpired;
    private final Counter jobError;
    private final Counter llmSuccess;
    private final Counter llmError;
    private final Timer llmDuration;
    private final MeterRegistry registry;

    public StelLinePipelineMetrics(MeterRegistry registry) {
        this.registry = registry;

        Gauge.builder("stelline.collector.heartbeat.last.timestamp.seconds",
                        heartbeat, reference -> {
                            var snapshot = reference.get();
                            return snapshot == null
                                    ? Double.NaN
                                    : (double) snapshot.lastHeartbeatAt().getEpochSecond();
                        })
                .description("Epoch seconds of the latest AlertApp heartbeat")
                .register(registry);
        Gauge.builder("stelline.collector.heartbeat.age.seconds",
                        heartbeat, reference -> {
                            var snapshot = reference.get();
                            return snapshot == null
                                    ? Double.NaN
                                    : (double) Math.max(0L,
                                            Instant.now().getEpochSecond()
                                                    - snapshot.lastHeartbeatAt().getEpochSecond());
                        })
                .description("Seconds since the latest AlertApp heartbeat")
                .register(registry);
        Gauge.builder("stelline.collector.listener.connected",
                        heartbeat, reference -> {
                            var snapshot = reference.get();
                            return snapshot == null
                                    ? Double.NaN
                                    : (snapshot.listenerConnected() ? 1.0 : 0.0);
                        })
                .description("Whether the AlertApp notification listener is connected")
                .register(registry);
        // Prometheus strips a trailing ".total" from gauge names, so expose
        // monotonic-looking aliases under the "_total" names used by dashboards.
        FunctionCounter.builder("stelline.collector.app.received", heartbeat,
                        reference -> {
                            var snapshot = reference.get();
                            return snapshot == null
                                    ? Double.NaN
                                    : (double) snapshot.receivedCount();
                        })
                .description("Notifications received by AlertApp")
                .register(registry);
        FunctionCounter.builder("stelline.collector.app.sent.success", heartbeat,
                        reference -> {
                            var snapshot = reference.get();
                            return snapshot == null
                                    ? Double.NaN
                                    : (double) snapshot.sentSuccessCount();
                        })
                .description("Notifications successfully sent by AlertApp")
                .register(registry);
        FunctionCounter.builder("stelline.collector.app.sent.failed", heartbeat,
                        reference -> {
                            var snapshot = reference.get();
                            return snapshot == null
                                    ? Double.NaN
                                    : (double) snapshot.sentFailedCount();
                        })
                .description("Notification deliveries failed by AlertApp")
                .register(registry);

        Gauge.builder("stelline.collector.app.received.total",
                        heartbeat, reference -> {
                            var snapshot = reference.get();
                            return snapshot == null
                                    ? Double.NaN
                                    : (double) snapshot.receivedCount();
                        })
                .description("Notifications received by AlertApp")
                .register(registry);
        Gauge.builder("stelline.collector.app.sent.success.total",
                        heartbeat, reference -> {
                            var snapshot = reference.get();
                            return snapshot == null
                                    ? Double.NaN
                                    : (double) snapshot.sentSuccessCount();
                        })
                .description("Notifications successfully sent by AlertApp")
                .register(registry);
        Gauge.builder("stelline.collector.app.sent.failed.total",
                        heartbeat, reference -> {
                            var snapshot = reference.get();
                            return snapshot == null
                                    ? Double.NaN
                                    : (double) snapshot.sentFailedCount();
                        })
                .description("Notification deliveries failed by AlertApp")
                .register(registry);
        Gauge.builder("stelline.collector.app.pending.retry",
                        heartbeat, reference -> {
                            var snapshot = reference.get();
                            return snapshot == null
                                    ? Double.NaN
                                    : (double) snapshot.pendingRetryCount();
                        })
                .description("Notifications waiting for AlertApp retry")
                .register(registry);
        Gauge.builder("stelline.notification.last.received.timestamp.seconds",
                        lastNotificationReceivedEpochSeconds, value -> {
                            long epochSeconds = value.get();
                            return epochSeconds < 0L ? Double.NaN : (double) epochSeconds;
                        })
                .description("Epoch seconds of the latest notification received by the server")
                .register(registry);

        Gauge.builder("stelline.analysis.jobs.pending", pendingJobs,
                        AtomicLong::get)
                .description("Pending cafe analysis jobs")
                .register(registry);

        Gauge.builder("stelline.llm.active.requests", llmActiveRequests,
                        AtomicInteger::get)
                .description("Active Ollama requests")
                .register(registry);
        Gauge.builder("stelline.llm.last.success.timestamp.seconds",
                        lastLlmSuccessEpochSeconds, value -> {
                            long epochSeconds = value.get();
                            return epochSeconds < 0L ? Double.NaN : (double) epochSeconds;
                        })
                .description("Epoch seconds of the latest successful Ollama request")
                .register(registry);

        this.notificationEnqueued = Counter.builder("stelline.notification.received")
                .tag("outcome", "enqueued")
                .description("Notifications received by the server by outcome")
                .register(registry);
        this.notificationDuplicate = Counter.builder("stelline.notification.received")
                .tag("outcome", "duplicate")
                .description("Notifications received by the server by outcome")
                .register(registry);
        this.notificationFallbackSearch = Counter.builder("stelline.notification.received")
                .tag("outcome", "fallback_search")
                .description("Notifications received by the server by outcome")
                .register(registry);

        this.jobSuccess = Counter.builder("stelline.analysis.jobs.processed")
                .tag("outcome", "success")
                .description("Cafe analysis jobs processed by outcome")
                .register(registry);
        this.jobSessionExpired = Counter.builder("stelline.analysis.jobs.processed")
                .tag("outcome", "session_expired")
                .description("Cafe analysis jobs processed by outcome")
                .register(registry);
        this.jobError = Counter.builder("stelline.analysis.jobs.processed")
                .tag("outcome", "error")
                .description("Cafe analysis jobs processed by outcome")
                .register(registry);

        this.llmSuccess = Counter.builder("stelline.llm.requests")
                .tag("outcome", "success")
                .description("Ollama requests by outcome")
                .register(registry);
        this.llmError = Counter.builder("stelline.llm.requests")
                .tag("outcome", "error")
                .description("Ollama requests by outcome")
                .register(registry);
        this.llmDuration = Timer.builder("stelline.llm.duration")
                .description("Duration of Ollama requests")
                .register(registry);
    }

    public void recordHeartbeat(
            String deviceId,
            Instant lastHeartbeatAt,
            boolean listenerConnected,
            long receivedCount,
            long sentSuccessCount,
            long sentFailedCount,
            int pendingRetryCount
    ) {
        heartbeat.set(new HeartbeatSnapshot(
                deviceId,
                lastHeartbeatAt,
                listenerConnected,
                receivedCount,
                sentSuccessCount,
                sentFailedCount,
                pendingRetryCount
        ));
    }

    public void recordNotificationEnqueued() {
        notificationEnqueued.increment();
        markNotificationReceived();
    }

    public void recordNotificationDuplicate() {
        notificationDuplicate.increment();
        markNotificationReceived();
    }

    public void recordNotificationFallbackSearch() {
        notificationFallbackSearch.increment();
        markNotificationReceived();
    }

    private void markNotificationReceived() {
        lastNotificationReceivedEpochSeconds.set(Instant.now().getEpochSecond());
    }

    public void updatePendingJobs(long count) {
        pendingJobs.set(Math.max(0L, count));
    }

    public void recordJobSuccess() {
        jobSuccess.increment();
    }

    public void recordJobSessionExpired() {
        jobSessionExpired.increment();
    }

    public void recordJobError() {
        jobError.increment();
    }

    public Timer.Sample startLlmRequest() {
        llmActiveRequests.incrementAndGet();
        return Timer.start(registry);
    }

    public void finishLlmRequest(Timer.Sample sample, boolean success) {
        llmActiveRequests.updateAndGet(value -> Math.max(0, value - 1));
        sample.stop(llmDuration);
        if (success) {
            llmSuccess.increment();
            lastLlmSuccessEpochSeconds.set(Instant.now().getEpochSecond());
        } else {
            llmError.increment();
        }
    }

    public HeartbeatSnapshot heartbeatSnapshot() {
        return heartbeat.get();
    }

    public record HeartbeatSnapshot(
            String deviceId,
            Instant lastHeartbeatAt,
            boolean listenerConnected,
            long receivedCount,
            long sentSuccessCount,
            long sentFailedCount,
            int pendingRetryCount
    ) {
    }
}
