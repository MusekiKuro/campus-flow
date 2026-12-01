package com.campusflow.analytics;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.campusflow.IntegrationTest;
import com.campusflow.shared.DeadlinePolicy;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@IntegrationTest
@AutoConfigureMockMvc(print = MockMvcPrint.NONE, printOnlyOnFailure = false)
class AdminMentorAnalyticsIT {

    private static final String PASSWORD = "cf-admin-analytics-password";
    private static final String URL = "/api/admin/analytics/mentors";

    @Autowired
    MockMvc mvc;

    @Autowired
    ObjectMapper json;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    TransactionTemplate tx;

    @Autowired
    PasswordEncoder passwords;

    @Test
    void onlyAdminReadsDepartmentAnalytics() throws Exception {
        User student = session("ROLE_USER");
        User mentor = session("ROLE_MENTOR");
        User admin = session("ROLE_ADMIN");
        assertThat(mvc.perform(get(URL)).andReturn().getResponse().getStatus()).isEqualTo(401);
        assertThat(mvc.perform(get(URL).header("Authorization", student.bearer())).andReturn().getResponse().getStatus()).isEqualTo(403);
        assertThat(mvc.perform(get(URL).header("Authorization", mentor.bearer())).andReturn().getResponse().getStatus()).isEqualTo(403);
        assertThat(mvc.perform(get(URL).header("Authorization", admin.bearer())).andReturn().getResponse().getStatus()).isEqualTo(200);
    }

    @Test
    void countsOnlyLiveProjectsAndActiveMentors() throws Exception {
        User admin = session("ROLE_ADMIN");
        User mentor = session("ROLE_MENTOR");
        User deactivated = session("ROLE_MENTOR");
        User leader = session("ROLE_USER");
        long team = team(leader.id());
        long category = category();
        LocalDate today = LocalDate.now(DeadlinePolicy.ALMATY);

        long overdueActive = project(team, category, leader.id(), "IN_PROGRESS", mentor.id(), today.minusDays(2), true, 1);
        project(team, category, leader.id(), "APPROVED", mentor.id(), today.plusDays(10), false, 1);
        long submitted = project(team, category, leader.id(), "SUBMITTED", mentor.id(), today.plusDays(10), false, 1);
        project(team, category, leader.id(), "REVIEW", mentor.id(), today.plusDays(10), false, 1);
        long completed = project(team, category, leader.id(), "COMPLETED", mentor.id(), today.minusDays(30), false, 1);
        long deleted = project(team, category, leader.id(), "IN_PROGRESS", mentor.id(), today.minusDays(1), true, 1);
        project(team, category, leader.id(), "IN_PROGRESS", deactivated.id(), today.plusDays(5), false, 1);
        tx.executeWithoutResult(s -> {
            jdbc.update(
                "update cf_project set deleted_at = now(), deleted_by_user_id = ?, deletion_reason = 'test' where id = ?",
                leader.id(),
                deleted
            );
            jdbc.update("update jhi_user set activated = false where id = ?", deactivated.id());
        });

        Instant submittedAt = Instant.now().minus(30, ChronoUnit.HOURS);
        history(submitted, "SUBMITTED", leader.id(), submittedAt);
        history(submitted, "APPROVED", mentor.id(), submittedAt.plus(6, ChronoUnit.HOURS));
        history(overdueActive, "FINAL_SUBMITTED", leader.id(), submittedAt);
        history(overdueActive, "RETURNED", mentor.id(), submittedAt.plus(2, ChronoUnit.HOURS));
        // events of the deleted project must not count
        history(deleted, "SUBMITTED", leader.id(), submittedAt);
        history(deleted, "APPROVED", mentor.id(), submittedAt.plus(40, ChronoUnit.HOURS));
        tx.executeWithoutResult(s ->
            jdbc.update(
                "insert into cf_evaluation(project_id, mentor_id, idea_score, implementation_score, task_score, technical_score, " +
                    "presentation_score, total_score, feedback, created_by_user_id, updated_by_user_id) values (?, ?, 15, 30, 10, 10, 5, 70, 'ok', ?, ?)",
                completed,
                mentor.id(),
                mentor.id(),
                mentor.id()
            )
        );

        JsonNode body = read(admin);
        JsonNode row = mentorRow(body, mentor.id());
        assertThat(row.path("assignedCount").asInt()).isEqualTo(5);
        assertThat(row.path("activeCount").asInt()).isEqualTo(2);
        assertThat(row.path("pendingReviewCount").asInt()).isEqualTo(2);
        assertThat(row.path("completedCount").asInt()).isEqualTo(1);
        assertThat(row.path("overdueCount").asInt()).isEqualTo(1);
        assertThat(row.path("problemCount").asInt()).isEqualTo(1);
        assertThat(row.path("initialReview").path("sampleCount").asInt()).isEqualTo(1);
        assertThat(row.path("initialReview").path("medianHours").asDouble()).isEqualTo(6.0);
        assertThat(row.path("initialReview").path("averageHours").asDouble()).isEqualTo(6.0);
        assertThat(row.path("finalReview").path("medianHours").asDouble()).isEqualTo(2.0);
        assertThat(row.path("calibration").path("evaluatedCount").asInt()).isEqualTo(1);
        assertThat(row.path("calibration").path("sufficientSample").asBoolean()).isFalse();
        assertThat(row.path("calibration").path("averageTotalScore").asDouble()).isEqualTo(70.0);
        assertThat(row.path("calibration").path("ideaPercent").asDouble()).isEqualTo(100.0);
        assertThat(row.path("calibration").path("taskPercent").asDouble()).isEqualTo(50.0);

        assertThat(mentorRow(body, deactivated.id()).isMissingNode()).isTrue();
        assertThat(mentorRow(body, admin.id()).isMissingNode()).isTrue();

        JsonNode categoryRow = null;
        for (JsonNode candidate : body.path("categories")) {
            if (candidate.path("categoryId").asLong() == category) categoryRow = candidate;
        }
        assertThat(categoryRow).isNotNull();
        // live projects of the category: IN_PROGRESS, APPROVED, SUBMITTED, REVIEW, COMPLETED, IN_PROGRESS(deactivated mentor)
        assertThat(categoryRow.path("submittedCount").asInt()).isEqualTo(6);
        assertThat(categoryRow.path("inProgressCount").asInt()).isEqualTo(3);
        assertThat(categoryRow.path("completedCount").asInt()).isEqualTo(1);
    }

    private JsonNode read(User admin) throws Exception {
        var response = mvc.perform(get(URL).header("Authorization", admin.bearer())).andReturn().getResponse();
        assertThat(response.getStatus()).isEqualTo(200);
        return json.readTree(response.getContentAsString());
    }

    private static JsonNode mentorRow(JsonNode body, long userId) {
        for (JsonNode row : body.path("mentors")) {
            if (row.path("userId").asLong() == userId) return row;
        }
        return missing();
    }

    private static JsonNode missing() {
        return tools.jackson.databind.node.MissingNode.getInstance();
    }

    private void history(long projectId, String event, long actorId, Instant at) {
        tx.executeWithoutResult(s ->
            jdbc.update(
                "insert into cf_project_history(project_id, event_type, actor_id, occurred_at, created_by_user_id, updated_by_user_id) values (?, ?, ?, ?, ?, ?)",
                projectId,
                event,
                actorId,
                Timestamp.from(at),
                actorId,
                actorId
            )
        );
    }

    private long category() {
        return tx.execute(s ->
            jdbc.queryForObject(
                "insert into cf_category(name_kk, name_ru, name_en, active) values (?, ?, ?, true) returning id",
                Long.class,
                "Adm-" + UUID.randomUUID(),
                "Адм-" + UUID.randomUUID(),
                "Adm-" + UUID.randomUUID()
            )
        );
    }

    private long team(long leaderId) {
        return tx.execute(s -> {
            long teamId = jdbc.queryForObject(
                "insert into cf_team(name, description, created_by_user_id, updated_by_user_id) values (?, 'Admin analytics team', ?, ?) returning id",
                Long.class,
                "Team " + UUID.randomUUID(),
                leaderId,
                leaderId
            );
            jdbc.update("insert into cf_team_member(team_id, user_id, role, joined_at) values (?, ?, 'LEADER', now())", teamId, leaderId);
            return teamId;
        });
    }

    private long project(
        long teamId,
        long categoryId,
        long creatorId,
        String status,
        long mentorId,
        LocalDate deadline,
        boolean problem,
        int submissions
    ) {
        return tx.execute(s ->
            jdbc.queryForObject(
                "insert into cf_project(team_id, category_id, mentor_id, title, description, status, start_date, deadline, " +
                    "submission_number, problem_flag, problem_reason, problem_by_user_id, problem_at, created_by_user_id, updated_by_user_id) " +
                    "values (?, ?, ?, ?, 'Desc', ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) returning id",
                Long.class,
                teamId,
                categoryId,
                mentorId,
                "Project " + UUID.randomUUID(),
                status,
                deadline.minusDays(60),
                deadline,
                submissions,
                problem,
                problem ? "Problem" : null,
                problem ? creatorId : null,
                problem ? Timestamp.from(Instant.now()) : null,
                creatorId,
                creatorId
            )
        );
    }

    private User session(String authority) throws Exception {
        String email = "admin-analytics-" + UUID.randomUUID() + "@campusflow.local";
        long createdUserId = tx.execute(s -> {
            long id = jdbc.queryForObject(
                "insert into jhi_user(id, login, password_hash, first_name, last_name, email, activated, lang_key, created_by) " +
                    "values (nextval('sequence_generator'), ?, ?, 'Admin', 'Analytics', ?, true, 'en', 'system') returning id",
                Long.class,
                "aa-" + UUID.randomUUID(),
                passwords.encode(PASSWORD),
                email
            );
            jdbc.update("insert into jhi_user_authority(user_id, authority_name) values (?, ?)", id, authority);
            return id;
        });
        var res = mvc
            .perform(
                post("/api/auth/login")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(json.writeValueAsString(Map.of("email", email, "password", PASSWORD)))
            )
            .andReturn()
            .getResponse();
        assertThat(res.getStatus()).isEqualTo(200);
        JsonNode body = json.readTree(res.getContentAsString());
        return new User(createdUserId, body.path("token").asString());
    }

    private record User(long id, String token) {
        String bearer() {
            return "Bearer " + token;
        }
    }
}
