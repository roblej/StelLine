package com.stelline.naver.service;

import java.util.concurrent.atomic.AtomicInteger;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Component;

@Component
public class NaverSessionMetrics {

    private final AtomicInteger expiredState = new AtomicInteger(-1);
    private final Counter expiredEvents;

    public NaverSessionMetrics(MeterRegistry registry) {
        Gauge.builder("stelline.naver.session.expired", expiredState, state -> {
                    int value = state.get();
                    return value < 0 ? Double.NaN : (double) value;
                })
                .description("Whether the Naver Cafe Chromium session is expired (NaN not yet observed, 0 healthy, 1 expired)")
                .register(registry);
        this.expiredEvents = Counter.builder("stelline.naver.session.expired.events")
                .description("Number of detected Naver Cafe session expiration events")
                .register(registry);
    }

    public void recordExpired() {
        expiredState.set(1);
        expiredEvents.increment();
    }

    public void recordHealthy() {
        expiredState.set(0);
    }

    public boolean isExpired() {
        return expiredState.get() == 1;
    }
}
