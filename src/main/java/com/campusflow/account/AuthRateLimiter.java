package com.campusflow.account;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Map;

/** Bounded per-process sliding windows; no live client's attempts are evicted. */
final class AuthRateLimiter {

    private static final Duration LOGIN_WINDOW = Duration.ofMinutes(10);
    private static final Duration REGISTER_WINDOW = Duration.ofHours(1);
    private final Clock clock;
    private final int loginLimit;
    private final int registrationLimit;
    private final int capacity;
    private final Map<Key, ArrayDeque<Instant>> attempts = new HashMap<>();
    private Instant nextCapacitySweep = Instant.MIN;

    AuthRateLimiter(Clock clock, int loginLimit, int registrationLimit, int capacity) {
        if (loginLimit < 1 || registrationLimit < 1 || capacity < 1) throw new IllegalArgumentException("Limits must be positive");
        this.clock = clock;
        this.loginLimit = loginLimit;
        this.registrationLimit = registrationLimit;
        this.capacity = capacity;
    }

    synchronized Decision allow(String address, boolean registration) {
        Instant now = clock.instant();
        Key key = new Key(address, registration);
        ArrayDeque<Instant> entries = attempts.get(key);
        if (entries == null) {
            if (attempts.size() >= capacity) {
                if (!now.isBefore(nextCapacitySweep)) {
                    attempts.entrySet().removeIf(entry -> {
                        prune(entry.getValue(), now, window(entry.getKey().registration()));
                        return entry.getValue().isEmpty();
                    });
                    nextCapacitySweep = now.plusSeconds(1);
                }
                if (attempts.size() >= capacity) return new Decision(false, 60);
            }
            entries = new ArrayDeque<>();
            attempts.put(key, entries);
        }
        Duration window = window(registration);
        prune(entries, now, window);
        int limit = registration ? registrationLimit : loginLimit;
        if (entries.size() >= limit) {
            long milliseconds = Duration.between(now, entries.getFirst().plus(window)).toMillis();
            return new Decision(false, Math.max(1, (milliseconds + 999) / 1000));
        }
        entries.addLast(now);
        return new Decision(true, 0);
    }

    private static Duration window(boolean registration) {
        return registration ? REGISTER_WINDOW : LOGIN_WINDOW;
    }

    private static void prune(ArrayDeque<Instant> entries, Instant now, Duration window) {
        Instant cutoff = now.minus(window);
        while (!entries.isEmpty() && !entries.getFirst().isAfter(cutoff)) entries.removeFirst();
    }

    private record Key(String address, boolean registration) {}

    record Decision(boolean allowed, long retryAfterSeconds) {}
}
