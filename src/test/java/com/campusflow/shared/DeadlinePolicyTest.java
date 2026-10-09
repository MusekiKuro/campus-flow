package com.campusflow.shared;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;

class DeadlinePolicyTest {

    private final DeadlinePolicy policy = new DeadlinePolicy();

    @Test
    void almatyCalendarDeadlineEndsAtTheNextLocalMidnight() {
        LocalDate deadline = LocalDate.of(2026, 10, 8);
        Instant boundary = Instant.parse("2026-10-08T19:00:00Z");
        assertThat(policy.endExclusive(deadline)).isEqualTo(boundary);
        assertThat(policy.reminderAt(deadline)).isEqualTo(boundary.minusSeconds(86_400));
        assertThat(policy.isOverdue(deadline, boundary.minusNanos(1))).isFalse();
        assertThat(policy.isOverdue(deadline, boundary)).isTrue();
    }
}
