package com.stelline.notification.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import com.stelline.monitoring.StelLinePipelineMetrics;
import com.stelline.notification.dto.DeviceHeartbeatRequest;

@SpringBootTest
@Transactional
class DeviceHeartbeatServiceTest {

    private static final String DEVICE_ID = "android-heartbeat-test";

    @Autowired
    private DeviceHeartbeatService service;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private StelLinePipelineMetrics metrics;

    @Test
    void insertsThenUpdatesHeartbeatRowAndUpdatesMetrics() {
        Instant lastReceived = Instant.parse("2026-07-26T08:00:00Z");
        Instant lastSent = Instant.parse("2026-07-26T08:00:05Z");

        var firstResponse = service.record(new DeviceHeartbeatRequest(
                DEVICE_ID,
                "0.1.0",
                true,
                10L,
                8L,
                2L,
                1,
                lastReceived.toEpochMilli(),
                lastSent.toEpochMilli()
        ));

        assertThat(firstResponse.deviceId()).isEqualTo(DEVICE_ID);
        assertThat(firstResponse.recordedAt()).isNotNull();
        assertThat(jdbc.queryForObject(
                "SELECT received_count FROM collector_device_heartbeat WHERE device_id = ?",
                Long.class, DEVICE_ID)).isEqualTo(10L);
        assertThat(metrics.heartbeatSnapshot().receivedCount()).isEqualTo(10L);
        assertThat(metrics.heartbeatSnapshot().sentSuccessCount()).isEqualTo(8L);
        assertThat(metrics.heartbeatSnapshot().sentFailedCount()).isEqualTo(2L);
        assertThat(metrics.heartbeatSnapshot().pendingRetryCount()).isEqualTo(1);
        assertThat(metrics.heartbeatSnapshot().listenerConnected()).isTrue();

        service.record(new DeviceHeartbeatRequest(
                DEVICE_ID,
                "0.1.1",
                false,
                15L,
                12L,
                3L,
                0,
                null,
                null
        ));

        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM collector_device_heartbeat WHERE device_id = ?",
                Long.class, DEVICE_ID)).isOne();
        assertThat(jdbc.queryForObject(
                "SELECT listener_connected FROM collector_device_heartbeat WHERE device_id = ?",
                Boolean.class, DEVICE_ID)).isFalse();
        assertThat(jdbc.queryForObject(
                "SELECT received_count FROM collector_device_heartbeat WHERE device_id = ?",
                Long.class, DEVICE_ID)).isEqualTo(15L);
        assertThat(jdbc.queryForObject(
                "SELECT app_version FROM collector_device_heartbeat WHERE device_id = ?",
                String.class, DEVICE_ID)).isEqualTo("0.1.1");
        assertThat(jdbc.queryForObject("""
                SELECT last_received_at IS NOT NULL FROM collector_device_heartbeat
                WHERE device_id = ?
                """, Boolean.class, DEVICE_ID)).isTrue();
        assertThat(metrics.heartbeatSnapshot().listenerConnected()).isFalse();
        assertThat(metrics.heartbeatSnapshot().receivedCount()).isEqualTo(15L);
    }

    @Test
    void loadLatestHeartbeatSeedsMetricsFromMostRecentRow() {
        service.record(new DeviceHeartbeatRequest(
                DEVICE_ID + "-old",
                "0.1.0",
                true,
                1L,
                1L,
                0L,
                0,
                null,
                null
        ));
        jdbc.update("""
                UPDATE collector_device_heartbeat
                SET last_heartbeat_at = TIMESTAMP WITH TIME ZONE '2020-01-01 00:00:00+00'
                WHERE device_id = ?
                """, DEVICE_ID + "-old");
        service.record(new DeviceHeartbeatRequest(
                DEVICE_ID + "-latest",
                "0.2.0",
                true,
                42L,
                40L,
                2L,
                3,
                null,
                null
        ));

        service.loadLatestHeartbeat();

        var snapshot = metrics.heartbeatSnapshot();
        assertThat(snapshot.deviceId()).isEqualTo(DEVICE_ID + "-latest");
        assertThat(snapshot.receivedCount()).isEqualTo(42L);
        assertThat(snapshot.sentSuccessCount()).isEqualTo(40L);
        assertThat(snapshot.sentFailedCount()).isEqualTo(2L);
        assertThat(snapshot.pendingRetryCount()).isEqualTo(3);
    }

    @Test
    void loadLatestHeartbeatRestoresFreshMetricsRegistryGauges() {
        service.record(new DeviceHeartbeatRequest(
                DEVICE_ID + "-fresh",
                "0.3.0",
                true,
                77L,
                70L,
                7L,
                4,
                null,
                null
        ));

        SimpleMeterRegistry freshRegistry = new SimpleMeterRegistry();
        StelLinePipelineMetrics freshMetrics =
                new StelLinePipelineMetrics(freshRegistry);
        DeviceHeartbeatService freshService =
                new DeviceHeartbeatService(jdbc, freshMetrics);

        freshService.loadLatestHeartbeat();

        double lastHeartbeatSeconds = freshRegistry
                .get("stelline.collector.heartbeat.last.timestamp.seconds")
                .gauge()
                .value();
        double listenerConnected = freshRegistry
                .get("stelline.collector.listener.connected")
                .gauge()
                .value();
        double receivedTotal = freshRegistry
                .get("stelline.collector.app.received")
                .functionCounter()
                .count();

        assertThat(lastHeartbeatSeconds)
                .isNotNaN()
                .isGreaterThan(0.0);
        assertThat(listenerConnected).isEqualTo(1.0);
        assertThat(receivedTotal).isEqualTo(77.0);
    }
}
