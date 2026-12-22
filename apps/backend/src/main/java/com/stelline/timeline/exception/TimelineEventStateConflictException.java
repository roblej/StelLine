package com.stelline.timeline.exception;

public class TimelineEventStateConflictException extends RuntimeException {

    public TimelineEventStateConflictException(String message) {
        super(message);
    }
}
