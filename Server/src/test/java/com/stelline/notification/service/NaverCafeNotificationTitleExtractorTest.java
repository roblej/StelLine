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
    void extractsArticleTitleFromAuthorNewPostFormat() {
        var notification = notification(
                "테스트 카페",
                "테스트작성자님의 새글: 테스트 게시글",
                "테스트작성자님의 새글: 테스트 게시글",
                List.of()
        );

        assertThat(extractor.extract(notification)).isEqualTo("테스트 게시글");
    }

    @Test
    void extractsArticleTitleFromAuthorNewPostFormatWithShortTitle() {
        var notification = notification(
                "테스트 카페",
                "테인님의 새글: 테스트",
                "",
                List.of()
        );

        assertThat(extractor.extract(notification)).isEqualTo("테스트");
    }

    @Test
    void extractsSingleCharacterTitleFromAuthorFormat() {
        var notification = notification(
                "테스트 카페",
                "테인님의 새글: 아",
                "",
                List.of()
        );

        assertThat(extractor.extract(notification)).isEqualTo("아");
    }

    @Test
    void extractsArticleTitleFromBoardNewPostFormat() {
        var notification = notification(
                "appdevtest",
                "[자유게시판] 게시판 새글: 아",
                "[자유게시판] 게시판 새글: 아",
                List.of()
        );

        assertThat(extractor.extract(notification)).isEqualTo("아");
    }

    @Test
    void extractsSingleCharacterTitleFromBoardFormat() {
        var notification = notification(
                "테스트 카페",
                "[자유게시판] 게시판 새글: 아",
                "",
                List.of()
        );

        assertThat(extractor.extract(notification)).isEqualTo("아");
    }

    @Test
    void usesTextCandidateWhenBigTextIsEmpty() {
        var notification = notification(
                "테스트 카페",
                "[자유게시판] 게시판 새글: 공지",
                "",
                List.of()
        );

        assertThat(extractor.extract(notification)).isEqualTo("공지");
    }

    @Test
    void prefersBigTextCandidateOverText() {
        var notification = notification(
                "테스트 카페",
                "[자유게시판] 게시판 새글: 텍스트후보제목",
                "작성자님의 새글: bigText후보제목",
                List.of()
        );

        assertThat(extractor.extract(notification)).isEqualTo("bigText후보제목");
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
    void usesBoardTextLineWhenExpandedTextIsMissing() {
        var notification = notification(
                "테스트 카페",
                "",
                "",
                List.of("[자유게시판] 게시판 새글: 예약 방법")
        );

        assertThat(extractor.extract(notification)).isEqualTo("예약 방법");
    }

    @Test
    void stripsSurroundingWhitespaceFromBoardTitle() {
        var notification = notification(
                "테스트 카페",
                "  [자유게시판] 게시판 새글:   아  ",
                "",
                List.of()
        );

        assertThat(extractor.extract(notification)).isEqualTo("아");
    }

    @Test
    void stripsSurroundingWhitespaceFromAuthorTitle() {
        var notification = notification(
                "테스트 카페",
                "  테인님의 새글:   테스트  ",
                "",
                List.of()
        );

        assertThat(extractor.extract(notification)).isEqualTo("테스트");
    }

    @Test
    void preservesInternalWhitespaceInTitle() {
        var notification = notification(
                "테스트 카페",
                "[자유게시판] 게시판 새글: 공지   안내",
                "",
                List.of()
        );

        assertThat(extractor.extract(notification)).isEqualTo("공지   안내");
    }

    @Test
    void preservesColonInBoardTitle() {
        var notification = notification(
                "테스트 카페",
                "[자유게시판] 게시판 새글: 공지: 예약 방법",
                "",
                List.of()
        );

        assertThat(extractor.extract(notification)).isEqualTo("공지: 예약 방법");
    }

    @Test
    void preservesBracketInBoardTitle() {
        var notification = notification(
                "테스트 카페",
                "[자유게시판] 게시판 새글: [공지] 일정 안내",
                "",
                List.of()
        );

        assertThat(extractor.extract(notification)).isEqualTo("[공지] 일정 안내");
    }

    @Test
    void preservesNewPostWordInBoardTitle() {
        var notification = notification(
                "테스트 카페",
                "[자유게시판] 게시판 새글: 새글 정리",
                "",
                List.of()
        );

        assertThat(extractor.extract(notification)).isEqualTo("새글 정리");
    }

    @Test
    void preservesColonAndNewPostWordInBoardTitle() {
        var notification = notification(
                "테스트 카페",
                "[자유게시판] 게시판 새글: 새글: 테스트",
                "",
                List.of()
        );

        assertThat(extractor.extract(notification)).isEqualTo("새글: 테스트");
    }

    @Test
    void rejectsEmptyBoardTitle() {
        var notification = notification(
                "테스트 카페",
                "[자유게시판] 게시판 새글:",
                "",
                List.of()
        );

        assertThatThrownBy(() -> extractor.extract(notification))
                .isInstanceOf(NotificationTitleExtractionException.class);
    }

    @Test
    void rejectsWhitespaceOnlyBoardTitle() {
        var notification = notification(
                "테스트 카페",
                "[자유게시판] 게시판 새글:   ",
                "",
                List.of()
        );

        assertThatThrownBy(() -> extractor.extract(notification))
                .isInstanceOf(NotificationTitleExtractionException.class);
    }

    @Test
    void rejectsEmptyAuthorTitle() {
        var notification = notification(
                "테스트 카페",
                "테인님의 새글:",
                "",
                List.of()
        );

        assertThatThrownBy(() -> extractor.extract(notification))
                .isInstanceOf(NotificationTitleExtractionException.class);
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

    @Test
    void rejectsBoardTextWithoutNewPostMarker() {
        var notification = notification(
                "테스트 카페",
                "[자유게시판] 공지사항 안내",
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