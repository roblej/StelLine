package com.stelline.notice.dto;

import com.stelline.timeline.domain.TimelineEventStatus;

public record StoredCafeArticle(
        long articleId,
        long timelineEventId,
        TimelineEventStatus status,
        boolean newlyCreated
) {
}
