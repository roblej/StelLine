package com.stelline.notification.dto;

import java.util.List;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

public record NaverCafeNotificationRequest(
        @NotNull
        @Positive
        Integer schemaVersion,

        @NotBlank
        @Size(max = 255)
        String sourcePackage,

        @NotBlank
        @Size(max = 200)
        String title,

        @Size(max = 1000)
        String text,

        @Size(max = 4000)
        String bigText,

        List<@Size(max = 1000) String> textLines,

        @NotBlank
        @Pattern(regexp = "^[0-9a-fA-F]{64}$")
        String payloadHash,

        @PositiveOrZero
        long postedAtEpochMillis,

        @PositiveOrZero
        long receivedAtEpochMillis
) {
}
