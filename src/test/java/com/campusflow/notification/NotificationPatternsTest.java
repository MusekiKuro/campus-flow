package com.campusflow.notification;

import static org.assertj.core.api.Assertions.assertThat;

import com.campusflow.domain.enumeration.DeliveryStatus;
import com.campusflow.domain.enumeration.NotificationChannel;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;

@Import(NotificationPatternsTest.GatewayTestConfiguration.class)
class NotificationPatternsTest extends NotificationTestSupport {

    @Autowired NotificationFactory notificationFactory;
    @Autowired InAppNotificationStrategy inAppStrategy;
    @Autowired CountingEmailGateway emailGateway;

    @Test
    void factorySelectsRealChannelBehavior() throws Exception {
        Fixture fixture = fixture("IN_PROGRESS");
        feedback(fixture, "Factory delivery fixture");

        Map<String, Object> event = jdbc.queryForMap(
            "select id,event_id::text,event_key,object_id from cf_outbox_event " +
                "where event_type='NEW_FEEDBACK' and project_id=? order by id desc limit 1",
            fixture.projectId());
        long outboxEventId = ((Number) event.get("id")).longValue();
        long feedbackId = ((Number) event.get("object_id")).longValue();
        var request = new DeliveryRequest(
            outboxEventId,
            (String) event.get("event_id"),
            (String) event.get("event_key"),
            "NEW_FEEDBACK",
            fixture.projectId(),
            feedbackId,
            fixture.member().id(),
            "ru"
        );

        NotificationStrategy selected = notificationFactory.forChannel(NotificationChannel.IN_APP);
        assertThat(selected).isSameAs(inAppStrategy);
        assertThat(selected).isInstanceOf(InAppNotificationStrategy.class);
        NotificationStrategy emailSelected = notificationFactory.forChannel(NotificationChannel.EMAIL);
        assertThat(emailSelected).isInstanceOf(QueuedEmailNotificationStrategy.class);

        DeliveryResult first = tx.execute(status -> selected.deliver(request));
        assertThat(first.channel()).isEqualTo(NotificationChannel.IN_APP);
        assertThat(first.status()).isEqualTo(DeliveryStatus.CONFIRMED);

        Long notificationId = jdbc.queryForObject(
            "select id from cf_notification where outbox_event_id=? and recipient_id=? and template_key=?",
            Long.class, outboxEventId, fixture.member().id(), "NEW_FEEDBACK");
        Map<String, Object> delivery = jdbc.queryForMap(
            "select channel,status,locale,delivery_key,attempt_count from cf_notification_delivery " +
                "where notification_id=?",
            notificationId);
        assertThat(delivery.get("channel")).isEqualTo("IN_APP");
        assertThat(delivery.get("status")).isEqualTo("CONFIRMED");
        assertThat(delivery.get("locale")).isEqualTo("ru");
        assertThat(delivery.get("delivery_key")).isEqualTo(event.get("event_id") + ":" + fixture.member().id() + ":IN_APP");
        assertThat(((Number) delivery.get("attempt_count")).intValue()).isEqualTo(1);

        DeliveryResult repeated = tx.execute(status -> selected.deliver(request));
        assertThat(repeated).isEqualTo(first);

        DeliveryResult emailQueued = tx.execute(status -> emailSelected.deliver(request));
        assertThat(emailQueued).isEqualTo(new DeliveryResult(NotificationChannel.EMAIL, DeliveryStatus.PENDING));
        DeliveryResult repeatedEmail = tx.execute(status -> emailSelected.deliver(request));
        assertThat(repeatedEmail).isEqualTo(emailQueued);
        assertThat(jdbc.queryForObject(
            "select count(*) from cf_notification_delivery where notification_id=?", Integer.class, notificationId))
            .isEqualTo(2);

        assertThat(pollWorker()).isPositive();
        Map<String, Object> waitingEmail = jdbc.queryForMap(
            "select status,attempt_count,first_attempt_at,idempotency_expires_at,next_attempt_at,last_error,version " +
                "from cf_notification_delivery where notification_id=? and channel='EMAIL'", notificationId);
        assertThat(waitingEmail.get("status")).isEqualTo("PENDING");
        assertThat(((Number) waitingEmail.get("attempt_count")).intValue()).isZero();
        assertThat(waitingEmail.get("first_attempt_at")).isNull();
        assertThat(waitingEmail.get("idempotency_expires_at")).isNull();
        assertThat(waitingEmail.get("next_attempt_at")).isNotNull();
        assertThat(waitingEmail.get("last_error")).isNull();
        assertThat(((Number) waitingEmail.get("version")).longValue()).isZero();
        assertThat(emailGateway.idempotencyWindowCalls()).isZero();
        assertThat(emailGateway.sendCalls()).isZero();
        assertThat(jdbc.queryForObject(
            "select published_at is not null from cf_outbox_event where id=?", Boolean.class, outboxEventId))
            .isTrue();
        assertThat(jdbc.queryForObject(
            "select count(*) from cf_notification_delivery d join cf_notification n on n.id=d.notification_id " +
                "where n.outbox_event_id=? and d.channel='IN_APP'", Integer.class, outboxEventId))
            .isPositive();
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class GatewayTestConfiguration {

        @Bean
        @Primary
        CountingEmailGateway countingEmailGateway() {
            return new CountingEmailGateway();
        }
    }

    static class CountingEmailGateway implements EmailGateway {

        private final AtomicInteger idempotencyWindowCalls = new AtomicInteger();
        private final AtomicInteger sendCalls = new AtomicInteger();

        @Override
        public EmailSendResult send(EmailMessage message, String idempotencyKey) {
            sendCalls.incrementAndGet();
            return EmailSendResult.UNKNOWN;
        }

        @Override
        public Duration idempotencyWindow() {
            idempotencyWindowCalls.incrementAndGet();
            return Duration.ofMinutes(30);
        }

        int idempotencyWindowCalls() {
            return idempotencyWindowCalls.get();
        }

        int sendCalls() {
            return sendCalls.get();
        }
    }
}
