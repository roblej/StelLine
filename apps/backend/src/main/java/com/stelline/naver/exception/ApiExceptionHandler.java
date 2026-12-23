package com.stelline.naver.exception;

import java.net.URI;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import com.stelline.notification.exception.NotificationTitleExtractionException;
import com.stelline.notice.exception.InvalidCafeArticleLinkException;
import com.stelline.timeline.exception.InvalidTimelineEventPeriodException;
import com.stelline.timeline.exception.TimelineEventNotFoundException;
import com.stelline.timeline.exception.TimelineEventStateConflictException;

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

    @ExceptionHandler(NaverSessionExpiredException.class)
    ProblemDetail handleNaverSessionExpired(NaverSessionExpiredException exception) {
        return problem(
                HttpStatus.SERVICE_UNAVAILABLE,
                "Naver login session expired",
                exception.getMessage(),
                "naver-session-expired"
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

    @ExceptionHandler(InvalidCafeArticleLinkException.class)
    ProblemDetail handleInvalidCafeArticleLink(
            InvalidCafeArticleLinkException exception
    ) {
        return problem(
                HttpStatus.UNPROCESSABLE_ENTITY,
                "Cafe article ID extraction failed",
                exception.getMessage(),
                "cafe-article-id-extraction-failed"
        );
    }

    @ExceptionHandler(TimelineEventNotFoundException.class)
    ProblemDetail handleTimelineEventNotFound(
            TimelineEventNotFoundException exception
    ) {
        return problem(
                HttpStatus.NOT_FOUND,
                "Timeline event not found",
                exception.getMessage(),
                "timeline-event-not-found"
        );
    }

    @ExceptionHandler(TimelineEventStateConflictException.class)
    ProblemDetail handleTimelineEventStateConflict(
            TimelineEventStateConflictException exception
    ) {
        return problem(
                HttpStatus.CONFLICT,
                "Timeline event state conflict",
                exception.getMessage(),
                "timeline-event-state-conflict"
        );
    }

    @ExceptionHandler(InvalidTimelineEventPeriodException.class)
    ProblemDetail handleInvalidTimelineEventPeriod(
            InvalidTimelineEventPeriodException exception
    ) {
        return problem(
                HttpStatus.BAD_REQUEST,
                "Invalid timeline event period",
                exception.getMessage(),
                "invalid-timeline-event-period"
        );
    }
    @ExceptionHandler(BadCredentialsException.class)
    ProblemDetail handleBadCredentials(BadCredentialsException exception) {
            return problem(
                    HttpStatus.UNAUTHORIZED,
                    "Admin authentication failed",
                    exception.getMessage(),
                    "admin-authentication-failed"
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
