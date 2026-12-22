package com.stelline.naver.exception;

public class NaverSearchException extends RuntimeException {

    public NaverSearchException(Throwable cause) {
        super("네이버 카페 검색 API 호출에 실패했습니다.", cause);
    }
}
