package com.stelline.alert.notification;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public class NotificationPayloadFactoryTest {

    @Test
    public void payloadHashDiffersWhenPostedAtEpochMillisDiffers() {
        String olderHash = NotificationPayloadFactory.computePayloadHash(
                "com.nhn.android.navercafe",
                1_700_000_000_000L,
                "카페 공지",
                "긴 공지 내용이 여기서 잘립니다...",
                "긴 공지 내용이 여기서 잘립니다. 추가 내용",
                Collections.singletonList("추가 내용")
        );
        String newerHash = NotificationPayloadFactory.computePayloadHash(
                "com.nhn.android.navercafe",
                1_700_000_060_000L,
                "카페 공지",
                "긴 공지 내용이 여기서 잘립니다...",
                "긴 공지 내용이 여기서 잘립니다. 추가 내용",
                Collections.singletonList("추가 내용")
        );

        assertNotEquals(olderHash, newerHash);
    }

    @Test
    public void payloadHashDiffersForTruncatedNoticesWithSamePrefix() {
        String olderHash = NotificationPayloadFactory.computePayloadHash(
                "com.nhn.android.navercafe",
                1_700_000_000_000L,
                "카페 공지",
                "같은 prefix로 시작하는 공지...",
                "같은 prefix로 시작하는 공지입니다. 첫 번째 글",
                Arrays.asList("첫 번째 글")
        );
        String newerHash = NotificationPayloadFactory.computePayloadHash(
                "com.nhn.android.navercafe",
                1_700_000_060_000L,
                "카페 공지",
                "같은 prefix로 시작하는 공지...",
                "같은 prefix로 시작하는 공지입니다. 두 번째 글",
                Arrays.asList("두 번째 글")
        );

        assertNotEquals(olderHash, newerHash);
    }

    @Test
    public void payloadHashIsStableForRetryIdempotency() {
        List<String> textLines = Arrays.asList("첫째 줄", "둘째 줄");
        String first = NotificationPayloadFactory.computePayloadHash(
                "com.nhn.android.navercafe",
                1_700_000_000_000L,
                "카페 공지",
                "공지 본문",
                "공지 본문 전체",
                textLines
        );
        String second = NotificationPayloadFactory.computePayloadHash(
                "com.nhn.android.navercafe",
                1_700_000_000_000L,
                "카페 공지",
                "공지 본문",
                "공지 본문 전체",
                textLines
        );

        assertEquals(first, second);
    }
}
