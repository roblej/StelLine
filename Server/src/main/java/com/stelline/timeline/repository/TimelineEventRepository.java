package com.stelline.timeline.repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.stelline.timeline.domain.TimelineEvent;
import com.stelline.timeline.domain.TimelineEventStatus;

public interface TimelineEventRepository extends JpaRepository<TimelineEvent, Long> {

    Optional<TimelineEvent> findFirstByNoticeSourceArticleIdOrderById(
            long sourceArticleId
    );

    List<TimelineEvent> findAllByStatusOrderByCreatedAtAsc(
            TimelineEventStatus status
    );

    @Query("""
            SELECT event
            FROM TimelineEvent event
            JOIN FETCH event.notice
            ORDER BY event.startsAt ASC NULLS LAST, event.id ASC
            """)
    List<TimelineEvent> findAllForAdmin();

    @Query("""
            SELECT event
            FROM TimelineEvent event
            JOIN FETCH event.notice
            WHERE event.status = :status
            ORDER BY event.startsAt ASC, event.id ASC
            """)
    List<TimelineEvent> findPublicEvents(
            @Param("status") TimelineEventStatus status
    );

    @Query("""
            SELECT event
            FROM TimelineEvent event
            JOIN FETCH event.notice
            WHERE event.status = :status
              AND (event.endsAt IS NULL OR event.endsAt >= :from)
            ORDER BY event.startsAt ASC, event.id ASC
            """)
    List<TimelineEvent> findPublicEventsFrom(
            @Param("status") TimelineEventStatus status,
            @Param("from") Instant from
    );

    @Query("""
            SELECT event
            FROM TimelineEvent event
            JOIN FETCH event.notice
            WHERE event.status = :status
              AND event.startsAt <= :to
            ORDER BY event.startsAt ASC, event.id ASC
            """)
    List<TimelineEvent> findPublicEventsTo(
            @Param("status") TimelineEventStatus status,
            @Param("to") Instant to
    );

    @Query("""
            SELECT event
            FROM TimelineEvent event
            JOIN FETCH event.notice
            WHERE event.status = :status
              AND (event.endsAt IS NULL OR event.endsAt >= :from)
              AND event.startsAt <= :to
            ORDER BY event.startsAt ASC, event.id ASC
            """)
    List<TimelineEvent> findPublicEventsBetween(
            @Param("status") TimelineEventStatus status,
            @Param("from") Instant from,
            @Param("to") Instant to
    );
}
