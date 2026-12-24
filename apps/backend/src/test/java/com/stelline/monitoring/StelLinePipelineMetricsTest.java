package com.stelline.monitoring;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;

import org.junit.jupiter.api.Test;

import io.micrometer.core.instrument.Timer;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.micrometer.prometheusmetrics.PrometheusConfig;
import io.micrometer.prometheusmetrics.PrometheusMeterRegistry;

class StelLinePipelineMetricsTest {

    @Test
    void exposesNaNHeartbeatAndNotificationGaugesBeforeAnyObservation() {
        var registry = new SimpleMeterRegistry();
        var metrics = new StelLinePipelineMetrics(registry);

        assertThat(registry.get("stelline.collector.heartbeat.last.timestamp.seconds")
                .gauge().value()).isNaN();
        assertThat(registry.get("stelline.collector.heartbeat.age.seconds")
                .gauge().value()).isNaN();
        assertThat(registry.get("stelline.collector.listener.connected")
                .gauge().value()).isNaN();
        assertThat(registry.get("stelline.collector.app.received")
                .functionCounter().count()).isNaN();
        assertThat(registry.get("stelline.collector.app.sent.success")
                .functionCounter().count()).isNaN();
        assertThat(registry.get("stelline.collector.app.sent.failed")
                .functionCounter().count()).isNaN();
        assertThat(registry.get("stelline.collector.app.pending.retry")
                .gauge().value()).isNaN();
        assertThat(registry.get("stelline.notification.last.received.timestamp.seconds")
                .gauge().value()).isNaN();
        assertThat(registry.get("stelline.llm.last.success.timestamp.seconds")
                .gauge().value()).isNaN();
        assertThat(registry.get("stelline.llm.active.requests").gauge().value())
                .isZero();
        assertThat(registry.get("stelline.analysis.jobs.pending").gauge().value())
                .isZero();
    }

    @Test
    void recordsHeartbeatSnapshot() {
        var registry = new SimpleMeterRegistry();
        var metrics = new StelLinePipelineMetrics(registry);
        Instant heartbeatAt = Instant.now().minusSeconds(10);

        metrics.recordHeartbeat("android-123", heartbeatAt, true, 12, 9, 3, 2);

        assertThat(registry.get("stelline.collector.heartbeat.last.timestamp.seconds")
                .gauge().value()).isEqualTo(heartbeatAt.getEpochSecond());
        assertThat(registry.get("stelline.collector.heartbeat.age.seconds")
                .gauge().value()).isGreaterThanOrEqualTo(10.0);
        assertThat(registry.get("stelline.collector.listener.connected")
                .gauge().value()).isEqualTo(1.0);
        assertThat(registry.get("stelline.collector.app.received")
                .functionCounter().count()).isEqualTo(12.0);
        assertThat(registry.get("stelline.collector.app.sent.success")
                .functionCounter().count()).isEqualTo(9.0);
        assertThat(registry.get("stelline.collector.app.sent.failed")
                .functionCounter().count()).isEqualTo(3.0);
        assertThat(registry.get("stelline.collector.app.pending.retry")
                .gauge().value()).isEqualTo(2.0);

        metrics.recordHeartbeat("android-123", Instant.now(), false, 12, 9, 3, 0);
        assertThat(registry.get("stelline.collector.listener.connected")
                .gauge().value()).isZero();
    }

    @Test
    void recordsNotificationReceptionOutcomes() {
        var registry = new SimpleMeterRegistry();
        var metrics = new StelLinePipelineMetrics(registry);

        metrics.recordNotificationEnqueued();
        metrics.recordNotificationEnqueued();
        metrics.recordNotificationDuplicate();
        metrics.recordNotificationFallbackSearch();

        assertThat(registry.get("stelline.notification.received")
                .tag("outcome", "enqueued").counter().count()).isEqualTo(2.0);
        assertThat(registry.get("stelline.notification.received")
                .tag("outcome", "duplicate").counter().count()).isOne();
        assertThat(registry.get("stelline.notification.received")
                .tag("outcome", "fallback_search").counter().count()).isOne();
        assertThat(registry.get("stelline.notification.last.received.timestamp.seconds")
                .gauge().value()).isGreaterThan(0.0);
    }

    @Test
    void recordsWorkerOutcomesAndPendingQueue() {
        var registry = new SimpleMeterRegistry();
        var metrics = new StelLinePipelineMetrics(registry);

        metrics.updatePendingJobs(4);
        assertThat(registry.get("stelline.analysis.jobs.pending").gauge().value())
                .isEqualTo(4.0);

        metrics.recordJobSuccess();
        metrics.recordJobSessionExpired();
        metrics.recordJobError();
        metrics.recordJobError();

        assertThat(registry.get("stelline.analysis.jobs.processed")
                .tag("outcome", "success").counter().count()).isOne();
        assertThat(registry.get("stelline.analysis.jobs.processed")
                .tag("outcome", "session_expired").counter().count()).isOne();
        assertThat(registry.get("stelline.analysis.jobs.processed")
                .tag("outcome", "error").counter().count()).isEqualTo(2.0);
    }

    @Test
    void tracksLlmActiveRequestsDurationAndOutcomes() {
        var registry = new SimpleMeterRegistry();
        var metrics = new StelLinePipelineMetrics(registry);

        Timer.Sample successSample = metrics.startLlmRequest();
        assertThat(registry.get("stelline.llm.active.requests").gauge().value())
                .isEqualTo(1.0);
        metrics.finishLlmRequest(successSample, true);

        assertThat(registry.get("stelline.llm.active.requests").gauge().value())
                .isZero();
        assertThat(registry.get("stelline.llm.requests")
                .tag("outcome", "success").counter().count()).isOne();
        assertThat(registry.get("stelline.llm.duration").timer().count()).isOne();
        assertThat(registry.get("stelline.llm.last.success.timestamp.seconds")
                .gauge().value()).isGreaterThan(0.0);

        Timer.Sample errorSample = metrics.startLlmRequest();
        metrics.finishLlmRequest(errorSample, false);
        assertThat(registry.get("stelline.llm.active.requests").gauge().value())
                .isZero();
        assertThat(registry.get("stelline.llm.requests")
                .tag("outcome", "error").counter().count()).isOne();
        assertThat(registry.get("stelline.llm.duration").timer().count()).isEqualTo(2);
    }

    @Test
    void exposesPrometheusNamesUsedByOperationsDashboard() {
        var registry = new PrometheusMeterRegistry(PrometheusConfig.DEFAULT);
        var metrics = new StelLinePipelineMetrics(registry);
        metrics.recordHeartbeat("android-1", Instant.now(), true, 1, 1, 0, 0);
        metrics.recordNotificationEnqueued();
        metrics.recordNotificationDuplicate();
        metrics.recordNotificationFallbackSearch();
        metrics.recordJobSuccess();
        metrics.recordJobSessionExpired();
        metrics.recordJobError();
        metrics.updatePendingJobs(2);
        metrics.finishLlmRequest(metrics.startLlmRequest(), true);
        metrics.finishLlmRequest(metrics.startLlmRequest(), false);

        String scrape = registry.scrape();
        assertThat(scrape).contains(
                "stelline_collector_heartbeat_last_timestamp_seconds",
                "stelline_collector_heartbeat_age_seconds",
                "stelline_collector_listener_connected",
                "stelline_collector_app_received_total",
                "stelline_collector_app_sent_success_total",
                "stelline_collector_app_sent_failed_total",
                "stelline_collector_app_pending_retry",
                "stelline_notification_received_total",
                "stelline_notification_last_received_timestamp_seconds",
                "stelline_analysis_jobs_pending",
                "stelline_analysis_jobs_processed_total",
                "stelline_llm_active_requests",
                "stelline_llm_requests_total",
                "stelline_llm_duration_seconds_sum",
                "stelline_llm_duration_seconds_count",
                "stelline_llm_last_success_timestamp_seconds"
        );
    }
}
