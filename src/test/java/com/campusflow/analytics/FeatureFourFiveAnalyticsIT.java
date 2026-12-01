package com.campusflow.analytics;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.campusflow.IntegrationTest;
import com.campusflow.shared.DeadlinePolicy;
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
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@IntegrationTest
@AutoConfigureMockMvc(print = MockMvcPrint.NONE, printOnlyOnFailure = false)
class FeatureFourFiveAnalyticsIT {

    private static final String PASSWORD = "cf-feat45-password";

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
    void mentorRubricEvaluationsEnforcesRoleIsolatesMentorAndSupportsCategoryFilter() throws Exception {
        User mentor = session("ROLE_MENTOR", "Mentor", "One");
        User otherMentor = session("ROLE_MENTOR", "Mentor", "Two");
        User admin = session("ROLE_ADMIN", "Admin", "User");
        User leader = session("ROLE_USER", "Leader", "One");

        assertThat(
            mvc
                .perform(get("/api/mentor/analytics/evaluations").header("Authorization", leader.bearer()))
                .andReturn()
                .getResponse()
                .getStatus()
        ).isEqualTo(403);
        assertThat(
            mvc
                .perform(get("/api/mentor/analytics/evaluations").header("Authorization", admin.bearer()))
                .andReturn()
                .getResponse()
                .getStatus()
        ).isEqualTo(403);

        // Empty state when evaluatedCount = 0
        var emptyRes = mvc
            .perform(get("/api/mentor/analytics/evaluations").header("Authorization", mentor.bearer()))
            .andReturn()
            .getResponse();
        assertThat(emptyRes.getStatus()).isEqualTo(200);
        JsonNode emptyBody = json.readTree(emptyRes.getContentAsString());
        assertThat(emptyBody.path("evaluatedCount").asInt()).isZero();
        assertThat(emptyBody.path("lowestCriterion").isMissingNode() || emptyBody.path("lowestCriterion").isNull()).isTrue();
        assertThat(emptyBody.path("criteria").size()).isEqualTo(5);

        long cat1 = category("Ғылым", "Наука", "Science");
        long cat2 = category("АТ", "ИТ", "IT");
        long teamId = team(leader.id());

        long p1 = project(teamId, cat1, leader.id(), "COMPLETED", mentor.id(), "Project A");
        long p2 = project(teamId, cat2, leader.id(), "COMPLETED", mentor.id(), "Project B");
        long deletedProject = project(teamId, cat1, leader.id(), "COMPLETED", mentor.id(), "Deleted");
        long otherMentorProject = project(teamId, cat1, leader.id(), "COMPLETED", otherMentor.id(), "Other");

        evaluation(p1, mentor.id(), 13, 27, 18, 17, 14); // 89
        evaluation(p2, mentor.id(), 10, 20, 12, 12, 10); // 64
        evaluation(deletedProject, mentor.id(), 15, 30, 20, 20, 15);
        evaluation(otherMentorProject, otherMentor.id(), 15, 30, 20, 20, 15);

        tx.executeWithoutResult(s ->
            jdbc.update(
                "update cf_project set deleted_at = now(), deleted_by_user_id = ?, deletion_reason = 'test' where id = ?",
                leader.id(),
                deletedProject
            )
        );

        var allRes = mvc
            .perform(get("/api/mentor/analytics/evaluations").header("Authorization", mentor.bearer()))
            .andReturn()
            .getResponse();
        assertThat(allRes.getStatus()).isEqualTo(200);
        JsonNode allBody = json.readTree(allRes.getContentAsString());
        assertThat(allBody.path("evaluatedCount").asInt()).isEqualTo(2);
        assertThat(allBody.path("averageTotalScore").asDouble()).isEqualTo(76.5);
        assertThat(allBody.path("medianTotalScore").asDouble()).isEqualTo(76.5);
        assertThat(allBody.path("categoryBreakdown").size()).isEqualTo(2);

        var filteredRes = mvc
            .perform(get("/api/mentor/analytics/evaluations?categoryId=" + cat1).header("Authorization", mentor.bearer()))
            .andReturn()
            .getResponse();
        assertThat(filteredRes.getStatus()).isEqualTo(200);
        JsonNode filteredBody = json.readTree(filteredRes.getContentAsString());
        assertThat(filteredBody.path("evaluatedCount").asInt()).isEqualTo(1);
        assertThat(filteredBody.path("averageTotalScore").asDouble()).isEqualTo(89.0);
        assertThat(filteredBody.path("lowestCriterion").asString()).isEqualTo("TECHNICAL");
    }

    @Test
    void csvExportsEnforceRolesWriteUtf8BomLocalizeHeadersAndNeutralizeFormulas() throws Exception {
        User mentor = session("ROLE_MENTOR", "Aidar", "Mentor");
        User otherMentor = session("ROLE_MENTOR", "Other", "Mentor");
        User admin = session("ROLE_ADMIN", "Admin", "Boss");
        User leader = session("ROLE_USER", "Amina", "Leader");
        User member = session("ROLE_USER", "Dias", "Member");

        assertThat(
            mvc.perform(get("/api/mentor/exports/grades.csv").header("Authorization", admin.bearer())).andReturn().getResponse().getStatus()
        ).isEqualTo(403);
        assertThat(
            mvc
                .perform(get("/api/mentor/exports/grades.csv").header("Authorization", leader.bearer()))
                .andReturn()
                .getResponse()
                .getStatus()
        ).isEqualTo(403);
        assertThat(
            mvc.perform(get("/api/admin/exports/grades.csv").header("Authorization", mentor.bearer())).andReturn().getResponse().getStatus()
        ).isEqualTo(403);
        assertThat(
            mvc.perform(get("/api/admin/exports/grades.csv").header("Authorization", leader.bearer())).andReturn().getResponse().getStatus()
        ).isEqualTo(403);

        long catId = category("Инженерия", "Инженерия", "Engineering");
        long teamId = team(leader.id(), member.id());
        long p1 = project(teamId, catId, leader.id(), "COMPLETED", mentor.id(), "=CMD('evil')");
        addProjectMember(p1, member.id());
        evaluation(p1, mentor.id(), 13, 27, 18, 17, 14);
        long p2 = project(teamId, catId, leader.id(), "IN_PROGRESS", otherMentor.id(), "+SafeTitle");

        var mentorRes = mvc
            .perform(get("/api/mentor/exports/grades.csv?lang=kk").header("Authorization", mentor.bearer()))
            .andReturn()
            .getResponse();
        assertThat(mentorRes.getStatus()).isEqualTo(200);
        assertThat(mentorRes.getContentType()).startsWith("text/csv");

        byte[] bytes = mentorRes.getContentAsByteArray();
        assertThat(bytes[0]).isEqualTo((byte) 0xEF);
        assertThat(bytes[1]).isEqualTo((byte) 0xBB);
        assertThat(bytes[2]).isEqualTo((byte) 0xBF);

        String csvKk = new String(bytes, StandardCharsets.UTF_8);
        assertThat(csvKk).contains("Жоба ID,Атауы,Санат,Топ,Көшбасшы");
        assertThat(csvKk).contains("'=CMD('evil')");
        assertThat(csvKk).contains("89");
        assertThat(csvKk).doesNotContain("+SafeTitle");

        var adminRes = mvc
            .perform(
                get("/api/admin/exports/grades.csv?lang=ru&status=IN_PROGRESS&mentorId=" + otherMentor.id()).header(
                    "Authorization",
                    admin.bearer()
                )
            )
            .andReturn()
            .getResponse();
        assertThat(adminRes.getStatus()).isEqualTo(200);
        String csvRu = new String(adminRes.getContentAsByteArray(), StandardCharsets.UTF_8);
        assertThat(csvRu).contains("ID проекта,Название,Категория");
        assertThat(csvRu).contains("'+SafeTitle");
        assertThat(csvRu).doesNotContain("'=CMD('evil')");
    }

    @Test
    void defenseSheetEnforcesAccessControlAndAggregatesReviewAndCompletedStates() throws Exception {
        User mentor = session("ROLE_MENTOR", "Mentor", "Defense");
        User otherMentor = session("ROLE_MENTOR", "Other", "Defense");
        User admin = session("ROLE_ADMIN", "Admin", "Defense");
        User leader = session("ROLE_USER", "Leader", "Defense");
        User member = session("ROLE_USER", "Member", "Defense");
        User outsider = session("ROLE_USER", "Outsider", "Defense");

        long catId = category("АТ", "ИТ", "IT");
        long teamId = team(leader.id(), member.id());
        long projectId = project(teamId, catId, leader.id(), "REVIEW", mentor.id(), "Defense Project");
        addProjectMember(projectId, member.id());

        tx.executeWithoutResult(s -> {
            jdbc.update(
                "insert into cf_task(project_id, title, description, assignee_id, status, priority, deadline, created_by_user_id, updated_by_user_id) " +
                    "values (?, 'Task 1', 'Desc', ?, 'DONE', 'HIGH', ?, ?, ?)",
                projectId,
                member.id(),
                LocalDate.now(DeadlinePolicy.ALMATY).plusDays(2),
                leader.id(),
                leader.id()
            );
            jdbc.update(
                "insert into cf_milestone(project_id, title, description, deadline, status, completed_at, completed_by_user_id, created_by_user_id, updated_by_user_id) " +
                    "values (?, 'Milestone 1', 'Desc', ?, 'COMPLETED', now(), ?, ?, ?)",
                projectId,
                LocalDate.now(DeadlinePolicy.ALMATY).plusDays(5),
                leader.id(),
                leader.id(),
                leader.id()
            );
            jdbc.update(
                "insert into cf_file_attachment(project_id, uploaded_by_user_id, original_filename, storage_key, media_type, size_bytes, uploaded_at, created_by_user_id, updated_by_user_id) " +
                    "values (?, ?, 'slides.pdf', ?, 'application/pdf', 2048, now(), ?, ?)",
                projectId,
                leader.id(),
                "ds-" + UUID.randomUUID(),
                leader.id(),
                leader.id()
            );
        });

        // Outsider & otherMentor -> 404
        assertThat(
            mvc
                .perform(get("/api/projects/" + projectId + "/defense-sheet").header("Authorization", outsider.bearer()))
                .andReturn()
                .getResponse()
                .getStatus()
        ).isEqualTo(404);
        assertThat(
            mvc
                .perform(get("/api/projects/" + projectId + "/defense-sheet").header("Authorization", otherMentor.bearer()))
                .andReturn()
                .getResponse()
                .getStatus()
        ).isEqualTo(404);

        // Member, leader, assigned mentor, admin -> 200
        assertThat(
            mvc
                .perform(get("/api/projects/" + projectId + "/defense-sheet").header("Authorization", member.bearer()))
                .andReturn()
                .getResponse()
                .getStatus()
        ).isEqualTo(200);
        assertThat(
            mvc
                .perform(get("/api/projects/" + projectId + "/defense-sheet").header("Authorization", leader.bearer()))
                .andReturn()
                .getResponse()
                .getStatus()
        ).isEqualTo(200);
        assertThat(
            mvc
                .perform(get("/api/projects/" + projectId + "/defense-sheet").header("Authorization", admin.bearer()))
                .andReturn()
                .getResponse()
                .getStatus()
        ).isEqualTo(200);

        var reviewRes = mvc
            .perform(get("/api/projects/" + projectId + "/defense-sheet").header("Authorization", mentor.bearer()))
            .andReturn()
            .getResponse();
        assertThat(reviewRes.getStatus()).isEqualTo(200);
        JsonNode reviewBody = json.readTree(reviewRes.getContentAsString());
        assertThat(reviewBody.path("status").asString()).isEqualTo("REVIEW");
        assertThat(reviewBody.path("progressPercent").asInt()).isEqualTo(100);
        assertThat(reviewBody.path("members").size()).isEqualTo(2);
        assertThat(reviewBody.path("completedMilestones").size()).isEqualTo(1);
        assertThat(reviewBody.path("attachments").size()).isEqualTo(1);
        assertThat(reviewBody.path("evaluation").isMissingNode() || reviewBody.path("evaluation").isNull()).isTrue();

        // Complete project and add evaluation
        tx.executeWithoutResult(s -> {
            jdbc.update("update cf_project set status = 'COMPLETED' where id = ?", projectId);
            jdbc.update(
                "insert into cf_project_history(project_id, event_type, actor_id, previous_status, new_status, occurred_at, created_by_user_id, updated_by_user_id) " +
                    "values (?, 'COMPLETED', ?, 'REVIEW', 'COMPLETED', now(), ?, ?)",
                projectId,
                mentor.id(),
                mentor.id(),
                mentor.id()
            );
        });
        evaluation(projectId, mentor.id(), 14, 28, 19, 18, 15);

        var completedRes = mvc
            .perform(get("/api/projects/" + projectId + "/defense-sheet").header("Authorization", mentor.bearer()))
            .andReturn()
            .getResponse();
        assertThat(completedRes.getStatus()).isEqualTo(200);
        JsonNode completedBody = json.readTree(completedRes.getContentAsString());
        assertThat(completedBody.path("status").asString()).isEqualTo("COMPLETED");
        assertThat(completedBody.path("completedAt").asString()).isNotBlank();
        assertThat(completedBody.path("evaluation").path("totalScore").asInt()).isEqualTo(94);
    }

    private User session(String authority, String firstName, String lastName) throws Exception {
        String email = "feat45-" + UUID.randomUUID() + "@campusflow.local";
        long createdUserId = tx.execute(s -> {
            long id = jdbc.queryForObject(
                "insert into jhi_user(id, login, password_hash, first_name, last_name, email, activated, lang_key, created_by) " +
                    "values (nextval('sequence_generator'), ?, ?, ?, ?, ?, true, 'en', 'system') returning id",
                Long.class,
                "f45-" + UUID.randomUUID(),
                passwords.encode(PASSWORD),
                firstName,
                lastName,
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

    private long category(String kk, String ru, String en) {
        return tx.execute(s ->
            jdbc.queryForObject(
                "insert into cf_category(name_kk, name_ru, name_en, active) values (?, ?, ?, true) returning id",
                Long.class,
                kk + "-" + UUID.randomUUID(),
                ru + "-" + UUID.randomUUID(),
                en + "-" + UUID.randomUUID()
            )
        );
    }

    private long team(long leaderId, long... memberIds) {
        return tx.execute(s -> {
            long teamId = jdbc.queryForObject(
                "insert into cf_team(name, description, created_by_user_id, updated_by_user_id) values (?, 'Team', ?, ?) returning id",
                Long.class,
                "Team " + UUID.randomUUID(),
                leaderId,
                leaderId
            );
            jdbc.update("insert into cf_team_member(team_id, user_id, role, joined_at) values (?, ?, 'LEADER', now())", teamId, leaderId);
            for (long memberId : memberIds) {
                jdbc.update(
                    "insert into cf_team_member(team_id, user_id, role, joined_at) values (?, ?, 'MEMBER', now())",
                    teamId,
                    memberId
                );
            }
            return teamId;
        });
    }

    private long project(long teamId, long categoryId, long creatorId, String status, Long mentorId, String title) {
        LocalDate today = LocalDate.now(DeadlinePolicy.ALMATY);
        return tx.execute(s ->
            jdbc.queryForObject(
                "insert into cf_project(team_id, category_id, mentor_id, title, description, status, start_date, deadline, " +
                    "submission_number, problem_flag, created_by_user_id, updated_by_user_id) " +
                    "values (?, ?, ?, ?, 'Project description', ?, ?, ?, 0, false, ?, ?) returning id",
                Long.class,
                teamId,
                categoryId,
                mentorId,
                title,
                status,
                today.minusDays(5),
                today.plusDays(10),
                creatorId,
                creatorId
            )
        );
    }

    private void addProjectMember(long projectId, long userId) {
        tx.executeWithoutResult(s ->
            jdbc.update("insert into cf_project_member(project_id, user_id, joined_at) values (?, ?, now())", projectId, userId)
        );
    }

    private void evaluation(long projectId, long mentorId, int idea, int impl, int task, int tech, int pres) {
        int total = idea + impl + task + tech + pres;
        tx.executeWithoutResult(s ->
            jdbc.update(
                "insert into cf_evaluation(project_id, mentor_id, idea_score, implementation_score, task_score, technical_score, presentation_score, total_score, feedback, created_by_user_id, updated_by_user_id) " +
                    "values (?, ?, ?, ?, ?, ?, ?, ?, 'Solid defense', ?, ?)",
                projectId,
                mentorId,
                idea,
                impl,
                task,
                tech,
                pres,
                total,
                mentorId,
                mentorId
            )
        );
    }

    private record User(long id, String token) {
        String bearer() {
            return "Bearer " + token;
        }
    }
}
