package com.stelline.backfill;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(
        name = "stelline.backfill.source-body-enabled",
        havingValue = "true"
)
public class NoticeSourceBackfillRunner implements ApplicationRunner {

    private static final Logger log =
            LoggerFactory.getLogger(NoticeSourceBackfillRunner.class);

    private final NoticeSourceBackfillService service;

    public NoticeSourceBackfillRunner(NoticeSourceBackfillService service) {
        this.service = service;
    }

    @Override
    public void run(ApplicationArguments args) {
        NoticeSourceBackfillResult result = service.backfillAll();
        log.info(
                "Notice source body backfill completed: scanned={}, fetched={}, "
                        + "skipped={}, missing={}, failed={}",
                result.scannedCount(),
                result.fetchedCount(),
                result.skippedCount(),
                result.missingCount(),
                result.failedCount()
        );
    }
}
