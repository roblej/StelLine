package com.stelline.timeline.controller;

import java.time.Instant;
import java.util.List;

import org.jspecify.annotations.Nullable;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.stelline.timeline.dto.PublicTimelineEventResponse;
import com.stelline.timeline.service.TimelineEventService;

@RestController
@RequestMapping("/api/v1/timeline-events")
public class TimelineEventController {

    private final TimelineEventService timelineEventService;

    public TimelineEventController(TimelineEventService timelineEventService) {
        this.timelineEventService = timelineEventService;
    }

    @GetMapping
    public List<PublicTimelineEventResponse> publishedEvents(
            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
            @Nullable Instant from,

            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
            @Nullable Instant to
    ) {
        return timelineEventService.findPublished(from, to);
    }
}
