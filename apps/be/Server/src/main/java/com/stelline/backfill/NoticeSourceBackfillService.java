package com.stelline.backfill;

import java.time.Clock;
import java.time.Instant;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.stelline.naver.config.NaverCafeBoardProperties;
import com.stelline.naver.service.NaverCafeArticleDetailService;
import com.stelline.notice.domain.Notice;
import com.stelline.notice.repository.NoticeRepository;

@Service
public class NoticeSourceBackfillService {

    private static final Logger log =
            LoggerFactory.getLogger(NoticeSourceBackfillService.class);

    private final NoticeRepository noticeRepository;
    private final NaverCafeArticleDetailService detailService;
    private final NaverCafeBoardProperties properties;
    private final Clock clock;

    @Autowired
    public NoticeSourceBackfillService(
            NoticeRepository noticeRepository,
            NaverCafeArticleDetailService detailService,
            NaverCafeBoardProperties properties
    ) {
        this(noticeRepository, detailService, properties, Clock.systemUTC());
    }

    NoticeSourceBackfillService(
            NoticeRepository noticeRepository,
            NaverCafeArticleDetailService detailService,
            NaverCafeBoardProperties properties,
            Clock clock
    ) {
        this.noticeRepository = noticeRepository;
        this.detailService = detailService;
        this.properties = properties;
        this.clock = clock;
    }

    public NoticeSourceBackfillResult backfillAll() {
        int scanned = 0;
        int fetched = 0;
        int skipped = 0;
        int missing = 0;
        int failed = 0;

        for (Notice notice : noticeRepository.findAllBySourceCafeId(properties.cafeId())) {
            scanned++;
            if (notice.getSourceBody() != null && !notice.getSourceBody().isBlank()) {
                skipped++;
                continue;
            }
            try {
                var detail = detailService.fetch(
                        properties.cafeId(),
                        notice.getSourceArticleId()
                );
                if (detail.isEmpty()) {
                    missing++;
                    continue;
                }
                saveBody(notice.getSourceArticleId(), detail.get().body());
                fetched++;
            } catch (RuntimeException exception) {
                failed++;
                log.warn("Failed to fetch notice body: articleId={}",
                        notice.getSourceArticleId(), exception);
            }
        }
        return new NoticeSourceBackfillResult(scanned, fetched, skipped, missing, failed);
    }

    @Transactional
    void saveBody(long articleId, String body) {
        noticeRepository.findBySourceCafeIdAndSourceArticleId(properties.cafeId(), articleId).ifPresent(notice -> {
            notice.enrichSourceBody(body, Instant.now(clock));
            noticeRepository.save(notice);
        });
    }
}
