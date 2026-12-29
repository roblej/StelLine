package com.stelline.timeline.dto;

import java.time.Instant;

import com.stelline.timeline.domain.TimelineCategory;
import com.stelline.timeline.domain.TimelineEvent;

public record PublicTimelineEventResponse(
        long id,
        String sourceUrl,
        String displayTitle,
        String description,
        TimelineCategory category,
        Instant startsAt,
        Instant endsAt,
        boolean allDay,
        String location,
        String salesChannel,
        Instant publishedAt
) {

    public static PublicTimelineEventResponse from(TimelineEvent event) {
        return new PublicTimelineEventResponse(
                event.getId(),
                event.getNotice().getSourceUrl(),
                event.getDisplayTitle(),
                event.getDescription(),
                event.getCategory(),
                event.getStartsAt(),
                event.getEndsAt(),
                event.isAllDay(),
                event.getLocation(),
                event.getSalesChannel(),
                event.getPublishedAt()
        );
    }
}
