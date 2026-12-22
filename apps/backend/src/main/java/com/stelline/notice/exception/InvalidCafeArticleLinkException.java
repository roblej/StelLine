package com.stelline.notice.exception;

public class InvalidCafeArticleLinkException extends RuntimeException {

    public InvalidCafeArticleLinkException(String link) {
        super("네이버 카페 게시글 링크에서 게시글 번호를 찾을 수 없습니다: " + link);
    }
}
