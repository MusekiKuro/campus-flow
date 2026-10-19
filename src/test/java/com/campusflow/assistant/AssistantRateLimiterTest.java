package com.campusflow.assistant;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

class AssistantRateLimiterTest {
    @Test
    void enforcesConcurrentPerUserAndSlidingWindowStarts() {
        var limiter = new AssistantRateLimiter(Clock.fixed(Instant.parse("2026-10-18T00:00:00Z"), ZoneOffset.UTC));
        var first = limiter.acquire(42L);
        assertTrue(first.isPresent());
        assertTrue(limiter.acquire(42L).isEmpty());
        first.orElseThrow().close();
        for (int i = 0; i < 5; i++) {
            var lease = limiter.acquire(42L);
            assertTrue(lease.isPresent());
            lease.orElseThrow().close();
        }
        assertFalse(limiter.acquire(42L).isPresent());
    }

    @Test
    void keepsRecentStartsWhenTheOldestWindowEntryExpires() {
        MutableClock clock = new MutableClock(Instant.parse("2026-10-18T00:00:00Z"));
        var limiter = new AssistantRateLimiter(clock);
        close(limiter.acquire(42L));
        clock.advance(Duration.ofSeconds(10));
        for (int i = 0; i < 5; i++) close(limiter.acquire(42L));
        clock.advance(Duration.ofSeconds(51));
        close(limiter.acquire(42L));
        assertTrue(limiter.acquire(42L).isEmpty());
    }

    private static void close(java.util.Optional<AssistantRateLimiter.Lease> lease) {
        assertTrue(lease.isPresent()); lease.orElseThrow().close();
    }

    private static final class MutableClock extends Clock {
        private Instant now;
        MutableClock(Instant now) { this.now = now; }
        void advance(Duration duration) { now = now.plus(duration); }
        @Override public ZoneId getZone() { return ZoneId.of("UTC"); }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
    }
}
