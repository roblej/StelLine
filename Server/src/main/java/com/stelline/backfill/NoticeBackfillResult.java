package com.stelline.backfill;

public record NoticeBackfillResult(
        int scannedCount,
        int createdCount,
        int existingCount,
        int pageCount
) {
}
