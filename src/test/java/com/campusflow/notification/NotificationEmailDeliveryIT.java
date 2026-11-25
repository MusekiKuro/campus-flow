package com.campusflow.notification;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import tools.jackson.databind.JsonNode;

@Import(NotificationEmailDeliveryIT.EmailGatewayTestConfiguration.class)
@TestPropertySource(properties = "campusflow.notifications.email.enabled=true")
class NotificationEmailDeliveryIT extends NotificationTestSupport {

    @Autowired
    FakeEmailGateway emailGateway;

    @Autowired
    NotificationEventProcessor eventProcessor;

    @BeforeEach
    void resetFakeGateway() {
        emailGateway.reset();
    }

    @Test
    void emailFailureDoesNotUndoInAppAndEnvelopeCapturesCreationLocale() throws Exception {
        Fixture f = fixture("IN_PROGRESS");
        memberOnlyNotifications(f);
        setLocale(f.member().id(), "ru");
        String address = userEmail(f.member().id());
        emailGateway.returnNext(address, EmailSendResult.RETRYABLE);

        feedback(f, "Private mentor feedback must not appear in email");
        assertThat(pollWorker()).isPositive();

        long notificationId = notificationId(f.member().id(), f.projectId());
        Map<String, Object> inApp = delivery(notificationId, "IN_APP");
        Map<String, Object> email = delivery(notificationId, "EMAIL");
        assertThat(inApp.get("status")).isEqualTo("CONFIRMED");
        assertThat(email.get("status")).isEqualTo("RETRYABLE");
        assertThat(email.get("locale")).isEqualTo("ru");
        assertThat(((Number) email.get("attempt_count")).intValue()).isEqualTo(1);
        assertThat(email.get("first_attempt_at")).isNotNull();
        assertThat(email.get("idempotency_expires_at")).isNotNull();

        JsonNode envelope = json.readTree((String) email.get("email_message_json"));
        assertThat(envelope.path("locale").asText()).isEqualTo("ru");
        assertThat(envelope.path("to").asText()).isEqualTo(userEmail(f.member().id()));
        assertThat(envelope.path("subject").asText()).isEqualTo("Уведомление CampusFlow");
        assertThat(envelope.path("text").asText()).contains("CampusFlow").doesNotContain("Private mentor feedback");
        assertThat(envelope.path("html").asText()).contains("CampusFlow").doesNotContain("Private mentor feedback");
        assertThat(emailGateway.callsFor(address)).hasSize(1);
        assertThat(emailGateway.callsFor(address).get(0).transactionActive()).isFalse();
        assertThat(emailGateway.callsFor(address).get(0).key()).isEqualTo(deliveryKey(f.member().id(), notificationId));
    }

    @Test
    void retryUsesTheSameKeyEnvelopeAndLocaleAfterProfileChanges() throws Exception {
        Fixture f = fixture("IN_PROGRESS");
        memberOnlyNotifications(f);
        setLocale(f.member().id(), "kk");
        String address = userEmail(f.member().id());
        emailGateway.returnNext(address, EmailSendResult.RETRYABLE);
        feedback(f, "Private mentor feedback");
        pollWorker();

        long notificationId = notificationId(f.member().id(), f.projectId());
        Map<String, Object> firstDelivery = delivery(notificationId, "EMAIL");
        String originalKey = (String) firstDelivery.get("delivery_key");
        String originalEnvelope = (String) firstDelivery.get("email_message_json");
        Object originalFirstAttempt = firstDelivery.get("first_attempt_at");
        Object originalExpiry = firstDelivery.get("idempotency_expires_at");
        EmailMessage firstMessage = emailGateway.callsFor(address).get(0).message();

        tx.executeWithoutResult(status ->
            jdbc.update("update jhi_user set email=?,lang_key='en' where id=?", "changed-address@example.test", f.member().id())
        );
        tx.executeWithoutResult(status ->
            jdbc.update(
                "update cf_notification_delivery set next_attempt_at=now() where notification_id=? and channel='EMAIL'",
                notificationId
            )
        );
        emailGateway.returnNext(address, EmailSendResult.CONFIRMED);

        int callsBeforeRetry = emailGateway.callsFor(address).size();
        pollEmailWorker();

        Map<String, Object> retriedDelivery = delivery(notificationId, "EMAIL");
        assertThat(retriedDelivery.get("delivery_key")).isEqualTo(originalKey);
        assertThat(retriedDelivery.get("email_message_json")).isEqualTo(originalEnvelope);
        assertThat(retriedDelivery.get("first_attempt_at")).isEqualTo(originalFirstAttempt);
        assertThat(retriedDelivery.get("idempotency_expires_at")).isEqualTo(originalExpiry);
        assertThat(retriedDelivery.get("locale")).isEqualTo("kk");
        assertThat(retriedDelivery.get("status")).isEqualTo("CONFIRMED");
        assertThat(((Number) retriedDelivery.get("attempt_count")).intValue()).isEqualTo(2);
        assertThat(emailGateway.callsFor(address)).hasSize(callsBeforeRetry + 1);
        assertThat(emailGateway.callsFor(address).get(callsBeforeRetry).message()).isEqualTo(firstMessage);
        assertThat(emailGateway.callsFor(address).get(callsBeforeRetry).key()).isEqualTo(originalKey);
        assertThat(emailGateway.callsFor(address).get(callsBeforeRetry).transactionActive()).isFalse();
        assertThat(
            jdbc.queryForObject(
                "select count(*) from cf_notification_delivery where notification_id=? and channel='IN_APP' " + "and status='CONFIRMED'",
                Integer.class,
                notificationId
            )
        ).isEqualTo(1);
    }

    @Test
    void rechecksCurrentAccessBeforeRetryAndSuppressesEmailWithoutChangingInApp() throws Exception {
        Fixture f = fixture("IN_PROGRESS");
        memberOnlyNotifications(f);
        String address = userEmail(f.member().id());
        emailGateway.returnNext(address, EmailSendResult.RETRYABLE);
        feedback(f, "Private mentor feedback");
        pollWorker();
        long notificationId = notificationId(f.member().id(), f.projectId());

        tx.executeWithoutResult(status ->
            jdbc.update(
                "update cf_project_member set left_at=now(),left_by_user_id=?,version=version+1 " +
                    "where project_id=? and user_id=? and left_at is null",
                f.leader().id(),
                f.projectId(),
                f.member().id()
            )
        );
        tx.executeWithoutResult(status ->
            jdbc.update(
                "update cf_notification_delivery set next_attempt_at=now() where notification_id=? and channel='EMAIL'",
                notificationId
            )
        );

        int callsBeforeSuppression = emailGateway.callsFor(address).size();
        pollEmailWorker();

        Map<String, Object> email = delivery(notificationId, "EMAIL");
        assertThat(email.get("status")).isEqualTo("PERMANENT_FAILURE");
        assertThat(email.get("last_error")).isEqualTo("RECIPIENT_NO_LONGER_ELIGIBLE");
        assertThat(emailGateway.callsFor(address)).hasSize(callsBeforeSuppression);
        assertThat(
            jdbc.queryForObject(
                "select count(*) from cf_notification_delivery where notification_id=? " + "and channel='IN_APP' and status='CONFIRMED'",
                Integer.class,
                notificationId
            )
        ).isEqualTo(1);
    }

    @Test
    void unknownResultOutsideOriginalWindowIsNeverAutomaticallyResent() throws Exception {
        Fixture f = fixture("IN_PROGRESS");
        memberOnlyNotifications(f);
        String address = userEmail(f.member().id());
        emailGateway.returnNext(address, EmailSendResult.UNKNOWN);
        feedback(f, "Private mentor feedback");
        pollWorker();
        long notificationId = notificationId(f.member().id(), f.projectId());

        Map<String, Object> firstDelivery = delivery(notificationId, "EMAIL");
        assertThat(firstDelivery.get("status")).isEqualTo("UNKNOWN");
        assertThat(firstDelivery.get("first_attempt_at")).isNotNull();
        assertThat(firstDelivery.get("idempotency_expires_at")).isNotNull();
        tx.executeWithoutResult(status ->
            jdbc.update(
                "update cf_notification_delivery set first_attempt_at=now()-interval '31 minutes'," +
                    "idempotency_expires_at=now()-interval '1 second',next_attempt_at=now() " +
                    "where notification_id=? and channel='EMAIL'",
                notificationId
            )
        );

        int callsBeforeExpiry = emailGateway.callsFor(address).size();
        pollEmailWorker();

        Map<String, Object> expiredDelivery = delivery(notificationId, "EMAIL");
        assertThat(expiredDelivery.get("status")).isEqualTo("UNKNOWN");
        assertThat(expiredDelivery.get("next_attempt_at")).isNull();
        assertThat(expiredDelivery.get("last_error")).isEqualTo("IDEMPOTENCY_WINDOW_EXPIRED");
        assertThat(emailGateway.callsFor(address)).hasSize(callsBeforeExpiry);
    }

    @Test
    void retryableAfterUnknownStaysAmbiguousAndCannotExtendTheOriginalWindow() throws Exception {
        Fixture f = fixture("IN_PROGRESS");
        memberOnlyNotifications(f);
        String address = userEmail(f.member().id());
        emailGateway.setWindow(Duration.ofMinutes(30));
        emailGateway.returnNext(address, EmailSendResult.UNKNOWN);
        feedback(f, "Private mentor feedback");
        pollWorker();

        long notificationId = notificationId(f.member().id(), f.projectId());
        Map<String, Object> firstAttempt = delivery(notificationId, "EMAIL");
        Object originalFirstAttempt = firstAttempt.get("first_attempt_at");
        Object originalExpiry = firstAttempt.get("idempotency_expires_at");
        assertThat(firstAttempt.get("status")).isEqualTo("UNKNOWN");

        emailGateway.setWindow(Duration.ofMinutes(60));
        emailGateway.returnNext(address, EmailSendResult.RETRYABLE);
        tx.executeWithoutResult(status ->
            jdbc.update(
                "update cf_notification_delivery set next_attempt_at=now() where notification_id=? and channel='EMAIL'",
                notificationId
            )
        );
        int callsBeforeRetry = emailGateway.callsFor(address).size();
        pollEmailWorker();

        Map<String, Object> retryableAfterUnknown = delivery(notificationId, "EMAIL");
        assertThat(retryableAfterUnknown.get("status")).isEqualTo("UNKNOWN");
        assertThat(retryableAfterUnknown.get("first_attempt_at")).isEqualTo(originalFirstAttempt);
        assertThat(retryableAfterUnknown.get("idempotency_expires_at")).isEqualTo(originalExpiry);
        assertThat(emailGateway.callsFor(address)).hasSize(callsBeforeRetry + 1);

        tx.executeWithoutResult(status ->
            jdbc.update(
                "update cf_notification_delivery set first_attempt_at=now()-interval '61 minutes'," +
                    "idempotency_expires_at=now()-interval '1 second',next_attempt_at=now() " +
                    "where notification_id=? and channel='EMAIL'",
                notificationId
            )
        );
        int callsBeforeExpiry = emailGateway.callsFor(address).size();
        pollEmailWorker();

        Map<String, Object> expired = delivery(notificationId, "EMAIL");
        assertThat(expired.get("status")).isEqualTo("UNKNOWN");
        assertThat(expired.get("next_attempt_at")).isNull();
        assertThat(expired.get("last_error")).isEqualTo("IDEMPOTENCY_WINDOW_EXPIRED");
        assertThat(emailGateway.callsFor(address)).hasSize(callsBeforeExpiry);
    }

    @Test
    void permanentGatewayFailureAfterUnknownStaysManualAndPreservesOriginalDelivery() throws Exception {
        Fixture f = fixture("IN_PROGRESS");
        memberOnlyNotifications(f);
        String address = userEmail(f.member().id());
        emailGateway.returnNext(address, EmailSendResult.UNKNOWN);
        feedback(f, "Private mentor feedback");
        pollWorker();

        long notificationId = notificationId(f.member().id(), f.projectId());
        Map<String, Object> firstAttempt = delivery(notificationId, "EMAIL");
        String originalKey = (String) firstAttempt.get("delivery_key");
        String originalEnvelope = (String) firstAttempt.get("email_message_json");
        Object originalFirstAttempt = firstAttempt.get("first_attempt_at");
        Object originalExpiry = firstAttempt.get("idempotency_expires_at");
        assertThat(firstAttempt.get("status")).isEqualTo("UNKNOWN");

        emailGateway.returnNext(address, EmailSendResult.PERMANENT_FAILURE);
        tx.executeWithoutResult(status ->
            jdbc.update(
                "update cf_notification_delivery set next_attempt_at=now() where notification_id=? and channel='EMAIL'",
                notificationId
            )
        );
        int callsBeforeRetry = emailGateway.callsFor(address).size();
        pollEmailWorker();

        Map<String, Object> afterPermanentFailure = delivery(notificationId, "EMAIL");
        assertThat(afterPermanentFailure.get("status")).isEqualTo("UNKNOWN");
        assertThat(afterPermanentFailure.get("last_error")).isEqualTo("GATEWAY_REJECTED_AFTER_UNKNOWN");
        assertThat(afterPermanentFailure.get("next_attempt_at")).isNull();
        assertThat(afterPermanentFailure.get("delivery_key")).isEqualTo(originalKey);
        assertThat(afterPermanentFailure.get("email_message_json")).isEqualTo(originalEnvelope);
        assertThat(afterPermanentFailure.get("first_attempt_at")).isEqualTo(originalFirstAttempt);
        assertThat(afterPermanentFailure.get("idempotency_expires_at")).isEqualTo(originalExpiry);
        assertThat(((Number) afterPermanentFailure.get("attempt_count")).intValue()).isEqualTo(2);
        assertThat(emailGateway.callsFor(address)).hasSize(callsBeforeRetry + 1);

        int callsAfterManualTransition = emailGateway.callsFor(address).size();
        pollEmailWorker();
        assertThat(delivery(notificationId, "EMAIL")).isEqualTo(afterPermanentFailure);
        assertThat(emailGateway.callsFor(address)).hasSize(callsAfterManualTransition);
    }

    @Test
    void unavailableOrInvalidGatewayWindowLeavesPendingAndRetryableRowsUntouched() throws Exception {
        Fixture f = fixture("IN_PROGRESS");
        memberOnlyNotifications(f);
        String address = userEmail(f.member().id());
        emailGateway.returnNext(address, EmailSendResult.RETRYABLE);
        feedback(f, "First notification");
        pollWorker();

        long retryableNotificationId = notificationId(f.member().id(), f.projectId());
        assertThat(delivery(retryableNotificationId, "EMAIL").get("status")).isEqualTo("RETRYABLE");

        emailGateway.failWindowDiscovery();
        feedback(f, "Second notification");
        Long pendingOutboxId = jdbc.queryForObject(
            "select id from cf_outbox_event where project_id=? and event_type='NEW_FEEDBACK' and published_at is null " +
                "order by id desc limit 1",
            Long.class,
            f.projectId()
        );
        assertThat(eventProcessor.processOne(pendingOutboxId)).isTrue();

        long pendingNotificationId = notificationId(f.member().id(), f.projectId());
        assertThat(pendingNotificationId).isNotEqualTo(retryableNotificationId);
        tx.executeWithoutResult(status ->
            jdbc.update(
                "update cf_notification_delivery set next_attempt_at=now() where notification_id=? and channel='EMAIL'",
                retryableNotificationId
            )
        );
        Map<String, Object> retryableBeforeUnavailable = delivery(retryableNotificationId, "EMAIL");
        Map<String, Object> pendingBeforeUnavailable = delivery(pendingNotificationId, "EMAIL");
        assertThat(retryableBeforeUnavailable.get("status")).isEqualTo("RETRYABLE");
        assertThat(pendingBeforeUnavailable.get("status")).isEqualTo("PENDING");
        int callsBeforeUnavailable = emailGateway.callsFor(address).size();
        int windowReadsBeforeUnavailable = emailGateway.windowReads();
        pollEmailWorker();

        assertThat(delivery(retryableNotificationId, "EMAIL")).isEqualTo(retryableBeforeUnavailable);
        assertThat(delivery(pendingNotificationId, "EMAIL")).isEqualTo(pendingBeforeUnavailable);
        assertThat(emailGateway.callsFor(address)).hasSize(callsBeforeUnavailable);
        assertThat(emailGateway.windowReads()).isGreaterThan(windowReadsBeforeUnavailable);

        emailGateway.clearWindowFailure();
        emailGateway.setWindow(Duration.ZERO);
        int windowReadsBeforeInvalid = emailGateway.windowReads();
        pollEmailWorker();

        assertThat(delivery(retryableNotificationId, "EMAIL")).isEqualTo(retryableBeforeUnavailable);
        assertThat(delivery(pendingNotificationId, "EMAIL")).isEqualTo(pendingBeforeUnavailable);
        assertThat(emailGateway.callsFor(address)).hasSize(callsBeforeUnavailable);
        assertThat(emailGateway.windowReads()).isGreaterThan(windowReadsBeforeInvalid);
    }

    @Test
    void unknownRetryIsNotStartedWhenRemainingWindowCannotCoverGatewayTimeout() throws Exception {
        Fixture f = fixture("IN_PROGRESS");
        memberOnlyNotifications(f);
        String address = userEmail(f.member().id());
        emailGateway.returnNext(address, EmailSendResult.UNKNOWN);
        feedback(f, "Private mentor feedback");
        pollWorker();
        long notificationId = notificationId(f.member().id(), f.projectId());

        tx.executeWithoutResult(status ->
            jdbc.update(
                "update cf_notification_delivery set first_attempt_at=now()-interval '1 second'," +
                    "idempotency_expires_at=now()+interval '2 seconds',next_attempt_at=now() " +
                    "where notification_id=? and channel='EMAIL'",
                notificationId
            )
        );
        int callsBeforeGuard = emailGateway.callsFor(address).size();
        pollEmailWorker();

        Map<String, Object> delivery = delivery(notificationId, "EMAIL");
        assertThat(delivery.get("status")).isEqualTo("UNKNOWN");
        assertThat(delivery.get("next_attempt_at")).isNull();
        assertThat(delivery.get("last_error")).isEqualTo("IDEMPOTENCY_WINDOW_TOO_SHORT");
        assertThat(emailGateway.callsFor(address)).hasSize(callsBeforeGuard);
    }

    @Test
    void boundUnknownRetryUsesOriginalKeyPayloadAndWindow() throws Exception {
        Fixture f = fixture("IN_PROGRESS");
        memberOnlyNotifications(f);
        String address = userEmail(f.member().id());
        emailGateway.bindResend("re_synthetic_a", "notifications@example.test");
        emailGateway.returnNext(address, EmailSendResult.UNKNOWN);
        feedback(f, "Generic feedback");
        pollWorker();
        long notificationId = notificationId(f.member().id(), f.projectId());
        Map<String, Object> first = delivery(notificationId, "EMAIL");
        assertThat(first.get("status")).isEqualTo("UNKNOWN");
        assertThat(
            json
                .readTree((String) first.get("email_message_json"))
                .path("_deliveryGateway")
                .asText()
        ).startsWith("resend-json-v1:");

        emailGateway.returnNext(address, EmailSendResult.CONFIRMED);
        tx.executeWithoutResult(status ->
            jdbc.update(
                "update cf_notification_delivery set next_attempt_at=now() where notification_id=? and channel='EMAIL'",
                notificationId
            )
        );
        pollEmailWorker();

        Map<String, Object> retried = delivery(notificationId, "EMAIL");
        assertThat(retried.get("status")).isEqualTo("CONFIRMED");
        assertThat(retried.get("first_attempt_at")).isEqualTo(first.get("first_attempt_at"));
        assertThat(retried.get("idempotency_expires_at")).isEqualTo(first.get("idempotency_expires_at"));
        assertThat(retried.get("email_message_json")).isEqualTo(first.get("email_message_json"));
        assertThat(emailGateway.callsFor(address)).hasSize(2);
        assertThat(emailGateway.callsFor(address).get(1).key()).isEqualTo(emailGateway.callsFor(address).get(0).key());
        assertThat(emailGateway.callsFor(address).get(1).message()).isEqualTo(emailGateway.callsFor(address).get(0).message());
    }

    @Test
    void boundUnknownRetryStopsBeforeNetworkWhenSenderChanges() throws Exception {
        Fixture f = fixture("IN_PROGRESS");
        memberOnlyNotifications(f);
        String address = userEmail(f.member().id());
        emailGateway.bindResend("re_synthetic_a", "notifications@example.test");
        emailGateway.returnNext(address, EmailSendResult.UNKNOWN);
        feedback(f, "Generic feedback");
        pollWorker();
        long notificationId = notificationId(f.member().id(), f.projectId());

        emailGateway.bindResend("re_synthetic_a", "changed-sender@example.test");
        tx.executeWithoutResult(status ->
            jdbc.update(
                "update cf_notification_delivery set next_attempt_at=now() where notification_id=? and channel='EMAIL'",
                notificationId
            )
        );
        pollEmailWorker();

        Map<String, Object> stopped = delivery(notificationId, "EMAIL");
        assertThat(stopped.get("status")).isEqualTo("UNKNOWN");
        assertThat(stopped.get("last_error")).isEqualTo("EMAIL_GATEWAY_OR_PAYLOAD_CHANGED");
        assertThat(stopped.get("next_attempt_at")).isNull();
        assertThat(((Number) stopped.get("attempt_count")).intValue()).isEqualTo(1);
        assertThat(emailGateway.callsFor(address)).hasSize(1);
    }

    @Test
    void boundUnknownRetryStopsBeforeNetworkWhenPayloadChanges() throws Exception {
        Fixture f = fixture("IN_PROGRESS");
        memberOnlyNotifications(f);
        String address = userEmail(f.member().id());
        emailGateway.bindResend("re_synthetic_a", "notifications@example.test");
        emailGateway.returnNext(address, EmailSendResult.UNKNOWN);
        feedback(f, "Generic feedback");
        pollWorker();
        long notificationId = notificationId(f.member().id(), f.projectId());

        tx.executeWithoutResult(status ->
            jdbc.update(
                "update cf_notification_delivery " +
                    "set email_message_json=jsonb_set(email_message_json,'{text}',to_jsonb('changed text'::text)),next_attempt_at=now() " +
                    "where notification_id=? and channel='EMAIL'",
                notificationId
            )
        );
        pollEmailWorker();

        Map<String, Object> stopped = delivery(notificationId, "EMAIL");
        assertThat(stopped.get("status")).isEqualTo("UNKNOWN");
        assertThat(stopped.get("last_error")).isEqualTo("EMAIL_GATEWAY_OR_PAYLOAD_CHANGED");
        assertThat(stopped.get("next_attempt_at")).isNull();
        assertThat(emailGateway.callsFor(address)).hasSize(1);
    }

    @Test
    void attemptedLegacyEnvelopeCannotBeAdoptedByResend() throws Exception {
        Fixture f = fixture("IN_PROGRESS");
        memberOnlyNotifications(f);
        String address = userEmail(f.member().id());
        feedback(f, "Generic feedback");
        long eventId = jdbc.queryForObject(
            "select id from cf_outbox_event where project_id=? and event_type='NEW_FEEDBACK' " +
                "and published_at is null order by id desc limit 1",
            Long.class,
            f.projectId()
        );
        assertThat(eventProcessor.processOne(eventId)).isTrue();
        long notificationId = notificationId(f.member().id(), f.projectId());
        tx.executeWithoutResult(status ->
            jdbc.update(
                "update cf_notification_delivery set status='UNKNOWN',attempt_count=1," +
                    "first_attempt_at=now(),idempotency_expires_at=now()+interval '23 hours',next_attempt_at=now()," +
                    "email_message_json=email_message_json-'_deliveryGateway' where notification_id=? and channel='EMAIL'",
                notificationId
            )
        );
        emailGateway.bindResend("re_synthetic_a", "notifications@example.test");

        pollEmailWorker();

        Map<String, Object> stopped = delivery(notificationId, "EMAIL");
        assertThat(stopped.get("status")).isEqualTo("UNKNOWN");
        assertThat(stopped.get("last_error")).isEqualTo("EMAIL_GATEWAY_OR_PAYLOAD_CHANGED");
        assertThat(stopped.get("next_attempt_at")).isNull();
        assertThat(emailGateway.callsFor(address)).isEmpty();
    }

    private long notificationId(long recipientId, long projectId) {
        return jdbc.queryForObject(
            "select id from cf_notification where recipient_id=? and project_id=? " +
                "and template_key='NEW_FEEDBACK' order by id desc limit 1",
            Long.class,
            recipientId,
            projectId
        );
    }

    private Map<String, Object> delivery(long notificationId, String channel) {
        return jdbc.queryForMap(
            "select status,locale,delivery_key,attempt_count,next_attempt_at,sent_at,last_error," +
                "first_attempt_at,idempotency_expires_at,email_message_json::text as email_message_json,version " +
                "from cf_notification_delivery where notification_id=? and channel=?",
            notificationId,
            channel
        );
    }

    private String deliveryKey(long recipientId, long notificationId) {
        String eventId = jdbc.queryForObject(
            "select e.event_id::text from cf_outbox_event e join cf_notification n " + "on n.outbox_event_id=e.id where n.id=?",
            String.class,
            notificationId
        );
        return eventId + ":" + recipientId + ":EMAIL";
    }

    private String userEmail(long recipientId) {
        return jdbc.queryForObject("select email from jhi_user where id=?", String.class, recipientId);
    }

    private void memberOnlyNotifications(Fixture fixture) {
        tx.executeWithoutResult(status -> jdbc.update("update jhi_user set activated=false where id=?", fixture.leader().id()));
    }

    private void setLocale(long userId, String locale) {
        tx.executeWithoutResult(status -> jdbc.update("update jhi_user set lang_key=? where id=?", locale, userId));
    }

    private int pollEmailWorker() {
        try {
            Object result = context
                .getBean("notificationEmailDeliveryWorker")
                .getClass()
                .getMethod("dispatchDueBatch")
                .invoke(context.getBean("notificationEmailDeliveryWorker"));
            return result == null ? 0 : ((Number) result).intValue();
        } catch (ReflectiveOperationException failure) {
            throw new AssertionError("Could not invoke the email delivery worker", failure);
        }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class EmailGatewayTestConfiguration {

        @Bean
        @Primary
        FakeEmailGateway fakeEmailGateway() {
            return new FakeEmailGateway();
        }
    }

    static final class FakeEmailGateway implements EmailGateway {

        private final Map<String, java.util.Queue<EmailSendResult>> results = new ConcurrentHashMap<>();
        private final List<Call> calls = new CopyOnWriteArrayList<>();
        private final AtomicReference<Duration> window = new AtomicReference<>(Duration.ofMinutes(30));
        private final AtomicReference<RuntimeException> windowFailure = new AtomicReference<>();
        private final AtomicInteger windowReads = new AtomicInteger();
        private final AtomicReference<ResendEmailGateway> binding = new AtomicReference<>();

        @Override
        public EmailSendResult send(EmailMessage message, String idempotencyKey) {
            calls.add(new Call(message, idempotencyKey, TransactionSynchronizationManager.isActualTransactionActive()));
            java.util.Queue<EmailSendResult> recipientResults = results.get(message.recipientAddress());
            EmailSendResult result = recipientResults == null ? null : recipientResults.poll();
            return result == null ? EmailSendResult.UNKNOWN : result;
        }

        @Override
        public Duration idempotencyWindow() {
            windowReads.incrementAndGet();
            RuntimeException failure = windowFailure.get();
            if (failure != null) throw failure;
            return window.get();
        }

        @Override
        public String deliveryIdentity(String envelope) {
            ResendEmailGateway configured = binding.get();
            return configured == null ? EmailGateway.super.deliveryIdentity(envelope) : configured.deliveryIdentity(envelope);
        }

        @Override
        public boolean requiresBoundEnvelope() {
            return binding.get() != null;
        }

        void bindResend(String key, String sender) {
            binding.set(new ResendEmailGateway(key, sender));
            window.set(Duration.ofHours(23));
        }

        void returnNext(String recipientAddress, EmailSendResult result) {
            results.computeIfAbsent(recipientAddress, key -> new java.util.concurrent.ConcurrentLinkedQueue<>()).add(result);
        }

        void setWindow(Duration value) {
            window.set(value);
        }

        void failWindowDiscovery() {
            windowFailure.set(new IllegalStateException("Fake gateway status is unavailable"));
        }

        void clearWindowFailure() {
            windowFailure.set(null);
        }

        int windowReads() {
            return windowReads.get();
        }

        List<Call> callsFor(String recipientAddress) {
            return calls
                .stream()
                .filter(call -> recipientAddress.equals(call.message().recipientAddress()))
                .toList();
        }

        void reset() {
            results.clear();
            calls.clear();
            window.set(Duration.ofMinutes(30));
            windowFailure.set(null);
            windowReads.set(0);
            binding.set(null);
        }

        record Call(EmailMessage message, String key, boolean transactionActive) {}
    }
}
