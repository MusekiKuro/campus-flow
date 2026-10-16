package com.campusflow.milestone;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

import com.campusflow.IntegrationTest;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@IntegrationTest
@AutoConfigureMockMvc(print = MockMvcPrint.NONE, printOnlyOnFailure = false)
@Import(MilestoneClockIT.ClockFixture.class)
class MilestoneClockIT {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired TransactionTemplate tx;
    @Autowired PasswordEncoder passwords;
    @Autowired MutableClock clock;
    MilestoneTestSupport f;

    @BeforeEach void fixtures() {
        // Issue sessions at wall-clock time; the JWT decoder validates expiry against wall time.
        clock.set(Instant.now());
        f = new MilestoneTestSupport(mvc, json, jdbc, tx, passwords);
    }

    @Test void deadlineExpiresExactlyAtNextAlmatyMidnight() throws Exception {
        var leader = f.session("ROLE_USER");
        // Move only domain time after login so the simulated midnight does not expire the JWT.
        clock.set(Instant.parse("2026-10-12T18:59:59.999Z"));
        var project = f.project(leader, null, "IN_PROGRESS", "2026-12-31");
        var create = mvc.perform(post("/api/milestones").header("Authorization", leader.authorization())
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of(
                "projectId", project.id(), "title", "Boundary", "description", "Description",
                "deadline", "2026-10-12")))).andReturn().getResponse();
        assertThat(create.getStatus()).isEqualTo(201);
        long id = json.readTree(create.getContentAsString()).path("id").asLong();
        JsonNode before = read(leader, id);
        assertThat(before.path("status").asText()).isEqualTo("NOT_STARTED");
        assertThat(before.path("overdue").asBoolean()).isFalse();
        clock.set(Instant.parse("2026-10-12T19:00:00Z"));
        JsonNode atBoundary = read(leader, id);
        assertThat(atBoundary.path("status").asText()).isEqualTo("NOT_STARTED");
        assertThat(atBoundary.path("overdue").asBoolean()).isTrue();
        var start = mvc.perform(post("/api/milestones/{id}/actions/start", id)
            .header("Authorization", leader.authorization()).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsBytes(Map.of("expectedVersion", 0, "reason", "Start"))))
            .andReturn().getResponse();
        assertThat(start.getStatus()).isEqualTo(200);
        assertThat(json.readTree(start.getContentAsString()).path("overdue").asBoolean()).isTrue();
        var complete = mvc.perform(post("/api/milestones/{id}/actions/complete", id)
            .header("Authorization", leader.authorization()).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsBytes(Map.of("expectedVersion", 1, "reason", "Finished"))))
            .andReturn().getResponse();
        assertThat(complete.getStatus()).isEqualTo(200);
        assertThat(json.readTree(complete.getContentAsString()).path("overdue").asBoolean()).isFalse();
    }

    private JsonNode read(MilestoneTestSupport.Session leader, long id) throws Exception {
        var response = mvc.perform(get("/api/milestones/{id}", id)
            .header("Authorization", leader.authorization())).andReturn().getResponse();
        assertThat(response.getStatus()).isEqualTo(200);
        return json.readTree(response.getContentAsString());
    }

    @TestConfiguration
    static class ClockFixture {
        @Bean @Primary MutableClock milestoneTestClock() { return new MutableClock(); }
    }

    static final class MutableClock extends Clock {
        private volatile Instant now = Instant.parse("2026-10-12T18:59:59.999Z");
        void set(Instant value) { now = value; }
        @Override public Instant instant() { return now; }
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return this; }
    }
}
