package com.stelline.timeline.dto;

public record AdminTimelineEventCounts(
        long total,
        long draft,
        long published,
        long rejected
) {
}
