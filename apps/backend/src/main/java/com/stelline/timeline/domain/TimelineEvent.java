package com.stelline.timeline.domain;

import java.time.Instant;

import com.stelline.notice.domain.Notice;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

@Entity
@Table(name = "timeline_event")
public class TimelineEvent {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "notice_id", nullable = false)
    private Notice notice;

    @Column(name = "display_title", nullable = false, length = 200)
    private String displayTitle;

    @Column(columnDefinition = "TEXT")
    private String description;

    @Enumerated(EnumType.STRING)
    @Column(length = 40)
    private TimelineCategory category;

    @Column(name = "starts_at")
    private Instant startsAt;

    @Column(name = "ends_at")
    private Instant endsAt;

    @Column(name = "all_day", nullable = false)
    private boolean allDay;

    @Column(length = 200)
    private String location;

    @Column(name = "sales_channel", length = 200)
    private String salesChannel;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private TimelineEventStatus status;

    @Column(name = "published_at")
    private Instant publishedAt;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Version
    @Column(nullable = false)
    private long version;

    protected TimelineEvent() {
    }

    private TimelineEvent(Notice notice, String displayTitle) {
        this.notice = notice;
        this.displayTitle = displayTitle;
        this.status = TimelineEventStatus.DRAFT;
    }

    public static TimelineEvent draft(Notice notice, String displayTitle) {
        return new TimelineEvent(notice, displayTitle);
    }

    public void publish(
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
        updateDetails(
                displayTitle,
                description,
                category,
                startsAt,
                endsAt,
                allDay,
                location,
                salesChannel
        );
        this.status = TimelineEventStatus.PUBLISHED;
        this.publishedAt = publishedAt;
    }

    public void updateDetails(
            String displayTitle,
            String description,
            TimelineCategory category,
            Instant startsAt,
            Instant endsAt,
            boolean allDay,
            String location,
            String salesChannel
    ) {
        this.displayTitle = displayTitle;
        this.description = description;
        this.category = category;
        this.startsAt = startsAt;
        this.endsAt = endsAt;
        this.allDay = allDay;
        this.location = location;
        this.salesChannel = salesChannel;
    }

    public void reject() {
        this.status = TimelineEventStatus.REJECTED;
    }

    @PrePersist
    void onCreate() {
        Instant now = Instant.now();
        createdAt = now;
        updatedAt = now;
    }

    @PreUpdate
    void onUpdate() {
        updatedAt = Instant.now();
    }

    public Long getId() {
        return id;
    }

    public Notice getNotice() {
        return notice;
    }

    public String getDisplayTitle() {
        return displayTitle;
    }

    public String getDescription() {
        return description;
    }

    public TimelineCategory getCategory() {
        return category;
    }

    public Instant getStartsAt() {
        return startsAt;
    }

    public Instant getEndsAt() {
        return endsAt;
    }

    public boolean isAllDay() {
        return allDay;
    }

    public String getLocation() {
        return location;
    }

    public String getSalesChannel() {
        return salesChannel;
    }

    public TimelineEventStatus getStatus() {
        return status;
    }

    public Instant getPublishedAt() {
        return publishedAt;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public long getVersion() {
        return version;
    }
}
