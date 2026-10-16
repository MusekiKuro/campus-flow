package com.campusflow.notification;

import com.campusflow.domain.enumeration.DeliveryStatus;
import com.campusflow.domain.enumeration.NotificationChannel;
import java.util.List;
import java.util.Map;
import tools.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** Stores an immutable, generic email envelope for delivery by the asynchronous worker. */
@Component
public class QueuedEmailNotificationStrategy implements NotificationStrategy {

    private final JdbcTemplate jdbc;
    private final NotificationEmailTemplateRenderer templates;
    private final ObjectMapper mapper;

    public QueuedEmailNotificationStrategy(JdbcTemplate jdbc, NotificationEmailTemplateRenderer templates, ObjectMapper mapper) {
        this.jdbc = jdbc;
        this.templates = templates;
        this.mapper = mapper;
    }

    @Override
    public NotificationChannel channel() {
        return NotificationChannel.EMAIL;
    }

    @Override
    public DeliveryResult deliver(DeliveryRequest request) {
        Long notificationId = jdbc.queryForObject(
            "select id from cf_notification where recipient_id=? and event_key=? and template_key=?",
            Long.class, request.recipientId(), request.eventKey(), request.templateKey());
        List<String> addresses = jdbc.query("select email from jhi_user where id=? and activated=true and deleted_at is null",
            (rs, row) -> rs.getString("email"), request.recipientId());

        String deliveryKey = request.eventId() + ":" + request.recipientId() + ":EMAIL";
        String address = addresses.isEmpty() ? null : addresses.get(0);
        if (address == null || address.isBlank()) {
            jdbc.update("insert into cf_notification_delivery(notification_id,channel,status,locale,delivery_key,attempt_count,last_error) " +
                    "values (?,'EMAIL','PERMANENT_FAILURE',?,?,0,'RECIPIENT_EMAIL_MISSING') on conflict(notification_id,channel) do nothing",
                notificationId, request.locale(), deliveryKey);
        } else {
            EmailMessage message = templates.render(address, request.locale());
            String immutableEnvelope = mapper.writeValueAsString(Map.of(
                "to", message.recipientAddress(),
                "locale", message.locale(),
                "subject", message.subject(),
                "text", message.textBody(),
                "html", message.htmlBody()
            ));
            jdbc.update("insert into cf_notification_delivery(notification_id,channel,status,locale,delivery_key,attempt_count," +
                    "next_attempt_at,email_message_json) values (?,'EMAIL','PENDING',?,?,0,now(),?::jsonb) " +
                    "on conflict(notification_id,channel) do nothing",
                notificationId, request.locale(), deliveryKey, immutableEnvelope);
        }

        String status = jdbc.queryForObject("select status from cf_notification_delivery where notification_id=? and channel='EMAIL'",
            String.class, notificationId);
        return new DeliveryResult(channel(), DeliveryStatus.valueOf(status));
    }
}
