package com.stelline.naver.exception;

public class NaverSessionExpiredException extends RuntimeException {

    private static final String DEFAULT_MESSAGE =
            "네이버 카페 로그인 세션이 만료되었습니다. Chromium 프로필 재로그인이 필요합니다.";

    public NaverSessionExpiredException() {
        super(DEFAULT_MESSAGE);
    }

    public NaverSessionExpiredException(String message) {
        super(message);
    }

    public NaverSessionExpiredException(Throwable cause) {
        super(DEFAULT_MESSAGE, cause);
    }

    public NaverSessionExpiredException(String message, Throwable cause) {
        super(message, cause);
    }
}
