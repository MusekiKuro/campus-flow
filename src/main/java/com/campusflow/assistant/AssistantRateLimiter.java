package com.campusflow.assistant;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

final class AssistantRateLimiter {
    private static final int MAX_USERS = 1024;
    private static final int MAX_GLOBAL = 4;
    private static final int MAX_PER_USER = 6;
    private static final Duration WINDOW = Duration.ofSeconds(60);
    private final Clock clock;
    private final Map<Long, UserWindow> users = new HashMap<>();
    private int globalActive;

    AssistantRateLimiter(Clock clock) { this.clock = clock; }

    synchronized Optional<Lease> acquire(long userId) {
        Instant now = clock.instant();
        users.values().forEach(window -> prune(window, now));
        users.entrySet().removeIf(entry -> entry.getValue().active == 0 && entry.getValue().starts.isEmpty());
        UserWindow window = users.get(userId);
        if (window == null) {
            if (users.size() >= MAX_USERS) return Optional.empty();
            window = new UserWindow();
            users.put(userId, window);
        }
        prune(window, now);
        if (window.active != 0 || globalActive >= MAX_GLOBAL || window.starts.size() >= MAX_PER_USER) return Optional.empty();
        window.starts.addLast(now);
        window.active++;
        globalActive++;
        return Optional.of(new Lease(this, userId));
    }

    private static void prune(UserWindow window, Instant now) {
        while (!window.starts.isEmpty() && !window.starts.peekFirst().plus(WINDOW).isAfter(now)) window.starts.removeFirst();
    }

    private synchronized void release(long userId) {
        UserWindow window = users.get(userId);
        if (window != null && window.active > 0) window.active--;
        if (globalActive > 0) globalActive--;
    }

    private static final class UserWindow {
        private final ArrayDeque<Instant> starts = new ArrayDeque<>();
        private int active;
    }

    static final class Lease implements AutoCloseable {
        private final AssistantRateLimiter owner;
        private final long userId;
        private boolean closed;
        private Lease(AssistantRateLimiter owner, long userId) { this.owner = owner; this.userId = userId; }
        @Override public synchronized void close() {
            if (!closed) { closed = true; owner.release(userId); }
        }
    }
}
