package com.campusflow.notification;

import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Component("notificationWorker")
public class NotificationWorker {

    private static final Logger log = LoggerFactory.getLogger(NotificationWorker.class);
    private static final int BATCH_SIZE = 50;
    private static final List<String> EVENT_TYPES = List.of(
        "MENTOR_ASSIGNED",
        "TASK_ASSIGNED",
        "PROJECT_APPROVED",
        "PROJECT_REJECTED",
        "NEW_FEEDBACK",
        "EVALUATION_RECEIVED",
        "DEADLINE_APPROACHING",
        "JOIN_REQUEST",
        "INVITATION",
        "MEMBERSHIP_DECIDED",
        "CONSULTATION_BOOKED",
        "CONSULTATION_CANCELLED"
    );

    private final JdbcTemplate jdbc;
    private final NotificationEventProcessor processor;
    private final NotificationRetryService retries;
    private final NotificationEmailDeliveryWorker emailDeliveries;

    public NotificationWorker(
        JdbcTemplate jdbc,
        NotificationEventProcessor processor,
        NotificationRetryService retries,
        NotificationEmailDeliveryWorker emailDeliveries
    ) {
        this.jdbc = jdbc;
        this.processor = processor;
        this.retries = retries;
        this.emailDeliveries = emailDeliveries;
    }

    @Scheduled(fixedDelayString = "${campusflow.notifications.poll-interval-ms:1000}")
    public void scheduledPoll() {
        poll();
    }

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public int poll() {
        String placeholders = String.join(",", java.util.Collections.nCopies(EVENT_TYPES.size(), "?"));
        List<Long> ids = jdbc.queryForList(
            "select id from cf_outbox_event where event_type in (" +
                placeholders +
                ") " +
                "and published_at is null and available_at<=now() order by occurred_at,id limit " +
                BATCH_SIZE,
            Long.class,
            EVENT_TYPES.toArray()
        );
        int processed = 0;
        for (Long id : ids) {
            try {
                if (processor.processOne(id)) processed++;
            } catch (RuntimeException failure) {
                log.warn("Notification outbox event {} failed with {}; scheduling retry", id, failure.getClass().getSimpleName());
                try {
                    retries.recordFailure(id);
                } catch (RuntimeException retryFailure) {
                    log.error("Could not schedule notification retry for outbox event {}: {}", id, retryFailure.getClass().getSimpleName());
                }
            }
        }
        try {
            emailDeliveries.dispatchDueBatch();
        } catch (RuntimeException failure) {
            log.warn(
                "Email delivery batch was not dispatched because {}; queued deliveries remain available",
                failure.getClass().getSimpleName()
            );
        }
        return processed;
    }
}
