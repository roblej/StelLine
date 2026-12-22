package com.stelline.notice.service;

import java.time.Instant;
import java.util.Optional;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.stelline.naver.config.NaverCafeBoardProperties;
import com.stelline.naver.dto.CafeArticleCandidate;
import com.stelline.notice.domain.Notice;
import com.stelline.notice.domain.SourceCompleteness;
import com.stelline.notice.dto.StoredCafeArticle;
import com.stelline.notice.repository.NoticeRepository;
import com.stelline.timeline.domain.TimelineEvent;
import com.stelline.timeline.repository.TimelineEventRepository;

@Service
class CafeArticleDraftPersistence {

    private final NoticeRepository noticeRepository;
    private final long cafeId;
    private final TimelineEventRepository timelineEventRepository;

    CafeArticleDraftPersistence(
            NoticeRepository noticeRepository,
            TimelineEventRepository timelineEventRepository,
            NaverCafeBoardProperties board
    ) {
        this.noticeRepository = noticeRepository;
        this.cafeId = board.cafeId();
        this.timelineEventRepository = timelineEventRepository;
    }

    @Transactional
    public StoredCafeArticle createOrFind(
            long articleId,
            CafeArticleCandidate candidate,
            Instant discoveredAt
    ) {
        var existingEvent = timelineEventRepository
                .findFirstByNoticeSourceCafeIdAndNoticeSourceArticleIdOrderById(cafeId, articleId);
        if (existingEvent.isPresent()) {
            return stored(existingEvent.get(), false);
        }

        Notice notice = noticeRepository.findBySourceCafeIdAndSourceArticleId(cafeId, articleId)
                .orElseGet(() -> noticeRepository.saveAndFlush(new Notice(
                        cafeId, articleId, false,
                        candidate.link(),
                        candidate.title(),
                        candidate.description(),
                        SourceCompleteness.PARTIAL,
                        null,
                        null,
                        discoveredAt
                )));

        TimelineEvent draft = timelineEventRepository.saveAndFlush(
                TimelineEvent.draft(notice, candidate.title())
        );
        return stored(draft, true);
    }

    @Transactional(readOnly = true)
    public Optional<StoredCafeArticle> findStored(long articleId) {
        return timelineEventRepository
                .findFirstByNoticeSourceCafeIdAndNoticeSourceArticleIdOrderById(cafeId, articleId)
                .map(event -> stored(event, false));
    }

    @Transactional
    public StoredCafeArticle createOrEnrichBackfill(
            long articleId,
            String sourceUrl,
            String sourceTitle,
            String sourceDescription,
            Instant sourcePublishedAt,
            String authorName,
            Instant discoveredAt
    ) {
        Notice notice = noticeRepository.findBySourceCafeIdAndSourceArticleId(cafeId, articleId).orElse(null);
        boolean noticeCreated = notice == null;
        if (noticeCreated) {
            notice = noticeRepository.save(new Notice(
                    cafeId, articleId, false,
                    sourceUrl,
                    sourceTitle,
                    sourceDescription,
                    SourceCompleteness.PARTIAL,
                    sourcePublishedAt,
                    authorName,
                    discoveredAt
            ));
        } else {
            notice.enrichSourceMetadata(
                    sourceUrl,
                    sourceTitle,
                    sourceDescription,
                    sourcePublishedAt,
                    authorName
            );
        }

        var existingEvent = timelineEventRepository
                .findFirstByNoticeSourceCafeIdAndNoticeSourceArticleIdOrderById(cafeId, articleId);
        if (existingEvent.isPresent()) {
            return stored(existingEvent.get(), false);
        }

        TimelineEvent draft = timelineEventRepository.save(
                TimelineEvent.draft(notice, sourceTitle)
        );
        return stored(draft, noticeCreated);
    }

    private StoredCafeArticle stored(TimelineEvent event, boolean newlyCreated) {
        return new StoredCafeArticle(
                event.getNotice().getSourceArticleId(),
                event.getId(),
                event.getStatus(),
                newlyCreated
        );
    }
}
