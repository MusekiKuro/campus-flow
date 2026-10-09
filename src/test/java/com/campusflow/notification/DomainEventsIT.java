package com.campusflow.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.campusflow.IntegrationTest;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionTemplate;

@IntegrationTest
class DomainEventsIT {

    @Autowired
    private DomainEvents events;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private TransactionTemplate transactions;

    @Test
    void recordNeedsCallerTransactionAndRollsBackWithIt() {
        String key = "test." + UUID.randomUUID();
        var event = BusinessEvent.create(
            key,
            "TEST_EVENT",
            31L,
            null,
            new BusinessEvent.Payload(1L, null, "test"),
            Clock.fixed(Instant.parse("2026-10-08T12:00:00Z"), ZoneOffset.UTC)
        );

        assertThatThrownBy(() -> events.record(event)).isInstanceOf(IllegalTransactionStateException.class);
        assertThatThrownBy(() ->
            transactions.executeWithoutResult(status -> {
                events.record(event);
                assertThat(jdbc.queryForObject("select count(*) from cf_outbox_event where event_key=?", Integer.class, key)).isEqualTo(1);
                throw new AbortTransaction();
            })
        ).isInstanceOf(AbortTransaction.class);
        assertThat(jdbc.queryForObject("select count(*) from cf_outbox_event where event_key=?", Integer.class, key)).isZero();

        transactions.executeWithoutResult(status -> events.record(event));
        assertThat(jdbc.queryForObject("select count(*) from cf_outbox_event where event_key=?", Integer.class, key)).isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from cf_notification where event_key=?", Integer.class, key)).isZero();
        assertThat(jdbc.queryForObject("select occurred_at from cf_outbox_event where event_key=?", Instant.class, key)).isEqualTo(
            Instant.parse("2026-10-08T12:00:00Z")
        );
    }

    private static final class AbortTransaction extends RuntimeException {}
}
