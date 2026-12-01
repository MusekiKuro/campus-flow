package com.campusflow.analytics;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.campusflow.IntegrationTest;
import com.campusflow.shared.DeadlinePolicy;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.List;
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
class MentorAnalyticsIT {

    private static final String PASSWORD = "cf-analytics-password";
    private static final ZoneId ALMATY = DeadlinePolicy.ALMATY;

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
    void overviewEnforcesMentorRoleAndIsolatesOtherMentorsDeletedTasksAndClosedTeams() throws Exception {
        User mentor = session("ROLE_MENTOR");
        User otherMentor = session("ROLE_MENTOR");
        User admin = session("ROLE_ADMIN");
        User leader = session("ROLE_USER");
        User member = session("ROLE_USER");

        assertThat(
            mvc
                .perform(get("/api/mentor/analytics/overview").header("Authorization", leader.bearer()))
                .andReturn()
                .getResponse()
                .getStatus()
        ).isEqualTo(403);
        assertThat(
            mvc.perform(get("/api/mentor/analytics/overview").header("Authorization", admin.bearer())).andReturn().getResponse().getStatus()
        ).isEqualTo(403);

        LocalDate today = LocalDate.now(ALMATY);
        long openTeam = team(leader.id(), member.id());
        long closedTeam = team(leader.id(), member.id());

        long atRiskProject = project(openTeam, leader.id(), "IN_PROGRESS", mentor.id(), today.plusDays(3), true);
        addProjectMember(atRiskProject, member.id());
        long doneTask = task(atRiskProject, leader.id(), member.id(), "DONE", today.plusDays(1));
        long overdueTask = task(atRiskProject, leader.id(), member.id(), "TODO", today.minusDays(2));
        long stuckReviewTask = task(atRiskProject, leader.id(), member.id(), "REVIEW", today.plusDays(2));
        long deletedTask = task(atRiskProject, leader.id(), member.id(), "TODO", today.minusDays(5));

        Instant tenDaysAgo = Instant.now().minus(10, ChronoUnit.DAYS);
        Instant eightDaysAgo = Instant.now().minus(8, ChronoUnit.DAYS);
        tx.executeWithoutResult(s -> {
            jdbc.update("update cf_task set deleted_at = now(), deleted_by_user_id = ? where id = ?", leader.id(), deletedTask);
            jdbc.update("update cf_task set updated_at = ? where id = ?", Timestamp.from(eightDaysAgo), stuckReviewTask);
            jdbc.update(
                "insert into cf_task_history(task_id, event_type, actor_id, previous_status, new_status, occurred_at, created_by_user_id, updated_by_user_id) " +
                    "values (?, 'STATUS_CHANGED', ?, 'IN_PROGRESS', 'REVIEW', ?, ?, ?)",
                stuckReviewTask,
                member.id(),
                Timestamp.from(eightDaysAgo),
                member.id(),
                member.id()
            );
            jdbc.update(
                "insert into cf_task_history(task_id, event_type, actor_id, previous_status, new_status, occurred_at, created_by_user_id, updated_by_user_id) " +
                    "values (?, 'STATUS_CHANGED', ?, 'IN_PROGRESS', 'DONE', ?, ?, ?)",
                doneTask,
                member.id(),
                Timestamp.from(tenDaysAgo),
                member.id(),
                member.id()
            );
            jdbc.update(
                "insert into cf_milestone(project_id, title, description, deadline, status, completed_at, completed_by_user_id, created_by_user_id, updated_by_user_id) " +
                    "values (?, 'M1', 'Desc', ?, 'COMPLETED', ?, ?, ?, ?)",
                atRiskProject,
                today.plusDays(1),
                Timestamp.from(tenDaysAgo),
                leader.id(),
                leader.id(),
                leader.id()
            );
        });

        // Other mentor's project, soft-deleted project, and closed team project must all be excluded
        // (a closed team may only own COMPLETED projects — DB invariant — so that project is completed)
        project(openTeam, leader.id(), "IN_PROGRESS", otherMentor.id(), today.minusDays(1), true);
        long deletedProject = project(openTeam, leader.id(), "IN_PROGRESS", mentor.id(), today.minusDays(1), true);
        long closedTeamProject = project(closedTeam, leader.id(), "COMPLETED", mentor.id(), today.minusDays(1), true);
        tx.executeWithoutResult(s -> {
            jdbc.update(
                "update cf_project set deleted_at = now(), deleted_by_user_id = ?, deletion_reason = 'test' where id = ?",
                leader.id(),
                deletedProject
            );
            // A closed team must have no active memberships (DB invariant), so members leave first.
            jdbc.update(
                "update cf_team_member set left_at = now(), left_by_user_id = ? where team_id = ? and left_at is null",
                leader.id(),
                closedTeam
            );
            jdbc.update(
                "update cf_team set closed_at = now(), closed_by_user_id = ?, closure_reason = 'closed' where id = ?",
                leader.id(),
                closedTeam
            );
        });

        var res = mvc.perform(get("/api/mentor/analytics/overview").header("Authorization", mentor.bearer())).andReturn().getResponse();
        assertThat(res.getStatus()).isEqualTo(200);
        JsonNode body = json.readTree(res.getContentAsString());

        assertThat(body.path("totalProjects").asLong()).isEqualTo(1);
        assertThat(body.path("activeProjects").asLong()).isEqualTo(1);
        assertThat(body.path("atRiskProjects").asLong()).isEqualTo(1);
        assertThat(body.path("inactiveTeams").asLong()).isEqualTo(1);
        assertThat(body.path("reviewBottlenecks").asLong()).isEqualTo(1);
        assertThat(body.path("problemProjects").asLong()).isEqualTo(1);

        JsonNode proj = body.path("projects").get(0);
        assertThat(proj.path("projectId").asLong()).isEqualTo(atRiskProject);
        assertThat(proj.path("progressPercent").asInt()).isEqualTo(33); // 1 of 3 non-deleted tasks is DONE
        assertThat(proj.path("overdueTaskCount").asInt()).isEqualTo(1); // deleted overdue task excluded
        assertThat(proj.path("uncheckedMilestoneCount").asInt()).isEqualTo(1);
        List<String> reasons = new java.util.ArrayList<>();
        proj.path("riskReasons").forEach(n -> reasons.add(n.asString()));
        assertThat(reasons).containsExactlyInAnyOrder("PROBLEM_FLAG", "DEADLINE_AT_RISK", "INACTIVE_TEAM", "BOTTLENECK_REVIEW");
    }

    @Test
    void contributionsEnforcesAccessControlAndIncludesSnapshotMembersForCompletedProjects() throws Exception {
        User mentor = session("ROLE_MENTOR");
        User otherMentor = session("ROLE_MENTOR");
        User admin = session("ROLE_ADMIN");
        User leader = session("ROLE_USER");
        User member1 = session("ROLE_USER");
        User member2 = session("ROLE_USER");
        User outsider = session("ROLE_USER");

        long teamId = team(leader.id(), member1.id(), member2.id());
        LocalDate today = LocalDate.now(ALMATY);
        long projectId = project(teamId, leader.id(), "IN_PROGRESS", mentor.id(), today.plusDays(14), false);
        addProjectMember(projectId, member1.id());
        addProjectMember(projectId, member2.id());

        // Access matrix checks
        assertThat(
            mvc
                .perform(get("/api/projects/" + projectId + "/analytics/contributions").header("Authorization", member1.bearer()))
                .andReturn()
                .getResponse()
                .getStatus()
        ).isEqualTo(403);
        assertThat(
            mvc
                .perform(get("/api/projects/" + projectId + "/analytics/contributions").header("Authorization", outsider.bearer()))
                .andReturn()
                .getResponse()
                .getStatus()
        ).isEqualTo(404);
        assertThat(
            mvc
                .perform(get("/api/projects/" + projectId + "/analytics/contributions").header("Authorization", otherMentor.bearer()))
                .andReturn()
                .getResponse()
                .getStatus()
        ).isEqualTo(404);
        assertThat(
            mvc
                .perform(get("/api/projects/" + projectId + "/analytics/contributions").header("Authorization", leader.bearer()))
                .andReturn()
                .getResponse()
                .getStatus()
        ).isEqualTo(200);
        assertThat(
            mvc
                .perform(get("/api/projects/" + projectId + "/analytics/contributions").header("Authorization", admin.bearer()))
                .andReturn()
                .getResponse()
                .getStatus()
        ).isEqualTo(200);

        // Seed tasks, return from review, comments, and attachments
        long t1 = task(projectId, leader.id(), leader.id(), "DONE", today.plusDays(2));
        long t2 = task(projectId, leader.id(), leader.id(), "DONE", today.plusDays(2));
        long t3 = task(projectId, leader.id(), member1.id(), "IN_PROGRESS", today.minusDays(1));
        tx.executeWithoutResult(s -> {
            jdbc.update(
                "insert into cf_task_history(task_id, event_type, actor_id, previous_status, new_status, occurred_at, created_by_user_id, updated_by_user_id) " +
                    "values (?, 'STATUS_CHANGED', ?, 'REVIEW', 'IN_PROGRESS', now(), ?, ?)",
                t3,
                leader.id(),
                leader.id(),
                leader.id()
            );
            jdbc.update(
                "insert into cf_comment(project_id, author_id, text, created_by_user_id, updated_by_user_id) " +
                    "values (?, ?, 'Great progress', ?, ?)",
                projectId,
                leader.id(),
                leader.id(),
                leader.id()
            );
            jdbc.update(
                "insert into cf_file_attachment(project_id, uploaded_by_user_id, original_filename, storage_key, media_type, size_bytes, uploaded_at, created_by_user_id, updated_by_user_id) " +
                    "values (?, ?, 'spec.pdf', ?, 'application/pdf', 1024, now(), ?, ?)",
                projectId,
                member1.id(),
                "key-" + UUID.randomUUID(),
                member1.id(),
                member1.id()
            );
        });

        var mentorRes = mvc
            .perform(get("/api/projects/" + projectId + "/analytics/contributions").header("Authorization", mentor.bearer()))
            .andReturn()
            .getResponse();
        assertThat(mentorRes.getStatus()).isEqualTo(200);
        JsonNode body = json.readTree(mentorRes.getContentAsString());
        assertThat(body.path("totalDoneTasks").asInt()).isEqualTo(2);
        assertThat(body.path("participants").size()).isEqualTo(3);

        // Mark project COMPLETED and remove member2, but keep member2 in submission snapshot
        tx.executeWithoutResult(s -> {
            jdbc.update("update cf_project set status = 'COMPLETED' where id = ?", projectId);
            jdbc.update(
                "update cf_project_member set left_at = now(), left_by_user_id = ? where project_id = ? and user_id = ?",
                leader.id(),
                projectId,
                member2.id()
            );
            jdbc.update(
                "insert into cf_submission_member_snapshot(project_id, submission_number, user_id, source, captured_at) " +
                    "values (?, 1, ?, 'PROJECT_MEMBER', now())",
                projectId,
                member2.id()
            );
        });

        var completedRes = mvc
            .perform(get("/api/projects/" + projectId + "/analytics/contributions").header("Authorization", mentor.bearer()))
            .andReturn()
            .getResponse();
        assertThat(completedRes.getStatus()).isEqualTo(200);
        JsonNode completedBody = json.readTree(completedRes.getContentAsString());
        assertThat(completedBody.path("participants").size()).isEqualTo(3);

        boolean foundFormerMember = false;
        for (JsonNode p : completedBody.path("participants")) {
            if (p.path("user").path("id").asLong() == member2.id()) {
                foundFormerMember = true;
                assertThat(p.path("activeMember").asBoolean()).isFalse();
            }
        }
        assertThat(foundFormerMember).isTrue();
    }

    @Test
    void velocityComputesFunnelRatesMedianWaitAndWeeklySeries() throws Exception {
        User mentor = session("ROLE_MENTOR");
        User leader = session("ROLE_USER");
        long teamId = team(leader.id());
        LocalDate today = LocalDate.now(ALMATY);

        assertThat(
            mvc
                .perform(get("/api/mentor/analytics/velocity?weeks=0").header("Authorization", mentor.bearer()))
                .andReturn()
                .getResponse()
                .getStatus()
        ).isEqualTo(400);

        long p1 = project(teamId, leader.id(), "COMPLETED", mentor.id(), today.plusDays(10), false);
        long p2 = project(teamId, leader.id(), "REJECTED", mentor.id(), today.plusDays(10), false);
        long t1 = task(p1, leader.id(), leader.id(), "DONE", today.plusDays(5));

        Instant fourHoursAgo = Instant.now().minus(4, ChronoUnit.HOURS);
        Instant twoHoursAgo = Instant.now().minus(2, ChronoUnit.HOURS);
        tx.executeWithoutResult(s -> {
            jdbc.update(
                "insert into cf_project_history(project_id, event_type, actor_id, previous_status, new_status, occurred_at, created_by_user_id, updated_by_user_id) " +
                    "values (?, 'APPROVED', ?, 'SUBMITTED', 'APPROVED', ?, ?, ?)",
                p1,
                mentor.id(),
                Timestamp.from(fourHoursAgo),
                mentor.id(),
                mentor.id()
            );
            jdbc.update(
                "insert into cf_project_history(project_id, event_type, actor_id, previous_status, new_status, occurred_at, created_by_user_id, updated_by_user_id) " +
                    "values (?, 'REJECTED', ?, 'SUBMITTED', 'REJECTED', ?, ?, ?)",
                p2,
                mentor.id(),
                Timestamp.from(fourHoursAgo),
                mentor.id(),
                mentor.id()
            );
            jdbc.update(
                "insert into cf_project_history(project_id, event_type, actor_id, previous_status, new_status, occurred_at, created_by_user_id, updated_by_user_id) " +
                    "values (?, 'FINAL_SUBMITTED', ?, 'IN_PROGRESS', 'REVIEW', ?, ?, ?)",
                p1,
                leader.id(),
                Timestamp.from(fourHoursAgo),
                leader.id(),
                leader.id()
            );
            jdbc.update(
                "insert into cf_project_history(project_id, event_type, actor_id, previous_status, new_status, occurred_at, created_by_user_id, updated_by_user_id) " +
                    "values (?, 'COMPLETED', ?, 'REVIEW', 'COMPLETED', ?, ?, ?)",
                p1,
                mentor.id(),
                Timestamp.from(twoHoursAgo),
                mentor.id(),
                mentor.id()
            );
            jdbc.update(
                "insert into cf_task_history(task_id, event_type, actor_id, previous_status, new_status, occurred_at, created_by_user_id, updated_by_user_id) " +
                    "values (?, 'STATUS_CHANGED', ?, 'REVIEW', 'DONE', ?, ?, ?)",
                t1,
                leader.id(),
                Timestamp.from(twoHoursAgo),
                leader.id(),
                leader.id()
            );
            jdbc.update(
                "insert into cf_milestone(project_id, title, description, deadline, status, completed_at, completed_by_user_id, created_by_user_id, updated_by_user_id) " +
                    "values (?, 'M1', 'Desc', ?, 'COMPLETED', ?, ?, ?, ?)",
                p1,
                today.plusDays(1),
                Timestamp.from(twoHoursAgo),
                leader.id(),
                leader.id(),
                leader.id()
            );
        });

        var res = mvc
            .perform(get("/api/mentor/analytics/velocity?weeks=8").header("Authorization", mentor.bearer()))
            .andReturn()
            .getResponse();
        assertThat(res.getStatus()).isEqualTo(200);
        JsonNode body = json.readTree(res.getContentAsString());

        assertThat(body.path("stageFunnel").path("COMPLETED").asLong()).isEqualTo(1);
        assertThat(body.path("stageFunnel").path("REJECTED").asLong()).isEqualTo(1);
        assertThat(body.path("initialRejectionRate").asDouble()).isEqualTo(0.5);
        assertThat(body.path("reviewReturnRate").asDouble()).isEqualTo(0.0);
        assertThat(body.path("medianReviewWaitHours").asDouble()).isEqualTo(2.0);
        assertThat(body.path("weeklyVelocity").size()).isEqualTo(8);
        JsonNode lastWeek = body.path("weeklyVelocity").get(7);
        assertThat(lastWeek.path("tasksCreated").asInt()).isEqualTo(1);
        assertThat(lastWeek.path("tasksDone").asInt()).isEqualTo(1);
        assertThat(lastWeek.path("milestonesCompleted").asInt()).isEqualTo(1);
    }

    private User session(String authority) throws Exception {
        String email = "analytics-" + UUID.randomUUID() + "@campusflow.local";
        long createdUserId = tx.execute(s -> {
            long id = jdbc.queryForObject(
                "insert into jhi_user(id, login, password_hash, first_name, last_name, email, activated, lang_key, created_by) " +
                    "values (nextval('sequence_generator'), ?, ?, 'Analytics', 'Tester', ?, true, 'en', 'system') returning id",
                Long.class,
                "an-" + UUID.randomUUID(),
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
        long id = createdUserId;
        String token = body.path("token").asString();
        return new User(id, token);
    }

    private long team(long leaderId, long... memberIds) {
        return tx.execute(s -> {
            long teamId = jdbc.queryForObject(
                "insert into cf_team(name, description, created_by_user_id, updated_by_user_id) " +
                    "values (?, 'Analytics team', ?, ?) returning id",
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

    private long project(long teamId, long creatorId, String status, Long mentorId, LocalDate deadline, boolean problem) {
        long categoryId = tx.execute(s ->
            jdbc.queryForObject(
                "insert into cf_category(name_kk, name_ru, name_en, active) values (?, ?, ?, true) returning id",
                Long.class,
                "An-" + UUID.randomUUID(),
                "Ан-" + UUID.randomUUID(),
                "An-" + UUID.randomUUID()
            )
        );
        return tx.execute(s ->
            jdbc.queryForObject(
                "insert into cf_project(team_id, category_id, mentor_id, title, description, status, start_date, deadline, " +
                    "submission_number, problem_flag, problem_reason, problem_by_user_id, problem_at, created_by_user_id, updated_by_user_id) " +
                    "values (?, ?, ?, ?, 'Desc', ?, ?, ?, 0, ?, ?, ?, ?, ?, ?) returning id",
                Long.class,
                teamId,
                categoryId,
                mentorId,
                "Project " + UUID.randomUUID(),
                status,
                deadline.minusDays(1),
                deadline,
                problem,
                problem ? "Problem" : null,
                problem ? creatorId : null,
                problem ? Timestamp.from(Instant.now()) : null,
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

    private long task(long projectId, long authorId, long assigneeId, String status, LocalDate deadline) {
        return tx.execute(s ->
            jdbc.queryForObject(
                "insert into cf_task(project_id, title, description, assignee_id, status, priority, deadline, created_by_user_id, updated_by_user_id) " +
                    "values (?, ?, 'Task desc', ?, ?, 'HIGH', ?, ?, ?) returning id",
                Long.class,
                projectId,
                "Task " + UUID.randomUUID(),
                assigneeId,
                status,
                deadline,
                authorId,
                authorId
            )
        );
    }

    private record User(long id, String token) {
        String bearer() {
            return "Bearer " + token;
        }
    }
}
