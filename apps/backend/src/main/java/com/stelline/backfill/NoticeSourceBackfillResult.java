package com.stelline.backfill;

public record NoticeSourceBackfillResult(
        int scannedCount,
        int fetchedCount,
        int skippedCount,
        int missingCount,
        int failedCount
) {
}
