package com.stelline.notification.dto;

import java.time.Instant;

public record DeviceHeartbeatResponse(String deviceId, Instant recordedAt) {
}
