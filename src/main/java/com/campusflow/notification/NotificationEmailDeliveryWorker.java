package com.campusflow.notification;

import java.time.Duration;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** Sends queued email outside caller transactions and preserves uncertain delivery results as UNKNOWN. */
@Component("notificationEmailDeliveryWorker")
public class NotificationEmailDeliveryWorker {

    private static final Logger log = LoggerFactory.getLogger(NotificationEmailDeliveryWorker.class);
    private static final int BATCH_SIZE = 50;
    private static final long REQUEST_WINDOW_SAFETY_MILLIS = 1_000;

    private final boolean enabled;
    private final EmailGateway gateway;
    private final NotificationEmailDeliveryState state;
    private final NotificationService notifications;
    private final ObjectMapper mapper;

    public NotificationEmailDeliveryWorker(
        @Value("${campusflow.notifications.email.enabled:false}") boolean enabled,
        EmailGateway gateway,
        NotificationEmailDeliveryState state,
        NotificationService notifications,
        ObjectMapper mapper
    ) {
        this.enabled = enabled;
        this.gateway = gateway;
        this.state = state;
        this.notifications = notifications;
        this.mapper = mapper;
    }

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public int dispatchDueBatch() {
        if (!enabled) return 0;
        long minimumRetryWindowMillis;
        try {
            Duration timeout = gateway.requestTimeout();
            long timeoutMillis = timeout == null ? 0 : timeout.toMillis();
            if (timeoutMillis <= 0 || timeoutMillis > Long.MAX_VALUE - REQUEST_WINDOW_SAFETY_MILLIS) {
                throw new IllegalStateException("Gateway reported an invalid request timeout");
            }
            minimumRetryWindowMillis = timeoutMillis + REQUEST_WINDOW_SAFETY_MILLIS;
        } catch (RuntimeException invalidTimeout) {
            log.warn("Email gateway has no usable request timeout; queued deliveries remain untouched");
            return 0;
        }

        state.expireAmbiguousDeliveries(minimumRetryWindowMillis);
        List<Long> dueIds = state.dueIds(BATCH_SIZE, minimumRetryWindowMillis);
        if (dueIds.isEmpty()) return 0;

        long windowMillis;
        try {
            Duration window = gateway.idempotencyWindow();
            windowMillis = window == null ? 0 : window.toMillis();
            if (windowMillis <= 0) throw new IllegalStateException("Gateway reported an invalid idempotency window");
        } catch (RuntimeException unavailable) {
            log.warn("Email gateway is unavailable; {} queued deliveries remain untouched", dueIds.size());
            return 0;
        }

        int dispatched = 0;
        for (Long dueId : dueIds) {
            var claim = state.claim(dueId, windowMillis, minimumRetryWindowMillis);
            if (claim.isEmpty()) continue;
            NotificationEmailDeliveryState.ClaimedEmail delivery = claim.orElseThrow();
            boolean eligible;
            try {
                eligible = notifications.isCurrentlyVisible(delivery.notificationId(), delivery.recipientId());
            } catch (RuntimeException accessCheckFailure) {
                state.deferWithoutNetwork(delivery, "ACCESS_CHECK_FAILED", minimumRetryWindowMillis);
                log.warn("Current access could not be rechecked for email delivery {}", delivery.deliveryId());
                continue;
            }
            if (!eligible) {
                state.suppress(delivery, "RECIPIENT_NO_LONGER_ELIGIBLE");
                continue;
            }

            EmailMessage message;
            try {
                message = parseEnvelope(delivery.immutableEnvelope());
            } catch (RuntimeException invalidEnvelope) {
                state.suppress(delivery, "INVALID_EMAIL_ENVELOPE");
                continue;
            }

            if ("UNKNOWN".equals(delivery.previousStatus()) &&
                !state.hasSufficientUnknownWindow(delivery, minimumRetryWindowMillis)) {
                state.stopUnknownForInsufficientWindow(delivery);
                continue;
            }

            EmailSendResult result;
            try {
                result = gateway.send(message, delivery.deliveryKey());
            } catch (RuntimeException uncertainFailure) {
                result = EmailSendResult.UNKNOWN;
            }
            if (result == null) result = EmailSendResult.UNKNOWN;
            state.complete(delivery, result, null, minimumRetryWindowMillis);
            dispatched++;
        }
        return dispatched;
    }

    private EmailMessage parseEnvelope(String serialized) {
        JsonNode envelope = mapper.readTree(serialized);
        return new EmailMessage(
            envelope.path("to").asText(),
            envelope.path("locale").asText(),
            envelope.path("subject").asText(),
            envelope.path("text").asText(),
            envelope.path("html").asText()
        );
    }
}
