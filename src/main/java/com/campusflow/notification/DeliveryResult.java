package com.campusflow.notification;

import com.campusflow.domain.enumeration.DeliveryStatus;
import com.campusflow.domain.enumeration.NotificationChannel;
import java.util.Objects;

public record DeliveryResult(NotificationChannel channel, DeliveryStatus status) {

    public DeliveryResult {
        Objects.requireNonNull(channel, "Delivery channel is required");
        Objects.requireNonNull(status, "Delivery status is required");
    }
}
