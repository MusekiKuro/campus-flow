package com.campusflow.notification;

import com.campusflow.domain.enumeration.DeliveryStatus;
import com.campusflow.domain.enumeration.NotificationChannel;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

@Component
public class InAppNotificationStrategy implements NotificationStrategy {

    private final JdbcTemplate jdbc;

    public InAppNotificationStrategy(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public NotificationChannel channel() {
        return NotificationChannel.IN_APP;
    }

    @Override
    public DeliveryResult deliver(DeliveryRequest request) {
        jdbc.update("insert into cf_notification(recipient_id,outbox_event_id,event_key,template_key,payload_json,project_id,object_id) " +
                "values (?,?,?,?, '{}'::jsonb,?,?) on conflict(recipient_id,event_key,template_key) do nothing",
            request.recipientId(), request.outboxEventId(), request.eventKey(), request.templateKey(),
            request.projectId(), request.objectId());
        Long notificationId = jdbc.queryForObject(
            "select id from cf_notification where recipient_id=? and event_key=? and template_key=?",
            Long.class, request.recipientId(), request.eventKey(), request.templateKey());
        String deliveryKey = request.eventId() + ":" + request.recipientId() + ":" + channel();
        jdbc.update("insert into cf_notification_delivery(notification_id,channel,status,locale,delivery_key,attempt_count,sent_at) " +
                "values (?,'IN_APP','CONFIRMED',?,?,1,now()) on conflict(notification_id,channel) do nothing",
            notificationId, request.locale(), deliveryKey);
        return new DeliveryResult(channel(), DeliveryStatus.CONFIRMED);
    }
}
