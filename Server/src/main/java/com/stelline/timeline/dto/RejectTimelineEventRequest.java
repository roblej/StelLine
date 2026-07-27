package com.stelline.timeline.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;

public record RejectTimelineEventRequest(
        @NotNull
        @PositiveOrZero
        Long version
) {
}
