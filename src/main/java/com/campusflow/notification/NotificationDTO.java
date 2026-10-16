package com.campusflow.notification;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;

public record NotificationDTO(
    long id,
    NotificationType type,
    String title,
    String body,
    String targetType,
    long targetId,
    Instant createdAt,
    @JsonInclude(JsonInclude.Include.NON_NULL) Instant readAt,
    long version
) {}
