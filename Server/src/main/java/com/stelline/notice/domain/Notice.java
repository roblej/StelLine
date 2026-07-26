package com.stelline.notice.domain;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;

@Entity
@Table(name = "notice")
public class Notice {

    @Id
    @Column(name = "source_article_id")
    private Long sourceArticleId;

    @Column(name = "source_url", nullable = false, unique = true, columnDefinition = "TEXT")
    private String sourceUrl;

    @Column(name = "source_title", nullable = false, length = 200)
    private String sourceTitle;

    @Column(name = "source_description", columnDefinition = "TEXT")
    private String sourceDescription;

    @Column(name = "source_body", columnDefinition = "TEXT")
    private String sourceBody;

    @Column(name = "source_body_fetched_at")
    private Instant sourceBodyFetchedAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "source_completeness", nullable = false, length = 20)
    private SourceCompleteness sourceCompleteness;

    @Column(name = "source_published_at")
    private Instant sourcePublishedAt;

    @Column(name = "author_name", length = 100)
    private String authorName;

    @Column(name = "discovered_at", nullable = false)
    private Instant discoveredAt;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected Notice() {
    }

    public Notice(
            long sourceArticleId,
            String sourceUrl,
            String sourceTitle,
            String sourceDescription,
            SourceCompleteness sourceCompleteness,
            Instant sourcePublishedAt,
            String authorName,
            Instant discoveredAt
    ) {
        this.sourceArticleId = sourceArticleId;
        this.sourceUrl = sourceUrl;
        this.sourceTitle = sourceTitle;
        this.sourceDescription = sourceDescription;
        this.sourceCompleteness = sourceCompleteness;
        this.sourcePublishedAt = sourcePublishedAt;
        this.authorName = authorName;
        this.discoveredAt = discoveredAt;
    }

    public void enrichSourceMetadata(
            String sourceUrl,
            String sourceTitle,
            String sourceDescription,
            Instant sourcePublishedAt,
            String authorName
    ) {
        this.sourceUrl = sourceUrl;
        this.sourceTitle = sourceTitle;
        this.sourceDescription = sourceDescription;
        this.sourcePublishedAt = sourcePublishedAt;
        this.authorName = authorName;
    }

    public void enrichSourceBody(String sourceBody, Instant fetchedAt) {
        this.sourceBody = sourceBody;
        this.sourceDescription = sourceBody;
        this.sourceBodyFetchedAt = fetchedAt;
        this.sourceCompleteness = SourceCompleteness.FULL;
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

    public Long getSourceArticleId() {
        return sourceArticleId;
    }

    public String getSourceUrl() {
        return sourceUrl;
    }

    public String getSourceTitle() {
        return sourceTitle;
    }

    public String getSourceDescription() {
        return sourceDescription;
    }

    public String getSourceBody() {
        return sourceBody;
    }

    public Instant getSourceBodyFetchedAt() {
        return sourceBodyFetchedAt;
    }

    /**
     * Returns the richest source text available for extraction.
     * The board-list description is a valid fallback for public summaries;
     * detailed article text wins when it was accessible.
     */
    public String sourceTextForExtraction() {
        if (sourceBody != null && !sourceBody.isBlank()) {
            return sourceBody;
        }
        return sourceDescription;
    }

    public SourceCompleteness getSourceCompleteness() {
        return sourceCompleteness;
    }

    public Instant getSourcePublishedAt() {
        return sourcePublishedAt;
    }

    public String getAuthorName() {
        return authorName;
    }

    public Instant getDiscoveredAt() {
        return discoveredAt;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
