package com.stelline.timeline.exception;

public class InvalidTimelineEventPeriodException extends RuntimeException {

    public InvalidTimelineEventPeriodException() {
        super("종료 시각은 시작 시각보다 빠를 수 없습니다.");
    }
}
