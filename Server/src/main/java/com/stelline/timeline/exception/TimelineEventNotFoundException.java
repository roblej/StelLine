package com.stelline.timeline.exception;

public class TimelineEventNotFoundException extends RuntimeException {

    public TimelineEventNotFoundException(long id) {
        super("타임라인 초안을 찾을 수 없습니다. id=" + id);
    }
}
