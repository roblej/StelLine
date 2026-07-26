package com.stelline.backfill;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(
        name = "stelline.backfill.enabled",
        havingValue = "true"
)
public class NoticeBackfillRunner implements ApplicationRunner {

    private static final Logger log =
            LoggerFactory.getLogger(NoticeBackfillRunner.class);

    private final NoticeBackfillService backfillService;

    public NoticeBackfillRunner(NoticeBackfillService backfillService) {
        this.backfillService = backfillService;
    }

    @Override
    public void run(ApplicationArguments args) {
        NoticeBackfillResult result = backfillService.backfillAll();
        log.info(
                "Notice backfill completed: scanned={}, created={}, existing={}, pages={}",
                result.scannedCount(),
                result.createdCount(),
                result.existingCount(),
                result.pageCount()
        );
    }
}
