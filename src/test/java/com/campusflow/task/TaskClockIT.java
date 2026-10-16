package com.campusflow.task;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import com.campusflow.IntegrationTest;
import com.campusflow.shared.DeadlinePolicy;
import java.time.*;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;

@IntegrationTest
@AutoConfigureMockMvc(print = MockMvcPrint.NONE, printOnlyOnFailure = false)
@Import(TaskClockIT.TestClockConfiguration.class)
class TaskClockIT extends TaskTestSupport {
    @Autowired MutableClock clock;
    @Autowired DeadlinePolicy deadlines;

    @BeforeEach
    void resetClockToWallTime() { clock.set(Instant.now()); }

    @Test
    void overdueChangesExactlyAtNextAlmatyMidnightAndDoneNeverBecomesOverdue() throws Exception {
        LocalDate due = LocalDate.of(2026, 10, 12);
        Instant boundary = deadlines.endExclusive(due);
        // Project fixtures authenticate several users, so issue their JWTs before simulating old domain time.
        Project p = project("IN_PROGRESS");
        clock.set(boundary.minusNanos(1));
        long active = task(p, p.leader(), p.member(), "TODO", "Boundary");
        long done = task(p, p.leader(), p.member(), "DONE", "Finished");
        tx.executeWithoutResult(s -> jdbc.update("update cf_task set deadline=? where id in (?,?)", due, active, done));
        assertThat(overdue(p.leader(), active)).isFalse();
        assertThat(overdue(p.leader(), done)).isFalse();
        clock.set(boundary);
        assertThat(overdue(p.leader(), active)).isTrue();
        assertThat(overdue(p.leader(), done)).isFalse();
    }

    private boolean overdue(Session actor, long id) throws Exception {
        var response = mvc.perform(get("/api/tasks/{id}", id).header("Authorization", actor.bearer()))
            .andReturn().getResponse();
        assertThat(response.getStatus()).isEqualTo(200);
        return body(response).path("overdue").asBoolean();
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class TestClockConfiguration {
        @Bean @Primary MutableClock taskTestClock() { return new MutableClock(); }
    }
    static final class MutableClock extends Clock {
        private final AtomicReference<Instant> value = new AtomicReference<>(Instant.now());
        void set(Instant instant) { value.set(instant); }
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return value.get(); }
    }
}
