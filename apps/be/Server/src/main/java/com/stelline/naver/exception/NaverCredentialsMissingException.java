package com.stelline.naver.exception;

public class NaverCredentialsMissingException extends RuntimeException {

    public NaverCredentialsMissingException() {
        super("NAVER_CLIENT_ID와 NAVER_CLIENT_SECRET을 설정해야 합니다.");
    }
}
