package com.campusflow.analytics;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.campusflow.IntegrationTest;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** ANALYTICS-02: period slices, comparison, validation, exports and their access for department and mentor analytics. */
@IntegrationTest
@AutoConfigureMockMvc(print = MockMvcPrint.NONE, printOnlyOnFailure = false)
class AnalyticsPeriodExportIT {

    private static final String PASSWORD = "cf-analytics-period-password";
    private static final String ADMIN_URL = "/api/admin/analytics/mentors";
    // a period far in the past so that fixtures of other tests never fall into it
    private static final String FROM = "2020-09-01";
    private static final String TO = "2020-12-31";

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
    void departmentFiguresFollowTheSelectedPeriodAndCompareWithThePreviousOne() throws Exception {
        User admin = session("ROLE_ADMIN");
        User mentor = session("ROLE_MENTOR");
        User leader = session("ROLE_USER");
        long team = team(leader.id());
        long category = category();

        // in the period by planned span
        long inside = project(team, category, leader.id(), "IN_PROGRESS", mentor.id(), LocalDate.of(2020, 10, 1), LocalDate.of(2021, 3, 1));
        // span ends before the period, but it was completed inside it
        long completedInside = project(
            team,
            category,
            leader.id(),
            "COMPLETED",
            mentor.id(),
            LocalDate.of(2020, 2, 1),
            LocalDate.of(2020, 6, 1)
        );
        history(completedInside, "FINAL_SUBMITTED", leader.id(), instant("2020-11-10T05:00:00Z"));
        history(completedInside, "COMPLETED", mentor.id(), instant("2020-11-10T09:00:00Z"));
        // overlaps the period but completed after it: assigned, not completed in the period
        long completedLater = project(
            team,
            category,
            leader.id(),
            "COMPLETED",
            mentor.id(),
            LocalDate.of(2020, 12, 1),
            LocalDate.of(2021, 5, 1)
        );
        history(completedLater, "COMPLETED", mentor.id(), instant("2021-04-01T09:00:00Z"));
        // outside the period entirely
        project(team, category, leader.id(), "IN_PROGRESS", mentor.id(), LocalDate.of(2022, 1, 1), LocalDate.of(2022, 6, 1));
        // initial review decided inside the period (10h) and one decided outside (50h)
        long reviewedInside = project(
            team,
            category,
            leader.id(),
            "APPROVED",
            mentor.id(),
            LocalDate.of(2020, 9, 15),
            LocalDate.of(2020, 12, 15)
        );
        history(reviewedInside, "SUBMITTED", leader.id(), instant("2020-09-20T05:00:00Z"));
        history(reviewedInside, "APPROVED", mentor.id(), instant("2020-09-20T15:00:00Z"));
        long reviewedOutside = project(
            team,
            category,
            leader.id(),
            "APPROVED",
            mentor.id(),
            LocalDate.of(2020, 9, 15),
            LocalDate.of(2020, 12, 15)
        );
        history(reviewedOutside, "SUBMITTED", leader.id(), instant("2021-03-01T00:00:00Z"));
        history(reviewedOutside, "APPROVED", mentor.id(), instant("2021-03-03T02:00:00Z"));
        evaluation(completedInside, mentor.id(), 90, instant("2020-11-12T09:00:00Z"));
        evaluation(completedLater, mentor.id(), 50, instant("2021-04-02T09:00:00Z"));

        JsonNode all = read(ADMIN_URL, admin);
        assertThat(all.has("period")).isFalse();
        assertThat(all.has("comparison")).isFalse();
        JsonNode allRow = mentorRow(all, mentor.id());
        assertThat(allRow.path("assignedCount").asInt()).isEqualTo(6);
        assertThat(allRow.path("completedCount").asInt()).isEqualTo(2);

        JsonNode sliced = read(ADMIN_URL + "?from=" + FROM + "&to=" + TO, admin);
        assertThat(sliced.path("period").path("from").asString()).isEqualTo(FROM);
        assertThat(sliced.path("period").path("to").asString()).isEqualTo(TO);
        JsonNode row = mentorRow(sliced, mentor.id());
        // inside, completedInside, completedLater, reviewedInside, reviewedOutside
        assertThat(row.path("assignedCount").asInt()).isEqualTo(5);
        assertThat(row.path("completedCount").asInt()).isEqualTo(1);
        assertThat(row.path("initialReview").path("sampleCount").asInt()).isEqualTo(1);
        assertThat(row.path("initialReview").path("medianHours").asDouble()).isEqualTo(10.0);
        assertThat(row.path("calibration").path("evaluatedCount").asInt()).isEqualTo(1);
        assertThat(row.path("calibration").path("averageTotalScore").asDouble()).isEqualTo(90.0);

        JsonNode comparison = sliced.path("comparison");
        // previous period of equal length ends the day before FROM
        assertThat(comparison.path("previousPeriod").path("to").asString()).isEqualTo("2020-08-31");
        assertThat(comparison.path("metrics")).isNotEmpty();
        JsonNode completedMetric = metric(comparison, "completedProjects");
        assertThat(completedMetric.path("current").asDouble()).isGreaterThanOrEqualTo(1.0);
        assertThat(completedMetric.has("delta")).isTrue();
    }

    @Test
    void invalidPeriodsAreRejectedWith400() throws Exception {
        User admin = session("ROLE_ADMIN");
        User mentor = session("ROLE_MENTOR");
        for (String query : new String[] {
            "?from=2021-01-02&to=2021-01-01",
            "?from=2021-01-01",
            "?to=2021-01-01",
            "?from=2020-01-01&to=2025-01-01",
            "?from=not-a-date&to=2021-01-01",
        }) {
            assertThat(status(ADMIN_URL + query, admin))
                .as(query)
                .isEqualTo(400);
            assertThat(status(ADMIN_URL + ".csv" + query, admin))
                .as(query)
                .isEqualTo(400);
            assertThat(status(ADMIN_URL + ".pdf" + query, admin))
                .as(query)
                .isEqualTo(400);
            assertThat(status("/api/mentor/analytics/overview" + query, mentor))
                .as(query)
                .isEqualTo(400);
            assertThat(status("/api/mentor/analytics/velocity" + query, mentor))
                .as(query)
                .isEqualTo(400);
            assertThat(status("/api/mentor/analytics/evaluations" + query, mentor))
                .as(query)
                .isEqualTo(400);
            assertThat(status("/api/mentor/exports/analytics.csv" + query, mentor))
                .as(query)
                .isEqualTo(400);
        }
        // exactly five years is accepted
        assertThat(status(ADMIN_URL + "?from=2020-01-01&to=2024-12-31", admin)).isEqualTo(200);
    }

    @Test
    void departmentExportsAreOpenToAdminAndHeadOnlyAndHonourPeriodAndLanguage() throws Exception {
        User admin = session("ROLE_ADMIN");
        User mentor = session("ROLE_MENTOR");
        User student = session("ROLE_USER");
        User head = session("ROLE_HEAD");
        for (String path : new String[] { ADMIN_URL + ".csv", ADMIN_URL + ".pdf" }) {
            assertThat(mvc.perform(get(path)).andReturn().getResponse().getStatus())
                .as(path)
                .isEqualTo(401);
            assertThat(status(path, student)).as(path).isEqualTo(403);
            assertThat(status(path, mentor)).as(path).isEqualTo(403);
            assertThat(status(path, admin)).as(path).isEqualTo(200);
            assertThat(status(path, head))
                .as(path + " head")
                .isEqualTo(200);
        }

        MockHttpServletResponse csv = response(ADMIN_URL + ".csv?from=" + FROM + "&to=" + TO + "&lang=kk", admin);
        assertThat(csv.getContentType()).startsWith("text/csv");
        assertThat(csv.getHeader("Content-Disposition")).contains("department-analytics-" + FROM + "_" + TO + ".csv");
        String csvText = csv.getContentAsString(StandardCharsets.UTF_8);
        assertThat(csvText).startsWith("﻿");
        assertThat(csvText)
            .contains("Кафедра аналитикасы")
            .contains("Кезең: " + FROM + " - " + TO);
        assertThat(csvText.lines().anyMatch(line -> line.contains(";"))).isTrue();

        MockHttpServletResponse pdf = response(ADMIN_URL + ".pdf?from=" + FROM + "&to=" + TO + "&lang=ru", admin);
        assertThat(pdf.getContentType()).isEqualTo("application/pdf");
        assertThat(pdf.getHeader("Content-Disposition")).contains("department-analytics-" + FROM + "_" + TO + ".pdf");
        assertThat(new String(pdf.getContentAsByteArray(), 0, 5, StandardCharsets.US_ASCII)).isEqualTo("%PDF-");

        assertThat(status(ADMIN_URL + ".csv?lang=de", admin)).isEqualTo(400);
        assertThat(response(ADMIN_URL + ".csv", admin).getHeader("Content-Disposition")).contains("department-analytics.csv");
    }

    @Test
    void mentorAnalyticsAreSlicedByPeriodAndExportedAsCsv() throws Exception {
        User admin = session("ROLE_ADMIN");
        User mentor = session("ROLE_MENTOR");
        User other = session("ROLE_MENTOR");
        User leader = session("ROLE_USER");
        long team = team(leader.id());
        long category = category();

        long inside = project(team, category, leader.id(), "IN_PROGRESS", mentor.id(), LocalDate.of(2020, 10, 1), LocalDate.of(2021, 3, 1));
        project(team, category, leader.id(), "IN_PROGRESS", mentor.id(), LocalDate.of(2022, 1, 1), LocalDate.of(2022, 6, 1));
        project(team, category, leader.id(), "IN_PROGRESS", other.id(), LocalDate.of(2020, 10, 1), LocalDate.of(2021, 3, 1));
        long beforePeriod = project(
            team,
            category,
            leader.id(),
            "COMPLETED",
            mentor.id(),
            LocalDate.of(2020, 3, 1),
            LocalDate.of(2020, 8, 1)
        );
        history(inside, "APPROVED", mentor.id(), instant("2020-10-05T05:00:00Z"));
        history(inside, "REJECTED", mentor.id(), instant("2020-10-06T05:00:00Z"));
        history(beforePeriod, "APPROVED", mentor.id(), instant("2020-04-05T05:00:00Z"));
        evaluation(inside, mentor.id(), 80, instant("2020-11-01T05:00:00Z"));
        evaluation(beforePeriod, mentor.id(), 60, instant("2020-06-01T05:00:00Z"));
        tx.executeWithoutResult(s ->
            jdbc.update(
                "insert into cf_task(project_id, title, description, assignee_id, status, priority, deadline, created_at, created_by_user_id, updated_by_user_id) " +
                    "values (?, 'T', 'D', ?, 'TODO', 'LOW', ?, ?, ?, ?)",
                inside,
                leader.id(),
                LocalDate.of(2021, 1, 1),
                Timestamp.from(instant("2020-10-20T05:00:00Z")),
                leader.id(),
                leader.id()
            )
        );

        String query = "?from=" + FROM + "&to=" + TO;
        JsonNode all = read("/api/mentor/analytics/overview", mentor);
        assertThat(all.has("comparison")).isFalse();
        assertThat(all.path("totalProjects").asInt()).isEqualTo(3);

        JsonNode overview = read("/api/mentor/analytics/overview" + query, mentor);
        assertThat(overview.path("totalProjects").asInt()).isEqualTo(1);
        assertThat(overview.path("period").path("from").asString()).isEqualTo(FROM);
        assertThat(metric(overview.path("comparison"), "totalProjects").path("previous").asDouble()).isEqualTo(1.0);

        JsonNode velocity = read("/api/mentor/analytics/velocity" + query, mentor);
        assertThat(velocity.path("stageFunnel").path("IN_PROGRESS").asInt()).isEqualTo(1);
        assertThat(velocity.path("stageFunnel").path("COMPLETED").asInt()).isZero();
        assertThat(velocity.path("initialRejectionRate").asDouble()).isEqualTo(0.5);
        // 2020-09-01 is a Tuesday: weeks starting 2020-08-31 .. 2020-12-28
        assertThat(velocity.path("weeklyVelocity")).hasSize(18);
        assertThat(velocity.path("weeklyVelocity").get(0).path("weekStart").asString()).isEqualTo("2020-08-31");
        int created = 0;
        for (JsonNode point : velocity.path("weeklyVelocity")) created += point.path("tasksCreated").asInt();
        assertThat(created).isEqualTo(1);
        assertThat(metric(velocity.path("comparison"), "tasksCreated").path("current").asDouble()).isEqualTo(1.0);

        JsonNode evaluations = read("/api/mentor/analytics/evaluations" + query, mentor);
        assertThat(evaluations.path("evaluatedCount").asInt()).isEqualTo(1);
        assertThat(evaluations.path("averageTotalScore").asDouble()).isEqualTo(80.0);
        assertThat(metric(evaluations.path("comparison"), "evaluatedCount").path("previous").asDouble()).isEqualTo(1.0);
        assertThat(read("/api/mentor/analytics/evaluations", mentor).path("evaluatedCount").asInt()).isEqualTo(2);

        MockHttpServletResponse csv = response("/api/mentor/exports/analytics.csv" + query + "&lang=ru", mentor);
        assertThat(csv.getHeader("Content-Disposition")).contains("mentor-analytics-" + FROM + "_" + TO + ".csv");
        String csvText = csv.getContentAsString(StandardCharsets.UTF_8);
        assertThat(csvText)
            .startsWith("﻿")
            .contains("Аналитика наставника")
            .contains("Период: " + FROM + " - " + TO);
        assertThat(csvText).contains("Всего проектов;1");
        // a mentor's export is for mentors only
        assertThat(status("/api/mentor/exports/analytics.csv", admin)).isEqualTo(403);
        assertThat(status("/api/mentor/exports/analytics.csv", leader)).isEqualTo(403);
    }

    // ---- helpers -----------------------------------------------------------------------------------------------

    private static Instant instant(String value) {
        return Instant.parse(value);
    }

    private JsonNode read(String url, User user) throws Exception {
        MockHttpServletResponse response = response(url, user);
        assertThat(response.getStatus()).as(url).isEqualTo(200);
        return json.readTree(response.getContentAsString());
    }

    private MockHttpServletResponse response(String url, User user) throws Exception {
        return mvc.perform(get(url).header("Authorization", user.bearer())).andReturn().getResponse();
    }

    private int status(String url, User user) throws Exception {
        return response(url, user).getStatus();
    }

    private static JsonNode metric(JsonNode comparison, String key) {
        for (JsonNode metric : comparison.path("metrics")) {
            if (key.equals(metric.path("key").asString())) return metric;
        }
        return tools.jackson.databind.node.MissingNode.getInstance();
    }

    private static JsonNode mentorRow(JsonNode body, long userId) {
        for (JsonNode row : body.path("mentors")) {
            if (row.path("userId").asLong() == userId) return row;
        }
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

    private void evaluation(long projectId, long mentorId, int total, Instant createdAt) {
        // total is split so that the table CHECK constraints hold: idea<=15, implementation<=30, task<=20, technical<=20, presentation<=15
        int idea = Math.min(15, total);
        int rest = total - idea;
        int implementation = Math.min(30, rest);
        rest -= implementation;
        int task = Math.min(20, rest);
        rest -= task;
        int technical = Math.min(20, rest);
        rest -= technical;
        int presentation = rest;
        tx.executeWithoutResult(s ->
            jdbc.update(
                "insert into cf_evaluation(project_id, mentor_id, idea_score, implementation_score, task_score, technical_score, presentation_score, " +
                    "total_score, feedback, created_at, updated_at, created_by_user_id, updated_by_user_id) values (?, ?, ?, ?, ?, ?, ?, ?, 'ok', ?, ?, ?, ?)",
                projectId,
                mentorId,
                idea,
                implementation,
                task,
                technical,
                presentation,
                total,
                Timestamp.from(createdAt),
                Timestamp.from(createdAt),
                mentorId,
                mentorId
            )
        );
    }

    private long category() {
        return tx.execute(s ->
            jdbc.queryForObject(
                "insert into cf_category(name_kk, name_ru, name_en, active) values (?, ?, ?, true) returning id",
                Long.class,
                "Per-" + UUID.randomUUID(),
                "Пер-" + UUID.randomUUID(),
                "Per-" + UUID.randomUUID()
            )
        );
    }

    private long team(long leaderId) {
        return tx.execute(s -> {
            long teamId = jdbc.queryForObject(
                "insert into cf_team(name, description, created_by_user_id, updated_by_user_id) values (?, 'Period analytics team', ?, ?) returning id",
                Long.class,
                "Team " + UUID.randomUUID(),
                leaderId,
                leaderId
            );
            jdbc.update("insert into cf_team_member(team_id, user_id, role, joined_at) values (?, ?, 'LEADER', now())", teamId, leaderId);
            return teamId;
        });
    }

    private long project(long teamId, long categoryId, long creatorId, String status, long mentorId, LocalDate start, LocalDate deadline) {
        return tx.execute(s ->
            jdbc.queryForObject(
                "insert into cf_project(team_id, category_id, mentor_id, title, description, status, start_date, deadline, " +
                    "submission_number, problem_flag, created_by_user_id, updated_by_user_id) " +
                    "values (?, ?, ?, ?, 'Desc', ?, ?, ?, 1, false, ?, ?) returning id",
                Long.class,
                teamId,
                categoryId,
                mentorId,
                "Project " + UUID.randomUUID(),
                status,
                start,
                deadline,
                creatorId,
                creatorId
            )
        );
    }

    private User session(String authority) throws Exception {
        String email = "analytics-period-" + UUID.randomUUID() + "@campusflow.local";
        long createdUserId = tx.execute(s -> {
            long id = jdbc.queryForObject(
                "insert into jhi_user(id, login, password_hash, first_name, last_name, email, activated, lang_key, created_by) " +
                    "values (nextval('sequence_generator'), ?, ?, 'Period', 'Analytics', ?, true, 'en', 'system') returning id",
                Long.class,
                "ap-" + UUID.randomUUID(),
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
