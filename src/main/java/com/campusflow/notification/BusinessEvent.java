package com.campusflow.notification;

import java.time.Clock;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/** Minimal, typed event data; no project description, file contents or private feedback. */
public record BusinessEvent(
    UUID id,
    String eventKey,
    String eventType,
    long objectId,
    Long projectId,
    Instant occurredAt,
    Payload payload
) {
    public record Payload(long actorId, Long subjectUserId, String detailCode) {
        public Payload {
            if (actorId <= 0) throw new IllegalArgumentException("actorId must be positive");
        }
    }

    public BusinessEvent {
        Objects.requireNonNull(id);
        Objects.requireNonNull(occurredAt);
        Objects.requireNonNull(payload);
        if (eventKey == null || eventKey.isBlank() || eventKey.length() > 255) throw new IllegalArgumentException("invalid eventKey");
        if (eventType == null || eventType.isBlank() || eventType.length() > 100) throw new IllegalArgumentException("invalid eventType");
        if (objectId <= 0 || (projectId != null && projectId <= 0)) throw new IllegalArgumentException("invalid event object");
    }

    public static BusinessEvent create(String eventKey, String eventType, long objectId, Long projectId, Payload payload, Clock clock) {
        return new BusinessEvent(UUID.randomUUID(), eventKey, eventType, objectId, projectId, Instant.now(clock), payload);
    }
}
