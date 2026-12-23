package com.stelline.naver.exception;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;

class ApiExceptionHandlerTest {

    private final ApiExceptionHandler handler = new ApiExceptionHandler();

    @Test
    void mapsNaverSessionExpiredToServiceUnavailableProblemDetail() {
        ProblemDetail problem = handler.handleNaverSessionExpired(
                new NaverSessionExpiredException());

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE.value());
        assertThat(problem.getTitle()).isEqualTo("Naver login session expired");
        assertThat(problem.getDetail()).contains("Chromium 프로필 재로그인");
        assertThat(problem.getType().toString())
                .isEqualTo("https://stelline.local/problems/naver-session-expired");
    }
}
