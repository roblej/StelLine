package com.stelline.visitor.domain;

import java.time.Instant;
import java.time.LocalDate;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;

@Entity
@Table(name = "visitor_log")
public class VisitorLog {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "visit_date", nullable = false)
    private LocalDate visitDate;

    @Column(name = "visitor_hash", nullable = false, length = 64)
    private String visitorHash;

    @Column(nullable = false, length = 255)
    private String path;

    @Column(length = 512)
    private String referrer;

    @Column(name = "user_agent", length = 512)
    private String userAgent;

    @Enumerated(EnumType.STRING)
    @Column(name = "device_type", nullable = false, length = 16)
    private DeviceType deviceType;

    @Column(nullable = false)
    private boolean bot;

    @Column(name = "visited_at", nullable = false)
    private Instant visitedAt;

    protected VisitorLog() {
    }

    private VisitorLog(
            LocalDate visitDate,
            String visitorHash,
            String path,
            String referrer,
            String userAgent,
            DeviceType deviceType,
            boolean bot,
            Instant visitedAt
    ) {
        this.visitDate = visitDate;
        this.visitorHash = visitorHash;
        this.path = path;
        this.referrer = referrer;
        this.userAgent = userAgent;
        this.deviceType = deviceType;
        this.bot = bot;
        this.visitedAt = visitedAt;
    }

    public static VisitorLog record(
            LocalDate visitDate,
            String visitorHash,
            String path,
            String referrer,
            String userAgent,
            DeviceType deviceType,
            boolean bot,
            Instant visitedAt
    ) {
        return new VisitorLog(
                visitDate,
                visitorHash,
                path,
                referrer,
                userAgent,
                deviceType,
                bot,
                visitedAt
        );
    }

    @PrePersist
    void onCreate() {
        if (visitedAt == null) {
            visitedAt = Instant.now();
        }
    }

    public Long getId() {
        return id;
    }

    public LocalDate getVisitDate() {
        return visitDate;
    }

    public String getVisitorHash() {
        return visitorHash;
    }

    public String getPath() {
        return path;
    }

    public String getReferrer() {
        return referrer;
    }

    public String getUserAgent() {
        return userAgent;
    }

    public DeviceType getDeviceType() {
        return deviceType;
    }

    public boolean isBot() {
        return bot;
    }

    public Instant getVisitedAt() {
        return visitedAt;
    }
}
