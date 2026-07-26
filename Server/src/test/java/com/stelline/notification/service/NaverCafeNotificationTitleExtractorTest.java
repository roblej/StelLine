package com.stelline.notification.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.stelline.notification.dto.NaverCafeNotificationRequest;
import com.stelline.notification.exception.NotificationTitleExtractionException;

class NaverCafeNotificationTitleExtractorTest {

    private final NaverCafeNotificationTitleExtractor extractor =
            new NaverCafeNotificationTitleExtractor();

    @Test
    void extractsArticleTitleFromRealNotificationTextFormat() {
        var notification = notification(
                "테스트 카페",
                "테스트작성자님의 새글: 테스트 게시글",
                "테스트작성자님의 새글: 테스트 게시글",
                List.of()
        );

        assertThat(extractor.extract(notification)).isEqualTo("테스트 게시글");
    }

    @Test
    void usesTextLineWhenExpandedTextIsMissing() {
        var notification = notification(
                "테스트 카페",
                "",
                "",
                List.of("테스트작성자님의 새글: 콜라보 카페 안내: 예약 방법")
        );

        assertThat(extractor.extract(notification))
                .isEqualTo("콜라보 카페 안내: 예약 방법");
    }

    @Test
    void rejectsUnrecognizedNotificationFormat() {
        var notification = notification(
                "테스트 카페",
                "새 댓글이 등록되었습니다.",
                "",
                List.of()
        );

        assertThatThrownBy(() -> extractor.extract(notification))
                .isInstanceOf(NotificationTitleExtractionException.class);
    }

    private NaverCafeNotificationRequest notification(
            String title,
            String text,
            String bigText,
            List<String> textLines
    ) {
        return new NaverCafeNotificationRequest(
                1,
                "com.nhn.android.navercafe",
                title,
                text,
                bigText,
                textLines,
                "0d927e841890f7c9bcf7ec10330195a8"
                        + "5e219d73cd1ffa58000f4066cd403aa9",
                1785050275615L,
                1785050275863L
        );
    }
}
