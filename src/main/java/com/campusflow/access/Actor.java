package com.campusflow.access;

import com.campusflow.domain.enumeration.GlobalRole;
import java.util.Objects;
import java.util.UUID;

public record Actor(long userId, GlobalRole role, UUID sessionId) {
    public Actor {
        if (userId <= 0) throw new IllegalArgumentException("userId must be positive");
        Objects.requireNonNull(role);
        Objects.requireNonNull(sessionId);
    }
}
