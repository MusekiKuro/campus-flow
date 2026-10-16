package com.campusflow.dashboard;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.campusflow.IntegrationTest;
import com.campusflow.shared.DeadlinePolicy;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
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

/** Route contract tests use only MockMVC/JSON so the first RED does not depend on new production DTOs. */
@IntegrationTest
@AutoConfigureMockMvc(print = MockMvcPrint.NONE, printOnlyOnFailure = false)
class DashboardIT {
    private static final String PASSWORD = "cf13c-dashboard-password";
    private static final ZoneId ALMATY = DeadlinePolicy.ALMATY;

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired TransactionTemplate tx;
    @Autowired PasswordEncoder passwords;

    @Test
    void studentReceivesTheStudentDashboardContract() throws Exception {
        User student = session("ROLE_USER");
        JsonNode body = dashboard(student);
        assertContract(body, "STUDENT", "projectCount", "myTaskCount", "dueSoonTasks", "recentFeedback", "leaderReviewCount");
        assertThat(body.path("projectCount").asLong()).isZero();
        assertThat(body.path("myTaskCount").asLong()).isZero();
        assertThat(body.path("dueSoonTasks").size()).isZero();
        assertThat(body.path("recentFeedback").size()).isZero();
        assertThat(body.path("leaderReviewCount").asLong()).isZero();
    }

    @Test
    void mentorReceivesTheMentorDashboardContract() throws Exception {
        User mentor = session("ROLE_MENTOR");
        JsonNode body = dashboard(mentor);
        assertContract(body, "MENTOR", "assignedCount", "activeCount", "submittedCount", "reviewCount",
            "completedCount", "problemCount", "overdueCount");
        for (String field : List.of("assignedCount", "activeCount", "submittedCount", "reviewCount", "completedCount", "problemCount", "overdueCount")) {
            assertThat(body.path(field).asLong()).as(field).isZero();
        }
    }

    @Test
    void adminReceivesTheAdminDashboardContract() throws Exception {
        User admin = session("ROLE_ADMIN");
        JsonNode body = dashboard(admin);
        assertContract(body, "ADMIN", "userCounts", "blockedUserCount", "projectCounts", "unassignedSubmissionCount");
        assertThat(body.path("userCounts").has("STUDENT")).isTrue();
        assertThat(body.path("userCounts").has("MENTOR")).isTrue();
        assertThat(body.path("userCounts").has("ADMIN")).isTrue();
        for (String status : projectStatuses()) assertThat(body.path("projectCounts").has(status)).isTrue();
    }

    @Test
    void studentDashboardCountsCurrentAssignmentsAcrossTeamsAndBoundsLists() throws Exception {
        User student = session("ROLE_USER");
        User firstLeader = session("ROLE_USER");
        User secondLeader = session("ROLE_USER");
        User mentor = session("ROLE_MENTOR");
        long firstTeam = team(firstLeader.id(), student.id());
        long secondTeam = team(secondLeader.id(), student.id());
        LocalDate today = today();
        long selectedFirst = project(firstTeam, firstLeader.id(), "IN_PROGRESS", mentor.id(), today.plusDays(30), false);
        long unselectedSameTeam = project(firstTeam, firstLeader.id(), "IN_PROGRESS", mentor.id(), today.plusDays(30), false);
        long selectedSecond = project(secondTeam, secondLeader.id(), "IN_PROGRESS", mentor.id(), today.plusDays(30), false);
        addProjectMember(selectedFirst, student.id());
        addProjectMember(selectedSecond, student.id());

        List<Long> expectedDue = new ArrayList<>();
        for (int i = 0; i < 11; i++) {
            LocalDate deadline = today.plusDays(i < 2 ? 0 : 1);
            expectedDue.add(task(selectedFirst, firstLeader.id(), student.id(), "TODO", deadline));
        }
        long crossTeamTask = task(selectedSecond, secondLeader.id(), student.id(), "IN_PROGRESS", today.plusDays(2));
        task(selectedFirst, firstLeader.id(), student.id(), "TODO", today.minusDays(1));
        task(selectedFirst, firstLeader.id(), student.id(), "DONE", today);
        task(unselectedSameTeam, firstLeader.id(), student.id(), "DONE", today);

        Instant now = Instant.now();
        long firstFeedback = feedback(selectedFirst, mentor.id(), now, "feedback-1");
        long secondFeedback = feedback(selectedSecond, mentor.id(), now, "feedback-2");
        long thirdFeedback = feedback(selectedFirst, mentor.id(), now, "feedback-3");
        long fourthFeedback = feedback(selectedSecond, mentor.id(), now, "feedback-4");
        long fifthFeedback = feedback(selectedFirst, mentor.id(), now.minusSeconds(1), "feedback-5");
        long sixthFeedback = feedback(selectedSecond, mentor.id(), now.minusSeconds(1), "feedback-6");
        feedback(unselectedSameTeam, mentor.id(), now.plusSeconds(3600), "hidden-feedback");

        JsonNode before = dashboard(student);
        assertThat(before.path("projectCount").asLong()).isEqualTo(2);
        assertThat(before.path("myTaskCount").asLong()).isEqualTo(14);
        assertThat(before.path("leaderReviewCount").asLong()).isZero();
        assertThat(taskIds(before.path("dueSoonTasks"))).containsExactlyElementsOf(expectedDue.subList(0, 10));
        assertThat(taskIds(before.path("dueSoonTasks"))).doesNotContain(crossTeamTask);
        assertThat(feedbackIds(before.path("recentFeedback"))).containsExactly(
            fourthFeedback, thirdFeedback, secondFeedback, firstFeedback, sixthFeedback);

        tx.executeWithoutResult(status -> {
            jdbc.update("update cf_task set status='DONE' where project_id=? and assignee_id=?", selectedFirst, student.id());
            jdbc.update("update cf_project_member set left_at=now(),left_by_user_id=? " +
                "where project_id=? and user_id=? and left_at is null", firstLeader.id(), selectedFirst, student.id());
        });
        JsonNode after = dashboard(student);
        assertThat(after.path("projectCount").asLong()).isEqualTo(1);
        assertThat(after.path("myTaskCount").asLong()).isEqualTo(1);
        assertThat(taskIds(after.path("dueSoonTasks"))).containsExactly(crossTeamTask);
        assertThat(feedbackIds(after.path("recentFeedback"))).containsExactly(fourthFeedback, secondFeedback, sixthFeedback);
    }

    @Test
    void studentDashboardIncludesLeaderProjectsAndOnlyCurrentVisibleActivity() throws Exception {
        User studentLeader = session("ROLE_USER");
        User teammate = session("ROLE_USER");
        User unrelatedLeader = session("ROLE_USER");
        User mentor = session("ROLE_MENTOR");
        LocalDate today = today();
        long leaderTeam = team(studentLeader.id(), teammate.id());
        long leaderProject = project(leaderTeam, studentLeader.id(), "IN_PROGRESS", mentor.id(), today.plusDays(10), false);
        assertThat(jdbc.queryForObject("select count(*) from cf_project_member where project_id=? and user_id=? and left_at is null",
            Integer.class, leaderProject, studentLeader.id())).isZero();
        addProjectMember(leaderProject, teammate.id());

        long review = task(leaderProject, studentLeader.id(), studentLeader.id(), "REVIEW", today.plusDays(1));
        long todo = task(leaderProject, studentLeader.id(), studentLeader.id(), "TODO", today.plusDays(1));
        long done = task(leaderProject, studentLeader.id(), studentLeader.id(), "DONE", today);
        long authoredForTeammate = task(leaderProject, studentLeader.id(), teammate.id(), "TODO", today.plusDays(1));
        long reassignedAway = task(leaderProject, teammate.id(), studentLeader.id(), "IN_PROGRESS", today.plusDays(2));
        reassignTask(reassignedAway, studentLeader.id(), studentLeader.id(), teammate.id());

        long unrelatedTeam = team(unrelatedLeader.id());
        long unrelatedProject = project(unrelatedTeam, unrelatedLeader.id(), "IN_PROGRESS", mentor.id(), today.plusDays(10), false);
        long hiddenHistoricalTask = task(unrelatedProject, unrelatedLeader.id(), studentLeader.id(), "DONE", today.plusDays(1));
        long hiddenDueTask = task(unrelatedProject, unrelatedLeader.id(), unrelatedLeader.id(), "TODO", today.plusDays(1));

        Instant now = Instant.now();
        long visibleFeedback = feedback(leaderProject, mentor.id(), now, "leader-project-feedback");
        feedback(unrelatedProject, mentor.id(), now.plusSeconds(3600), "unrelated-project-feedback");

        assertThat(jdbc.queryForObject("select count(*) from cf_task_history where task_id=? and event_type='ASSIGNED' " +
            "and previous_assignee_id=? and new_assignee_id=?", Integer.class,
            reassignedAway, studentLeader.id(), teammate.id())).isOne();

        JsonNode body = dashboard(studentLeader);
        assertThat(body.path("projectCount").asLong()).isEqualTo(1);
        assertThat(body.path("myTaskCount").asLong()).isEqualTo(3);
        assertThat(taskIds(body.path("dueSoonTasks"))).containsExactly(review, todo);
        assertThat(taskIds(body.path("dueSoonTasks"))).doesNotContain(done, authoredForTeammate, reassignedAway, hiddenHistoricalTask, hiddenDueTask);
        assertThat(feedbackIds(body.path("recentFeedback"))).containsExactly(visibleFeedback);
    }

    @Test
    void leaderReviewCountUsesOnlyCurrentLeadershipAndVisibleProjects() throws Exception {
        User leader = session("ROLE_USER");
        User member = session("ROLE_USER");
        User otherLeader = session("ROLE_USER");
        long ledTeam = team(leader.id(), member.id());
        long otherTeam = team(otherLeader.id(), leader.id());
        LocalDate deadline = today().plusDays(20);
        long firstProject = project(ledTeam, leader.id(), "IN_PROGRESS", null, deadline, false);
        long secondProject = project(ledTeam, leader.id(), "IN_PROGRESS", null, deadline, false);
        long otherTeamProject = project(otherTeam, otherLeader.id(), "IN_PROGRESS", null, deadline, false);
        addProjectMember(firstProject, member.id());
        addProjectMember(secondProject, member.id());
        addProjectMember(otherTeamProject, leader.id());
        task(firstProject, leader.id(), member.id(), "REVIEW", deadline);
        task(secondProject, leader.id(), member.id(), "REVIEW", deadline);
        long deletedReview = task(firstProject, leader.id(), member.id(), "REVIEW", deadline);
        task(otherTeamProject, otherLeader.id(), leader.id(), "REVIEW", deadline);
        tx.executeWithoutResult(status -> jdbc.update("update cf_task set deleted_at=now(),deleted_by_user_id=?," +
            "deletion_reason='test' where id=?", leader.id(), deletedReview));

        assertThat(dashboard(leader).path("leaderReviewCount").asLong()).isEqualTo(2);
        tx.executeWithoutResult(status -> {
            jdbc.update("update cf_team_member set role='MEMBER' where team_id=? and user_id=? and left_at is null",
                ledTeam, leader.id());
            jdbc.update("update cf_team_member set role='LEADER' where team_id=? and user_id=? and left_at is null",
                ledTeam, member.id());
        });
        assertThat(dashboard(leader).path("leaderReviewCount").asLong()).isZero();
    }

    @Test
    void mentorDashboardAggregatesOnlyCurrentAssignmentsIncludingClosedArchive() throws Exception {
        User mentor = session("ROLE_MENTOR");
        User otherMentor = session("ROLE_MENTOR");
        User admin = session("ROLE_ADMIN");
        User leader = session("ROLE_USER");
        User member = session("ROLE_USER");
        LocalDate today = today();
        long activeTeam = team(leader.id(), member.id());
        project(activeTeam, leader.id(), "DRAFT", mentor.id(), today.plusDays(20), false);
        project(activeTeam, leader.id(), "SUBMITTED", mentor.id(), today.plusDays(20), false);
        project(activeTeam, leader.id(), "APPROVED", mentor.id(), today.plusDays(20), false);
        project(activeTeam, leader.id(), "IN_PROGRESS", mentor.id(), today.minusDays(1), false);
        project(activeTeam, leader.id(), "REJECTED", mentor.id(), today.minusDays(1), true);
        project(activeTeam, leader.id(), "REVIEW", mentor.id(), today.plusDays(20), true);
        project(activeTeam, leader.id(), "IN_PROGRESS", otherMentor.id(), today.minusDays(1), false);
        project(activeTeam, leader.id(), "SUBMITTED", null, today.plusDays(20), false);
        long deletedAssigned = project(activeTeam, leader.id(), "DRAFT", mentor.id(), today.plusDays(20), false);
        softDeleteProject(deletedAssigned, admin.id());

        long archiveTeam = team(member.id());
        long completedArchive = project(archiveTeam, member.id(), "COMPLETED", mentor.id(), today.minusDays(1), false);
        closeCompletedArchive(archiveTeam, admin.id());
        assertThat(jdbc.queryForObject("select count(*) from cf_project p join cf_team t on t.id=p.team_id " +
            "where p.id=? and p.mentor_id=? and t.closed_at is not null", Integer.class, completedArchive, mentor.id())).isOne();

        JsonNode body = dashboard(mentor);
        assertThat(body.path("assignedCount").asLong()).isEqualTo(7);
        assertThat(body.path("activeCount").asLong()).isEqualTo(2);
        assertThat(body.path("submittedCount").asLong()).isEqualTo(1);
        assertThat(body.path("reviewCount").asLong()).isEqualTo(1);
        assertThat(body.path("completedCount").asLong()).isEqualTo(1);
        assertThat(body.path("problemCount").asLong()).isEqualTo(2);
        assertThat(body.path("overdueCount").asLong()).isEqualTo(2);
    }

    @Test
    void adminCountsNondeletedUsersAndProjectsIncludingBlockedUsers() throws Exception {
        User admin = session("ROLE_ADMIN");
        JsonNode before = dashboard(admin);
        long baseStudents = before.path("userCounts").path("STUDENT").asLong();
        long baseMentors = before.path("userCounts").path("MENTOR").asLong();
        long baseAdmins = before.path("userCounts").path("ADMIN").asLong();
        long baseBlocked = before.path("blockedUserCount").asLong();
        Map<String, Long> baseProjects = projectStatusCounts(before.path("projectCounts"));
        long baseUnassigned = before.path("unassignedSubmissionCount").asLong();

        User student = createUser("ROLE_USER", true);
        User blockedStudent = createUser("ROLE_USER", false);
        User mentor = createUser("ROLE_MENTOR", true);
        createUser("ROLE_ADMIN", true);
        User mentorWithStudentAuthority = createUser("ROLE_MENTOR", true);
        addAuthority(mentorWithStudentAuthority.id(), "ROLE_USER");
        User adminWithMentorAuthority = createUser("ROLE_ADMIN", true);
        addAuthority(adminWithMentorAuthority.id(), "ROLE_MENTOR");
        User deletedStudent = createUser("ROLE_USER", false);
        softDeleteUser(deletedStudent.id(), admin.id());

        long projectTeam = team(student.id());
        LocalDate deadline = today().plusDays(20);
        for (String status : projectStatuses()) {
            Long assignedMentor = status.equals("SUBMITTED") ? mentor.id() : null;
            project(projectTeam, student.id(), status, assignedMentor, deadline, false);
        }
        project(projectTeam, student.id(), "SUBMITTED", null, deadline, false);
        long deletedProject = project(projectTeam, student.id(), "SUBMITTED", null, deadline, false);
        softDeleteProject(deletedProject, admin.id());

        JsonNode after = dashboard(admin);
        assertThat(after.path("userCounts").path("STUDENT").asLong()).isEqualTo(baseStudents + 2);
        assertThat(after.path("userCounts").path("MENTOR").asLong()).isEqualTo(baseMentors + 2);
        assertThat(after.path("userCounts").path("ADMIN").asLong()).isEqualTo(baseAdmins + 2);
        assertThat(after.path("blockedUserCount").asLong()).isEqualTo(baseBlocked + 1);
        Map<String, Long> afterProjects = projectStatusCounts(after.path("projectCounts"));
        for (String status : projectStatuses()) {
            long delta = status.equals("SUBMITTED") ? 2 : 1;
            assertThat(afterProjects.get(status)).as(status).isEqualTo(baseProjects.get(status) + delta);
        }
        assertThat(after.path("unassignedSubmissionCount").asLong()).isEqualTo(baseUnassigned + 1);
    }

    private User session(String authority) throws Exception {
        User user = createUser(authority, true);
        var login = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsBytes(Map.of("email", user.email(), "password", PASSWORD))))
            .andReturn().getResponse();
        assertThat(login.getStatus()).isEqualTo(200);
        String token = json.readTree(login.getContentAsString()).path("token").asString();
        return new User(user.id(), user.email(), token);
    }

    private User createUser(String authority, boolean enabled) {
        String email = "cf13c-dashboard-" + UUID.randomUUID() + "@example.test";
        long userId = tx.execute(status -> {
            Long id = jdbc.queryForObject(
                "insert into jhi_user(id,login,password_hash,first_name,last_name,email,activated,lang_key,created_by,created_date) " +
                    "values(nextval('sequence_generator'),?,?,?,?,?,true,'en','system',now()) returning id",
                Long.class, "dsh-" + UUID.randomUUID(), passwords.encode(PASSWORD), "Dashboard", "Tester", email);
            jdbc.update("update jhi_user set activated=? where id=?", enabled, id);
            jdbc.update("insert into jhi_user_authority(user_id,authority_name) values (?,?)", id, authority);
            return id;
        });
        return new User(userId, email, null);
    }

    private void addAuthority(long userId, String authority) {
        tx.executeWithoutResult(status -> jdbc.update(
            "insert into jhi_user_authority(user_id,authority_name) values (?,?)", userId, authority));
    }

    private JsonNode dashboard(User user) throws Exception {
        var response = mvc.perform(get("/api/dashboard").header("Authorization", user.bearer()))
            .andReturn().getResponse();
        assertThat(response.getStatus()).isEqualTo(200);
        return json.readTree(response.getContentAsString());
    }

    private void assertContract(JsonNode body, String role, String... fields) {
        assertThat(body.path("role").asString()).isEqualTo(role);
        for (String field : fields) assertThat(body.has(field)).as("dashboard field %s", field).isTrue();
    }

    private long team(long leaderId, long... memberIds) {
        return tx.execute(status -> {
            long teamId = jdbc.queryForObject(
                "insert into cf_team(name,description,created_by_user_id,updated_by_user_id) " +
                    "values (?,'Dashboard fixture',?,?) returning id", Long.class,
                "Dashboard " + UUID.randomUUID(), leaderId, leaderId);
            jdbc.update("insert into cf_team_member(team_id,user_id,role,joined_at) values (?,?,'LEADER',now())", teamId, leaderId);
            for (long memberId : memberIds) {
                jdbc.update("insert into cf_team_member(team_id,user_id,role,joined_at) values (?,?,'MEMBER',now())", teamId, memberId);
            }
            return teamId;
        });
    }

    private long project(long teamId, long creatorId, String status, Long mentorId, LocalDate deadline, boolean problem) {
        long categoryId = tx.execute(s -> jdbc.queryForObject(
            "insert into cf_category(name_kk,name_ru,name_en,active) values (?,?,?,true) returning id", Long.class,
            "Dashboard " + UUID.randomUUID(), "Дашборд " + UUID.randomUUID(), "Dashboard " + UUID.randomUUID()));
        Instant now = Instant.now();
        return tx.execute(s -> jdbc.queryForObject(
            "insert into cf_project(team_id,category_id,mentor_id,title,description,status,start_date,deadline," +
                "submission_number,problem_flag,problem_reason,problem_by_user_id,problem_at,created_by_user_id,updated_by_user_id) " +
                "values (?,?,?,?,?,?,?, ?,0,?,?,?,?,?,?) returning id", Long.class,
            teamId, categoryId, mentorId, "Dashboard project " + UUID.randomUUID(), "Description", status,
            deadline.minusDays(1), deadline, problem, problem ? "Dashboard fixture" : null,
            problem ? creatorId : null, problem ? Timestamp.from(now) : null, creatorId, creatorId));
    }

    private void addProjectMember(long projectId, long userId) {
        tx.executeWithoutResult(status -> jdbc.update(
            "insert into cf_project_member(project_id,user_id,joined_at) values (?,?,now())", projectId, userId));
    }

    private long task(long projectId, long authorId, long assigneeId, String status, LocalDate deadline) {
        return tx.execute(s -> jdbc.queryForObject(
            "insert into cf_task(project_id,title,description,assignee_id,status,priority,deadline,created_by_user_id,updated_by_user_id) " +
                "values (?,?,'Dashboard task',?,?,'HIGH',?,?,?) returning id", Long.class,
            projectId, "Task " + UUID.randomUUID(), assigneeId, status, deadline, authorId, authorId));
    }

    private void reassignTask(long taskId, long actorId, long previousAssigneeId, long newAssigneeId) {
        Instant occurredAt = Instant.now();
        tx.executeWithoutResult(status -> {
            jdbc.update("update cf_task set assignee_id=?,version=version+1,updated_at=?,updated_by_user_id=? where id=?",
                newAssigneeId, Timestamp.from(occurredAt), actorId, taskId);
            jdbc.update("insert into cf_task_history(task_id,event_type,actor_id,previous_assignee_id,new_assignee_id," +
                    "occurred_at,created_by_user_id,updated_by_user_id) values (?,'ASSIGNED',?,?,?,?,?,?)",
                taskId, actorId, previousAssigneeId, newAssigneeId, Timestamp.from(occurredAt), actorId, actorId);
        });
    }

    private long feedback(long projectId, long mentorId, Instant createdAt, String text) {
        return tx.execute(s -> jdbc.queryForObject(
            "insert into cf_mentor_feedback(project_id,mentor_id,text,created_by_user_id,updated_by_user_id,created_at,updated_at) " +
                "values (?,?,?,?,?,?,?) returning id", Long.class,
            projectId, mentorId, text, mentorId, mentorId, Timestamp.from(createdAt), Timestamp.from(createdAt)));
    }

    private void softDeleteProject(long projectId, long actorId) {
        tx.executeWithoutResult(status -> jdbc.update(
            "update cf_project set deleted_at=now(),deleted_by_user_id=?,deletion_reason='Dashboard fixture' where id=?",
            actorId, projectId));
    }

    private void softDeleteUser(long userId, long actorId) {
        tx.executeWithoutResult(status -> jdbc.update(
            "update jhi_user set activated=false,deleted_at=now(),deleted_by_user_id=?,deletion_reason='Dashboard fixture' where id=?",
            actorId, userId));
    }

    private void closeCompletedArchive(long teamId, long actorId) {
        tx.executeWithoutResult(status -> {
            jdbc.update("update cf_project_member set left_at=now(),left_by_user_id=? " +
                "where project_id in (select id from cf_project where team_id=?) and left_at is null", actorId, teamId);
            jdbc.update("update cf_team_member set left_at=now(),left_by_user_id=? where team_id=? and left_at is null", actorId, teamId);
            jdbc.update("update cf_team set closed_at=now(),closed_by_user_id=?,closure_reason='Dashboard archive fixture' where id=?",
                actorId, teamId);
        });
    }

    private static LocalDate today() { return LocalDate.now(ALMATY); }

    private static List<Long> taskIds(JsonNode array) {
        List<Long> ids = new ArrayList<>();
        array.forEach(item -> ids.add(item.path("id").asLong()));
        return ids;
    }

    private static List<Long> feedbackIds(JsonNode array) {
        List<Long> ids = new ArrayList<>();
        array.forEach(item -> ids.add(item.path("id").asLong()));
        return ids;
    }

    private static Map<String, Long> projectStatusCounts(JsonNode counts) {
        Map<String, Long> result = new java.util.LinkedHashMap<>();
        for (String status : projectStatuses()) result.put(status, counts.path(status).asLong());
        return result;
    }

    private static List<String> projectStatuses() {
        return List.of("DRAFT", "SUBMITTED", "APPROVED", "REJECTED", "IN_PROGRESS", "REVIEW", "COMPLETED");
    }

    private record User(long id, String email, String token) {
        String bearer() { return "Bearer " + token; }
    }
}
