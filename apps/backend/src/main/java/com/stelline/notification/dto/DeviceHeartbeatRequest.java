package com.stelline.notification.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record DeviceHeartbeatRequest(
        @NotBlank @Size(max = 120) String deviceId,
        @Size(max = 40) String appVersion,
        Boolean listenerConnected,
        @Min(0) long receivedCount,
        @Min(0) long sentSuccessCount,
        @Min(0) long sentFailedCount,
        @Min(0) int pendingRetryCount,
        Long lastReceivedAtEpochMillis,
        Long lastSentAtEpochMillis
) {
}
