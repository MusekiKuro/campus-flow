package com.campusflow.notification;

import com.campusflow.domain.enumeration.NotificationChannel;

public interface NotificationStrategy {

    NotificationChannel channel();

    DeliveryResult deliver(DeliveryRequest request);
}
