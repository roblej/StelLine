package com.stelline.timeline.dto;

import java.time.Instant;

import com.stelline.timeline.domain.TimelineCategory;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

public record PublishTimelineEventRequest(
        @NotBlank
        @Size(max = 200)
        String displayTitle,

        @Size(max = 4000)
        String description,

        @NotNull
        TimelineCategory category,

        @NotNull
        Instant startsAt,

        Instant endsAt,

        boolean allDay,

        @Size(max = 200)
        String location,

        @Size(max = 200)
        String salesChannel,

        @NotNull
        @PositiveOrZero
        Long version
) {
}
