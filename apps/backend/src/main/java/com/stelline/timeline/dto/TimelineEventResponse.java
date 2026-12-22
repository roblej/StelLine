package com.stelline.timeline.dto;

import java.time.Instant;

import com.stelline.timeline.domain.TimelineCategory;
import com.stelline.timeline.domain.TimelineEvent;
import com.stelline.timeline.domain.TimelineEventStatus;

public record TimelineEventResponse(
        long id,
        long articleId,
        String sourceUrl,
        String sourceTitle,
        String sourceDescription,
        Instant sourcePublishedAt,
        String authorName,
        String displayTitle,
        String description,
        TimelineCategory category,
        Instant startsAt,
        Instant endsAt,
        boolean allDay,
        String location,
        String salesChannel,
        TimelineEventStatus status,
        Instant publishedAt,
        Instant createdAt,
        Instant updatedAt,
        long version
) {

    public static TimelineEventResponse from(TimelineEvent event) {
        return new TimelineEventResponse(
                event.getId(),
                event.getNotice().getSourceArticleId(),
                event.getNotice().getSourceUrl(),
                event.getNotice().getSourceTitle(),
                event.getNotice().getSourceDescription(),
                event.getNotice().getSourcePublishedAt(),
                event.getNotice().getAuthorName(),
                event.getDisplayTitle(),
                event.getDescription(),
                event.getCategory(),
                event.getStartsAt(),
                event.getEndsAt(),
                event.isAllDay(),
                event.getLocation(),
                event.getSalesChannel(),
                event.getStatus(),
                event.getPublishedAt(),
                event.getCreatedAt(),
                event.getUpdatedAt(),
                event.getVersion()
        );
    }
}
