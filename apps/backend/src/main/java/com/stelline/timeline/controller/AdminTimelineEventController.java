package com.stelline.timeline.controller;

import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.stelline.timeline.domain.TimelineEventStatus;
import com.stelline.timeline.dto.AdminTimelineEventPageResponse;
import com.stelline.timeline.dto.PublishTimelineEventRequest;
import com.stelline.timeline.dto.RejectTimelineEventRequest;
import com.stelline.timeline.dto.TimelineEventResponse;
import com.stelline.timeline.service.TimelineEventService;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

@Validated
@RestController
@RequestMapping("/api/v1/admin/timeline-events")
public class AdminTimelineEventController {

    private final TimelineEventService timelineEventService;

    public AdminTimelineEventController(TimelineEventService timelineEventService) {
        this.timelineEventService = timelineEventService;
    }

    @GetMapping
    public AdminTimelineEventPageResponse list(
            @RequestParam(defaultValue = "DRAFT") TimelineEventStatus status,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "10") @Min(1) @Max(100) int size
    ) {
        return timelineEventService.findPageForAdmin(status, page, size);
    }

    @org.springframework.web.bind.annotation.PutMapping("/{eventId}")
    public TimelineEventResponse update(
            @PathVariable long eventId,
            @Valid @RequestBody PublishTimelineEventRequest request
    ) {
        return timelineEventService.update(eventId, request);
    }

    @PostMapping("/{eventId}/publish")
    public TimelineEventResponse publish(
            @PathVariable long eventId,
            @Valid @RequestBody PublishTimelineEventRequest request
    ) {
        return timelineEventService.publish(eventId, request);
    }

    @PostMapping("/{eventId}/reject")
    public TimelineEventResponse reject(
            @PathVariable long eventId,
            @Valid @RequestBody RejectTimelineEventRequest request
    ) {
        return timelineEventService.reject(eventId, request);
    }
}
