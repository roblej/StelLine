package com.stelline.naver.exception;

import java.net.URI;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import com.stelline.notification.exception.NotificationTitleExtractionException;

import jakarta.validation.ConstraintViolationException;

@RestControllerAdvice
public class ApiExceptionHandler {

    @ExceptionHandler(ConstraintViolationException.class)
    ProblemDetail handleConstraintViolation(ConstraintViolationException exception) {
        return problem(
                HttpStatus.BAD_REQUEST,
                "Invalid request",
                "요청 파라미터를 확인해 주세요.",
                "invalid-request"
        );
    }

    @ExceptionHandler(NaverCredentialsMissingException.class)
    ProblemDetail handleCredentialsMissing(NaverCredentialsMissingException exception) {
        return problem(
                HttpStatus.SERVICE_UNAVAILABLE,
                "Naver API credentials are missing",
                exception.getMessage(),
                "naver-credentials-missing"
        );
    }

    @ExceptionHandler(NaverSearchException.class)
    ProblemDetail handleNaverSearch(NaverSearchException exception) {
        return problem(
                HttpStatus.BAD_GATEWAY,
                "Naver API request failed",
                exception.getMessage(),
                "naver-search-failed"
        );
    }

    @ExceptionHandler(NotificationTitleExtractionException.class)
    ProblemDetail handleNotificationTitleExtraction(
            NotificationTitleExtractionException exception
    ) {
        return problem(
                HttpStatus.BAD_REQUEST,
                "Notification title extraction failed",
                exception.getMessage(),
                "notification-title-extraction-failed"
        );
    }

    private ProblemDetail problem(
            HttpStatus status,
            String title,
            String detail,
            String type
    ) {
        var problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setTitle(title);
        problem.setType(URI.create("https://stelline.local/problems/" + type));
        return problem;
    }
}
