package com.campusflow.account;

import static org.junit.jupiter.api.Assertions.*;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.concurrent.Executors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

class AuthRateLimiterTest {

    @Test
    void separatesAddressesAndRoutesAndExpiresOldAttempts() {
        var clock = new MutableClock();
        var limiter = new AuthRateLimiter(clock, 2, 1, 10);
        assertTrue(limiter.allow("192.0.2.1", false).allowed());
        assertTrue(limiter.allow("192.0.2.1", false).allowed());
        assertFalse(limiter.allow("192.0.2.1", false).allowed());
        assertTrue(limiter.allow("192.0.2.2", false).allowed());
        assertTrue(limiter.allow("192.0.2.1", true).allowed());
        assertFalse(limiter.allow("192.0.2.1", true).allowed());
        clock.now = clock.now.plus(Duration.ofMinutes(10));
        assertTrue(limiter.allow("192.0.2.1", false).allowed());
        assertFalse(limiter.allow("192.0.2.1", true).allowed());
        clock.now = clock.now.plus(Duration.ofMinutes(50));
        assertTrue(limiter.allow("192.0.2.1", true).allowed());
    }

    @Test
    void holdsLiveEntriesWhenCapacityIsReached() {
        var clock = new MutableClock();
        var limiter = new AuthRateLimiter(clock, 1, 1, 2);
        assertTrue(limiter.allow("192.0.2.1", false).allowed());
        assertTrue(limiter.allow("192.0.2.2", false).allowed());
        assertFalse(limiter.allow("192.0.2.3", false).allowed());
        assertFalse(limiter.allow("192.0.2.1", false).allowed());
        clock.now = clock.now.plus(Duration.ofMinutes(10));
        assertTrue(limiter.allow("192.0.2.3", false).allowed());
    }

    @Test
    void concurrentAttemptsCannotExceedTheLimit() throws Exception {
        var limiter = new AuthRateLimiter(new MutableClock(), 10, 5, 100);
        try (var pool = Executors.newFixedThreadPool(12)) {
            var futures = IntStream.range(0, 40)
                .mapToObj(i -> pool.submit(() -> limiter.allow("192.0.2.1", false).allowed()))
                .toList();
            int allowed = 0;
            for (var future : futures) if (future.get()) allowed++;
            assertEquals(10, allowed);
        }
    }

    private static final class MutableClock extends Clock {

        private Instant now = Instant.parse("2026-10-28T00:00:00Z");

        @Override
        public java.time.ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(java.time.ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }
}
