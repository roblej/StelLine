package com.stelline.timeline.dto;

import java.util.List;

public record AdminTimelineEventPageResponse(
        List<TimelineEventResponse> items,
        int page,
        int size,
        long totalElements,
        int totalPages,
        AdminTimelineEventCounts counts
) {
}
