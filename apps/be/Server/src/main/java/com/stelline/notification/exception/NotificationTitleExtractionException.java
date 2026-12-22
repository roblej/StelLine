package com.stelline.notification.exception;

public class NotificationTitleExtractionException extends RuntimeException {

    public NotificationTitleExtractionException() {
        super("알림 payload에서 게시글 제목을 추출할 수 없습니다.");
    }
}
