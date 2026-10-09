package com.campusflow.notification;

public interface DomainEvents {
    /** Save the event in the caller's transaction; delivery is a separate committed-work step. */
    void record(BusinessEvent event);
}
