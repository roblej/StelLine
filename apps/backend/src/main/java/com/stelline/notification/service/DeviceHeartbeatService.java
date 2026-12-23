package com.stelline.notification.service;

import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Types;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import com.stelline.monitoring.StelLinePipelineMetrics;
import com.stelline.notification.dto.DeviceHeartbeatRequest;
import com.stelline.notification.dto.DeviceHeartbeatResponse;

@Service
public class DeviceHeartbeatService {

    private static final Logger log =
            LoggerFactory.getLogger(DeviceHeartbeatService.class);

    private final JdbcTemplate jdbc;
    private final StelLinePipelineMetrics metrics;

    public DeviceHeartbeatService(
            JdbcTemplate jdbc,
            StelLinePipelineMetrics metrics
    ) {
        this.jdbc = jdbc;
        this.metrics = metrics;
    }

    public DeviceHeartbeatResponse record(DeviceHeartbeatRequest request) {
        Instant now = Instant.now();
        boolean listenerConnected = request.listenerConnected() == null
                || request.listenerConnected();
        OffsetDateTime heartbeatAt = toOffsetDateTime(now);
        OffsetDateTime lastReceivedAt =
                toOffsetDateTime(request.lastReceivedAtEpochMillis());
        OffsetDateTime lastSentAt =
                toOffsetDateTime(request.lastSentAtEpochMillis());

        try {
            jdbc.update("""
                    INSERT INTO collector_device_heartbeat
                        (device_id, app_version, listener_connected, received_count,
                         sent_success_count, sent_failed_count, pending_retry_count,
                         last_received_at, last_sent_at, last_heartbeat_at, updated_at)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """, ps -> {
                ps.setString(1, request.deviceId());
                ps.setString(2, request.appVersion());
                ps.setBoolean(3, listenerConnected);
                ps.setLong(4, request.receivedCount());
                ps.setLong(5, request.sentSuccessCount());
                ps.setLong(6, request.sentFailedCount());
                ps.setInt(7, request.pendingRetryCount());
                setOffsetDateTime(ps, 8, lastReceivedAt);
                setOffsetDateTime(ps, 9, lastSentAt);
                setOffsetDateTime(ps, 10, heartbeatAt);
                setOffsetDateTime(ps, 11, heartbeatAt);
            });
        } catch (DataIntegrityViolationException duplicateKey) {
            int updated = jdbc.update("""
                    UPDATE collector_device_heartbeat
                    SET app_version = ?,
                        listener_connected = ?,
                        received_count = ?,
                        sent_success_count = ?,
                        sent_failed_count = ?,
                        pending_retry_count = ?,
                        last_received_at = COALESCE(?, last_received_at),
                        last_sent_at = COALESCE(?, last_sent_at),
                        last_heartbeat_at = ?,
                        updated_at = ?
                    WHERE device_id = ?
                    """, ps -> {
                ps.setString(1, request.appVersion());
                ps.setBoolean(2, listenerConnected);
                ps.setLong(3, request.receivedCount());
                ps.setLong(4, request.sentSuccessCount());
                ps.setLong(5, request.sentFailedCount());
                ps.setInt(6, request.pendingRetryCount());
                setOffsetDateTime(ps, 7, lastReceivedAt);
                setOffsetDateTime(ps, 8, lastSentAt);
                setOffsetDateTime(ps, 9, heartbeatAt);
                setOffsetDateTime(ps, 10, heartbeatAt);
                ps.setString(11, request.deviceId());
            });
            if (updated == 0) {
                throw duplicateKey;
            }
        }

        metrics.recordHeartbeat(
                request.deviceId(),
                now,
                listenerConnected,
                request.receivedCount(),
                request.sentSuccessCount(),
                request.sentFailedCount(),
                request.pendingRetryCount()
        );
        return new DeviceHeartbeatResponse(request.deviceId(), now);
    }

    @EventListener(ApplicationReadyEvent.class)
    public void loadLatestHeartbeat() {
        try {
            jdbc.query("""
                    SELECT device_id, listener_connected, received_count,
                           sent_success_count, sent_failed_count, pending_retry_count,
                           last_heartbeat_at
                    FROM collector_device_heartbeat
                    ORDER BY last_heartbeat_at DESC
                    LIMIT 1
                    """, (rs, rowNum) -> {
                metrics.recordHeartbeat(
                        rs.getString("device_id"),
                        rs.getObject("last_heartbeat_at", OffsetDateTime.class)
                                .toInstant(),
                        rs.getBoolean("listener_connected"),
                        rs.getLong("received_count"),
                        rs.getLong("sent_success_count"),
                        rs.getLong("sent_failed_count"),
                        rs.getInt("pending_retry_count")
                );
                return null;
            });
        } catch (RuntimeException exception) {
            log.warn("Skipped loading latest collector heartbeat: {}",
                    exception.getClass().getSimpleName());
        }
    }

    private static OffsetDateTime toOffsetDateTime(Long epochMillis) {
        if (epochMillis == null || epochMillis <= 0L) {
            return null;
        }
        return OffsetDateTime.ofInstant(
                Instant.ofEpochMilli(epochMillis),
                ZoneOffset.UTC
        );
    }

    private static OffsetDateTime toOffsetDateTime(Instant instant) {
        return OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
    }

    private static void setOffsetDateTime(
            PreparedStatement ps,
            int index,
            OffsetDateTime value
    ) throws SQLException {
        if (value == null) {
            ps.setNull(index, Types.TIMESTAMP_WITH_TIMEZONE);
        } else {
            ps.setObject(index, value);
        }
    }
}
