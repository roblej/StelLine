package com.stelline.timeline.service;

import java.time.Clock;
import java.time.Instant;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import com.stelline.notice.repository.NoticeRepository;
import com.stelline.timeline.domain.TimelineEvent;
import com.stelline.timeline.domain.TimelineEventStatus;
import com.stelline.timeline.dto.AdminTimelineEventCounts;
import com.stelline.timeline.dto.AdminTimelineEventPageResponse;
import com.stelline.timeline.dto.PublicTimelineEventResponse;
import com.stelline.timeline.dto.PublishTimelineEventRequest;
import com.stelline.timeline.dto.RejectTimelineEventRequest;
import com.stelline.timeline.dto.TimelineEventResponse;
import com.stelline.timeline.exception.InvalidTimelineEventPeriodException;
import com.stelline.timeline.exception.TimelineEventNotFoundException;
import com.stelline.timeline.exception.TimelineEventStateConflictException;
import com.stelline.timeline.repository.TimelineEventRepository;

@Service
public class TimelineEventService {

    private final TimelineEventRepository timelineEventRepository;
    private final NoticeRepository noticeRepository;
    private final Clock clock;

    @Autowired
    public TimelineEventService(
            TimelineEventRepository timelineEventRepository,
            NoticeRepository noticeRepository
    ) {
        this(timelineEventRepository, noticeRepository, Clock.systemUTC());
    }

    TimelineEventService(
            TimelineEventRepository timelineEventRepository,
            NoticeRepository noticeRepository,
            Clock clock
    ) {
        this.timelineEventRepository = timelineEventRepository;
        this.noticeRepository = noticeRepository;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<TimelineEventResponse> findDrafts() {
        return timelineEventRepository
                .findAllByStatusOrderByCreatedAtAsc(TimelineEventStatus.DRAFT)
                .stream()
                .map(TimelineEventResponse::from)
                .toList();
    }

    @Transactional(readOnly = true)
    public AdminTimelineEventPageResponse findPageForAdmin(
            TimelineEventStatus status,
            int page,
            int size
    ) {
        Page<TimelineEvent> pageResult = timelineEventRepository
                .findPageForAdminByStatus(status, PageRequest.of(page, size));
        if (page > 0
                && pageResult.getContent().isEmpty()
                && pageResult.getTotalPages() > 0) {
            int lastPage = pageResult.getTotalPages() - 1;
            pageResult = timelineEventRepository.findPageForAdminByStatus(
                    status,
                    PageRequest.of(lastPage, size)
            );
        }
        return new AdminTimelineEventPageResponse(
                pageResult.getContent().stream()
                        .map(TimelineEventResponse::from)
                        .toList(),
                pageResult.getNumber(),
                pageResult.getSize(),
                pageResult.getTotalElements(),
                pageResult.getTotalPages(),
                countAll()
        );
    }

    private AdminTimelineEventCounts countAll() {
        Map<TimelineEventStatus, Long> counts = new EnumMap<>(TimelineEventStatus.class);
        long total = 0L;
        for (var projection : timelineEventRepository.countAllGroupedByStatus()) {
            counts.put(projection.getStatus(), projection.getCount());
            total += projection.getCount();
        }
        long draft = counts.getOrDefault(TimelineEventStatus.DRAFT, 0L);
        long published = counts.getOrDefault(TimelineEventStatus.PUBLISHED, 0L);
        long rejected = counts.getOrDefault(TimelineEventStatus.REJECTED, 0L);
        return new AdminTimelineEventCounts(
                total,
                draft,
                published,
                rejected
        );
    }

    @Transactional
    public TimelineEventResponse update(long eventId, PublishTimelineEventRequest request) {
        TimelineEvent event = findEvent(eventId);
        validateVersionAndPeriod(event, request);
        recordReview(event);
        event.updateDetails(
                request.displayTitle().strip(),
                trimToNull(request.description()),
                request.category(),
                request.startsAt(),
                request.endsAt(),
                request.allDay(),
                trimToNull(request.location()),
                trimToNull(request.salesChannel())
        );
        return TimelineEventResponse.from(timelineEventRepository.saveAndFlush(event));
    }

    @Transactional
    public TimelineEventResponse publish(
            long eventId,
            PublishTimelineEventRequest request
    ) {
        TimelineEvent event = findEvent(eventId);

        if (event.getNotice().isTestSource()) {
            throw new TimelineEventStateConflictException("테스트 카페 일정은 게시할 수 없습니다.");
        }
        if (event.getStatus() != TimelineEventStatus.DRAFT
                && event.getStatus() != TimelineEventStatus.REJECTED) {
            throw new TimelineEventStateConflictException(
                    "초안 또는 반려 상태의 일정만 승인할 수 있습니다."
            );
        }
        validateVersionAndPeriod(event, request);

        recordReview(event);
        event.publish(
                request.displayTitle().strip(),
                trimToNull(request.description()),
                request.category(),
                request.startsAt(),
                request.endsAt(),
                request.allDay(),
                trimToNull(request.location()),
                trimToNull(request.salesChannel()),
                Instant.now(clock)
        );
        TimelineEvent saved = timelineEventRepository.saveAndFlush(event);
        return TimelineEventResponse.from(saved);
    }

    @Transactional
    public TimelineEventResponse reject(
            long eventId,
            RejectTimelineEventRequest request
    ) {
        TimelineEvent event = findEvent(eventId);
        if (event.getStatus() != TimelineEventStatus.DRAFT && event.getStatus() != TimelineEventStatus.PUBLISHED) {
            throw new TimelineEventStateConflictException(
                    "초안 또는 게시된 일정만 반려할 수 있습니다."
            );
        }
        if (event.getVersion() != request.version()) {
            throw new TimelineEventStateConflictException(
                    "다른 변경이 먼저 저장되었습니다. 다시 조회해 주세요."
            );
        }
        recordReview(event);
        event.reject();
        return TimelineEventResponse.from(timelineEventRepository.saveAndFlush(event));
    }

    private void recordReview(TimelineEvent event) {
        // Serialize manual review with analysis that may finish for the same source notice.
        noticeRepository.findLockedById(event.getNotice().getId())
                .orElseThrow()
                .markTimelineReviewed(Instant.now(clock));
    }

    private TimelineEvent findEvent(long eventId) {
        return timelineEventRepository.findById(eventId)
                .orElseThrow(() -> new TimelineEventNotFoundException(eventId));
    }

    private void validateVersionAndPeriod(
            TimelineEvent event,
            PublishTimelineEventRequest request
    ) {
        if (event.getVersion() != request.version()) {
            throw new TimelineEventStateConflictException(
                    "다른 변경이 먼저 저장되었습니다. 다시 조회해 주세요."
            );
        }
        if (request.endsAt() != null
                && request.endsAt().isBefore(request.startsAt())) {
            throw new InvalidTimelineEventPeriodException();
        }
    }

    @Transactional(readOnly = true)
    public List<PublicTimelineEventResponse> findPublished(
            @Nullable Instant from,
            @Nullable Instant to
    ) {
        if (from != null && to != null && to.isBefore(from)) {
            throw new InvalidTimelineEventPeriodException();
        }
        List<TimelineEvent> events;
        if (from == null && to == null) {
            events = timelineEventRepository.findPublicEvents(
                    TimelineEventStatus.PUBLISHED
            );
        } else if (to == null) {
            events = timelineEventRepository.findPublicEventsFrom(
                    TimelineEventStatus.PUBLISHED,
                    from
            );
        } else if (from == null) {
            events = timelineEventRepository.findPublicEventsTo(
                    TimelineEventStatus.PUBLISHED,
                    to
            );
        } else {
            events = timelineEventRepository.findPublicEventsBetween(
                    TimelineEventStatus.PUBLISHED,
                    from,
                    to
            );
        }
        return events.stream()
                .map(PublicTimelineEventResponse::from)
                .toList();
    }

    private String trimToNull(String value) {
        return StringUtils.hasText(value) ? value.strip() : null;
    }
}
