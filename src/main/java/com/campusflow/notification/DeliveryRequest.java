package com.campusflow.notification;

public record DeliveryRequest(
    long outboxEventId,
    String eventId,
    String eventKey,
    String templateKey,
    Long projectId,
    long objectId,
    long recipientId,
    String locale
) {

    public DeliveryRequest {
        if (outboxEventId <= 0) throw new IllegalArgumentException("Outbox event id must be positive");
        if (objectId <= 0) throw new IllegalArgumentException("Notification object id must be positive");
        if (recipientId <= 0) throw new IllegalArgumentException("Notification recipient id must be positive");
        if (projectId != null && projectId <= 0) throw new IllegalArgumentException("Project id must be positive when provided");
        eventId = required(eventId, "Event id");
        eventKey = required(eventKey, "Event key");
        templateKey = required(templateKey, "Template key");
        locale = NotificationText.locale(locale);
    }

    private static String required(String value, String label) {
        if (value == null || value.isBlank()) throw new IllegalArgumentException(label + " is required");
        return value;
    }
}
