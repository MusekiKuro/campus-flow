package com.campusflow.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;

@Import(NotificationEmailDeliveryIT.EmailGatewayTestConfiguration.class)
@TestPropertySource(
    properties = {
        "campusflow.notifications.email.enabled=true",
        "campusflow.notifications.email.provider=resend",
        "campusflow.notifications.email.resend.api-key=re_synthetic_key",
        "campusflow.notifications.email.resend.from=notifications@example.test",
    }
)
class NotificationEmailCutoffIT extends NotificationTestSupport {

    private static final Instant CUTOFF = Instant.now().truncatedTo(ChronoUnit.SECONDS);
    private static final long WINDOW_MILLIS = 30 * 60 * 1000;
    private static final long MINIMUM_RETRY_MILLIS = 4_000;

    @Autowired
    NotificationEmailDeliveryState state;

    @Autowired
    NotificationEmailDeliveryWorker emailWorker;

    @Autowired
    NotificationEventProcessor events;

    @Autowired
    NotificationEmailDeliveryIT.FakeEmailGateway gateway;

    private final List<Long> testProjects = new ArrayList<>();

    @DynamicPropertySource
    static void cutoff(DynamicPropertyRegistry registry) {
        registry.add("campusflow.notifications.email.send-not-before", CUTOFF::toString);
    }

    @BeforeEach
    void resetGateway() {
        gateway.reset();
    }

    @AfterEach
    void removeOnlyThisTestsEmailDeliveries() {
        tx.executeWithoutResult(status ->
            testProjects.forEach(projectId ->
                jdbc.update(
                    "delete from cf_notification_delivery d using cf_notification n " +
                        "where d.notification_id=n.id and n.project_id=? and d.channel='EMAIL'",
                    projectId
                )
            )
        );
    }

    @Test
    void oldDeliveryRemainsUnchangedWhileNewDeliveryIsSent() throws Exception {
        Fixture fixture = sampleFixture();
        memberOnly(fixture);
        long old = createFeedbackDelivery(fixture);
        tx.executeWithoutResult(status ->
            jdbc.update("update cf_notification_delivery set created_at=? where id=?", Timestamp.from(CUTOFF.minusSeconds(1)), old)
        );
        Map<String, Object> before = deliveryState(old);

        long fresh = createFeedbackDelivery(fixture);
        gateway.returnNext(userEmail(fixture.member().id()), EmailSendResult.CONFIRMED);
        assertThat(state.dueIds(50, MINIMUM_RETRY_MILLIS)).contains(fresh).doesNotContain(old);
        emailWorker.dispatchDueBatch();

        assertThat(deliveryState(old)).isEqualTo(before);
        assertThat(deliveryState(fresh).get("status")).isEqualTo("CONFIRMED");
        assertThat(gateway.callsFor(userEmail(fixture.member().id()))).hasSize(1);
    }

    @Test
    void oldEventProcessedLaterCannotSendOrExpireAnUnknownAttempt() throws Exception {
        Fixture fixture = sampleFixture();
        memberOnly(fixture);
        feedback(fixture, "Late processing of old event");
        long event = unpublishedFeedback(fixture);
        tx.executeWithoutResult(status ->
            jdbc.update("update cf_outbox_event set created_at=? where id=?", Timestamp.from(CUTOFF.minusSeconds(1)), event)
        );
        assertThat(events.processOne(event)).isTrue();
        long delivery = deliveryFor(event, fixture.member().id());

        assertThat(state.dueIds(50, MINIMUM_RETRY_MILLIS)).doesNotContain(delivery);
        assertThat(state.claim(delivery, WINDOW_MILLIS, MINIMUM_RETRY_MILLIS)).isEmpty();
        tx.executeWithoutResult(status ->
            jdbc.update(
                "update cf_notification_delivery set status='UNKNOWN',attempt_count=1," +
                    "first_attempt_at=?,idempotency_expires_at=?,next_attempt_at=now(),last_error='OLD_ATTEMPT' where id=?",
                Timestamp.from(CUTOFF.minusSeconds(100)),
                Timestamp.from(CUTOFF.minusSeconds(50)),
                delivery
            )
        );
        Map<String, Object> before = deliveryState(delivery);

        state.expireAmbiguousDeliveries(MINIMUM_RETRY_MILLIS);
        emailWorker.dispatchDueBatch();

        assertThat(deliveryState(delivery)).isEqualTo(before);
        assertThat(gateway.callsFor(userEmail(fixture.member().id()))).isEmpty();
    }

    @Test
    void bothTimestampsExactlyAtTheBoundaryAreEligible() throws Exception {
        Fixture fixture = sampleFixture();
        memberOnly(fixture);
        feedback(fixture, "Boundary event");
        long event = unpublishedFeedback(fixture);
        tx.executeWithoutResult(status -> jdbc.update("update cf_outbox_event set created_at=? where id=?", Timestamp.from(CUTOFF), event));
        assertThat(events.processOne(event)).isTrue();
        long delivery = deliveryFor(event, fixture.member().id());
        tx.executeWithoutResult(status ->
            jdbc.update("update cf_notification_delivery set created_at=? where id=?", Timestamp.from(CUTOFF), delivery)
        );

        gateway.returnNext(userEmail(fixture.member().id()), EmailSendResult.CONFIRMED);
        assertThat(state.dueIds(50, MINIMUM_RETRY_MILLIS)).contains(delivery);
        emailWorker.dispatchDueBatch();
        assertThat(deliveryState(delivery).get("status")).isEqualTo("CONFIRMED");
        assertThat(gateway.callsFor(userEmail(fixture.member().id()))).hasSize(1);
    }

    @Test
    void oldBacklogDoesNotConsumeTheBatchLimit() throws Exception {
        Fixture fixture = sampleFixture();
        memberOnly(fixture);
        feedback(fixture, "Seed event for the old backlog");
        long seedEvent = unpublishedFeedback(fixture);
        assertThat(events.processOne(seedEvent)).isTrue();
        long seedDelivery = deliveryFor(seedEvent, fixture.member().id());
        tx.executeWithoutResult(status -> {
            jdbc.update(
                "update cf_notification_delivery set created_at=? where id=?",
                Timestamp.from(CUTOFF.minusSeconds(10)),
                seedDelivery
            );
            jdbc.update(
                "with events as (insert into cf_outbox_event " +
                    "(created_at,event_id,event_key,event_type,object_id,project_id,occurred_at,payload_json,retry_count,available_at,published_at) " +
                    "select ?,gen_random_uuid(),'cutoff-bulk-'||gen_random_uuid()::text,e.event_type,e.object_id,e.project_id," +
                    "e.occurred_at,e.payload_json,0,now(),now() from cf_outbox_event e cross join generate_series(1,55) " +
                    "where e.id=? returning id,event_key,project_id,object_id), notices as (" +
                    "insert into cf_notification(recipient_id,outbox_event_id,event_key,template_key,payload_json,project_id,object_id) " +
                    "select ?,id,event_key,'NEW_FEEDBACK','{}'::jsonb,project_id,object_id from events returning id,event_key) " +
                    "insert into cf_notification_delivery(created_at,notification_id,channel,status,locale,delivery_key,attempt_count," +
                    "next_attempt_at,email_message_json) select ?,id,'EMAIL','PENDING','en',event_key||':EMAIL',0,?," +
                    "'{\"to\":\"unused@example.test\"}'::jsonb from notices",
                Timestamp.from(CUTOFF.minusSeconds(10)),
                seedEvent,
                fixture.member().id(),
                Timestamp.from(CUTOFF.minusSeconds(10)),
                Timestamp.from(CUTOFF.minusSeconds(5))
            );
        });
        long fresh = createFeedbackDelivery(fixture);
        gateway.returnNext(userEmail(fixture.member().id()), EmailSendResult.CONFIRMED);

        assertThat(state.dueIds(1, MINIMUM_RETRY_MILLIS)).containsExactly(fresh);
        emailWorker.dispatchDueBatch();

        assertThat(deliveryState(fresh).get("status")).isEqualTo("CONFIRMED");
        assertThat(gateway.callsFor(userEmail(fixture.member().id()))).hasSize(1);
        assertThat(
            jdbc.queryForObject(
                "select count(*) from cf_notification_delivery where delivery_key like 'cutoff-bulk-%' " +
                    "and status='PENDING' and attempt_count=0",
                Integer.class
            )
        ).isEqualTo(55);
    }

    @Test
    void enabledResendRequiresAnUnambiguousDatabasePrecisionUtcCutoff() {
        for (String invalid : new String[] { "", "not-a-date", "2026-11-06T12:00:00+00:00", "2026-11-06T12:00:00.123456789Z" }) {
            assertThatThrownBy(() -> new NotificationEmailDeliveryState(jdbc, "resend", true, invalid)).isInstanceOf(
                IllegalArgumentException.class
            );
        }
        assertThatCode(() ->
            new NotificationEmailDeliveryState(jdbc, "resend", true, "2026-11-06T12:00:00.123456Z")
        ).doesNotThrowAnyException();
        assertThatCode(() -> new NotificationEmailDeliveryState(jdbc, "resend", false, "")).doesNotThrowAnyException();
        assertThatCode(() -> new NotificationEmailDeliveryState(jdbc, "local-fake", true, "")).doesNotThrowAnyException();
    }

    private Fixture sampleFixture() throws Exception {
        Fixture fixture = fixture("IN_PROGRESS");
        testProjects.add(fixture.projectId());
        return fixture;
    }

    private void memberOnly(Fixture fixture) {
        tx.executeWithoutResult(status -> jdbc.update("update jhi_user set activated=false where id=?", fixture.leader().id()));
    }

    private long createFeedbackDelivery(Fixture fixture) throws Exception {
        feedback(fixture, "Generic feedback");
        long event = unpublishedFeedback(fixture);
        assertThat(events.processOne(event)).isTrue();
        return deliveryFor(event, fixture.member().id());
    }

    private long unpublishedFeedback(Fixture fixture) {
        return jdbc.queryForObject(
            "select id from cf_outbox_event where project_id=? and event_type='NEW_FEEDBACK' " +
                "and published_at is null order by id desc limit 1",
            Long.class,
            fixture.projectId()
        );
    }

    private long deliveryFor(long event, long recipient) {
        return jdbc.queryForObject(
            "select d.id from cf_notification_delivery d join cf_notification n on n.id=d.notification_id " +
                "where n.outbox_event_id=? and n.recipient_id=? and d.channel='EMAIL'",
            Long.class,
            event,
            recipient
        );
    }

    private Map<String, Object> deliveryState(long id) {
        return jdbc.queryForMap(
            "select status,attempt_count,next_attempt_at,first_attempt_at,idempotency_expires_at," +
                "last_error,version,updated_at from cf_notification_delivery where id=?",
            id
        );
    }

    private String userEmail(long id) {
        return jdbc.queryForObject("select email from jhi_user where id=?", String.class, id);
    }
}
