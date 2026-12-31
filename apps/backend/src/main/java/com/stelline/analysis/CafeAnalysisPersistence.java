package com.stelline.analysis;

import java.time.Instant;
import java.time.ZoneId;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.stelline.naver.dto.CafeNoticeArticle;
import com.stelline.notice.domain.Notice;
import com.stelline.notice.domain.SourceCompleteness;
import com.stelline.notice.repository.NoticeRepository;
import com.stelline.timeline.domain.TimelineEvent;
import com.stelline.timeline.domain.TimelineEventStatus;
import com.stelline.timeline.repository.TimelineEventRepository;

import tools.jackson.databind.JsonNode;

@Service
public class CafeAnalysisPersistence {

    private final NoticeRepository notices;
    private final TimelineEventRepository timeline;
    private final JdbcTemplate jdbc;

    public CafeAnalysisPersistence(NoticeRepository notices, TimelineEventRepository timeline, JdbcTemplate jdbc) {
        this.notices = notices;
        this.timeline = timeline;
        this.jdbc = jdbc;
    }

    @Transactional
    public void complete(String hash, long cafeId, boolean testSource, CafeNoticeArticle article,
                         String body, JsonNode output, String resultJson) {
        var now = Instant.now();
        var notice = lockOrCreateNotice(cafeId, testSource, article, now);
        if (!notice.isTimelineAnalyzed()) {
            notice.enrichSourceBody(body, now);
            if (!notice.isTimelineReviewed()) {
                saveCandidates(notice, output, article.title() + "\n" + body);
                ensureReviewDraft(notice);
            }
            notice.markTimelineAnalyzed(now);
        }
        jdbc.update("""
                UPDATE cafe_analysis_job
                SET result_json = ?, completed_at = CURRENT_TIMESTAMP
                WHERE payload_hash = ? AND completed_at IS NULL
                """, resultJson, hash);
    }

    @Transactional
    public void prepareReview(long cafeId, boolean testSource, CafeNoticeArticle article) {
        ensureReviewDraft(lockOrCreateNotice(cafeId, testSource, article, Instant.now()));
    }

    private Notice lockOrCreateNotice(long cafeId, boolean testSource, CafeNoticeArticle article, Instant now) {
        return notices.findLockedBySourceCafeIdAndSourceArticleId(cafeId, article.articleId())
                .orElseGet(() -> notices.saveAndFlush(new Notice(cafeId, article.articleId(), testSource,
                        article.sourceUrl(), article.title(), article.summary(), SourceCompleteness.PARTIAL,
                        article.publishedAt(), article.authorName(), now)));
    }

    private void ensureReviewDraft(Notice notice) {
        if (!notice.isTimelineReviewed() && timeline.findAllByNoticeOrderById(notice).isEmpty()) {
            timeline.save(TimelineEvent.draft(notice, notice.getSourceTitle()));
        }
    }

    @Transactional
    public int revalidate(long cafeId, long articleId, JsonNode output) {
        var notice = notices.findLockedBySourceCafeIdAndSourceArticleId(cafeId, articleId).orElseThrow();
        var body = notice.getSourceBody();
        if (notice.isTimelineReviewed() || body == null || body.isBlank()) {
            return 0;
        }
        var existing = new java.util.ArrayList<>(timeline.findAllByNoticeOrderById(notice));
        var zone = ZoneId.of("Asia/Seoul");
        int count = 0;
        var referenceTime = notice.getSourcePublishedAt() != null
                ? notice.getSourcePublishedAt() : notice.getDiscoveredAt();
        for (var candidate : TimelineExtraction.validate(output,
                notice.getSourceTitle() + "\n" + body, referenceTime)) {
            boolean represented = existing.stream().anyMatch(event -> event.getStartsAt() != null
                    && candidate.start().atZone(zone).toLocalDate()
                            .equals(event.getStartsAt().atZone(zone).toLocalDate())
                    && ((candidate.category() == event.getCategory()
                            && candidate.start().equals(event.getStartsAt())
                            && candidate.description().equals(event.getDescription()))
                        || candidate.evidence().equals(event.getDescription())
                        || (candidate.category() == event.getCategory()
                            && candidate.title().equals(event.getDisplayTitle()))));
            if (represented) {
                continue;
            }
            var event = TimelineEvent.draft(notice, candidate.title());
            event.updateDetails(candidate.title(), candidate.description(), candidate.category(),
                    candidate.start(), candidate.end(), candidate.allDay(), null, null);
            existing.add(timeline.save(event));
            count++;
        }
        return count;
    }

    private void saveCandidates(Notice notice, JsonNode output, String source) {
        var existing = new java.util.ArrayList<>(timeline.findAllByNoticeOrderById(notice));
        var referenceTime = notice.getSourcePublishedAt() != null
                ? notice.getSourcePublishedAt() : notice.getDiscoveredAt();
        for (var candidate : TimelineExtraction.validate(output, source, referenceTime)) {
            boolean duplicate = existing.stream().anyMatch(event ->
                    candidate.category() == event.getCategory()
                            && candidate.start().equals(event.getStartsAt())
                            && java.util.Objects.equals(candidate.end(), event.getEndsAt())
                            && candidate.title().equals(event.getDisplayTitle()));
            if (duplicate) {
                continue;
            }
            var event = existing.stream()
                    .filter(e -> e.getStatus() == TimelineEventStatus.DRAFT && e.getVersion() == 0
                            && e.getStartsAt() == null && e.getCategory() == null
                            && notice.getSourceTitle().equals(e.getDisplayTitle()))
                    .findFirst().orElseGet(() -> TimelineEvent.draft(notice, candidate.title()));
            event.updateDetails(candidate.title(), candidate.description(), candidate.category(),
                    candidate.start(), candidate.end(), candidate.allDay(), null, null);
            if (event.getId() == null) {
                existing.add(timeline.save(event));
            }
        }
    }
}
