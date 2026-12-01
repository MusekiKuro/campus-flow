package com.campusflow.showcase;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Map;

/** Bounded per-process sliding window for anonymous showcase reads; live clients' entries are never evicted early. */
final class ShowcaseRateLimiter {

    private static final Duration WINDOW = Duration.ofMinutes(1);
    private final Clock clock;
    private final int limit;
    private final int capacity;
    private final Map<String, ArrayDeque<Instant>> hits = new HashMap<>();
    private Instant nextSweep = Instant.MIN;

    ShowcaseRateLimiter(Clock clock, int limit, int capacity) {
        if (limit < 1 || capacity < 1) throw new IllegalArgumentException("Limits must be positive");
        this.clock = clock;
        this.limit = limit;
        this.capacity = capacity;
    }

    synchronized Decision allow(String address) {
        Instant now = clock.instant();
        ArrayDeque<Instant> entries = hits.get(address);
        if (entries == null) {
            if (hits.size() >= capacity) {
                if (!now.isBefore(nextSweep)) {
                    hits.entrySet().removeIf(entry -> {
                        prune(entry.getValue(), now);
                        return entry.getValue().isEmpty();
                    });
                    nextSweep = now.plusSeconds(1);
                }
                if (hits.size() >= capacity) return new Decision(false, 60);
            }
            entries = new ArrayDeque<>();
            hits.put(address, entries);
        }
        prune(entries, now);
        if (entries.size() >= limit) {
            long millis = Duration.between(now, entries.getFirst().plus(WINDOW)).toMillis();
            return new Decision(false, Math.max(1, (millis + 999) / 1000));
        }
        entries.addLast(now);
        return new Decision(true, 0);
    }

    private static void prune(ArrayDeque<Instant> entries, Instant now) {
        Instant cutoff = now.minus(WINDOW);
        while (!entries.isEmpty() && !entries.getFirst().isAfter(cutoff)) entries.removeFirst();
    }

    record Decision(boolean allowed, long retryAfterSeconds) {}
}
