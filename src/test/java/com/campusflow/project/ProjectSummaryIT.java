package com.campusflow.project;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import com.campusflow.IntegrationTest;
import com.campusflow.domain.enumeration.GlobalRole;
import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@IntegrationTest
@AutoConfigureMockMvc(print = MockMvcPrint.NONE, printOnlyOnFailure = false)
class ProjectSummaryIT {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired TransactionTemplate tx;
    @Autowired PasswordEncoder passwords;
    @Autowired ProjectService projects;
    @Autowired ProjectMembershipService memberships;
    @Autowired InitialReviewService review;

    @Test
    void directSummaryUsesCurrentVisibilityAndLiveTaskProgress() throws Exception {
        Session leader = session("ROLE_USER");
        Session selected = session("ROLE_USER");
        Session teamOnly = session("ROLE_USER");
        Session outsider = session("ROLE_USER");
        Session mentor = session("ROLE_MENTOR");
        Session admin = session("ROLE_ADMIN");
        long team = tx.execute(s -> ProjectTestSupport.team(jdbc, leader.id()));
        tx.executeWithoutResult(s -> {
            ProjectTestSupport.teamMember(jdbc, team, selected.id());
            ProjectTestSupport.teamMember(jdbc, team, teamOnly.id());
        });
        long category = tx.execute(s -> ProjectTestSupport.category(jdbc));
        var leaderActor = ProjectTestSupport.actor(leader.id(), GlobalRole.STUDENT);
        var project = projects.create(leaderActor, new ProjectDraft("Direct summary", "Description", team, category,
            LocalDate.of(2026, 10, 1), LocalDate.of(2026, 11, 1)));
        memberships.addMember(leaderActor, project.id(), selected.id(), project.version());
        project = projects.get(leaderActor, project.id());
        project = review.assignMentor(ProjectTestSupport.actor(admin.id(), GlobalRole.ADMIN), project.id(),
            new MentorAssignmentRequest(mentor.id(), project.version()));
        long liveProjectId = project.id();

        tx.executeWithoutResult(s -> {
            jdbc.update("insert into cf_task(project_id,title,description,assignee_id,status,priority,deadline) " +
                "values (?,'Done','Task',?,'DONE','MEDIUM','2026-10-20')", liveProjectId, leader.id());
            jdbc.update("insert into cf_task(project_id,title,description,assignee_id,status,priority,deadline) " +
                "values (?,'Open','Task',?,'TODO','MEDIUM','2026-10-20')", liveProjectId, leader.id());
            jdbc.update("insert into cf_task(project_id,title,description,assignee_id,status,priority,deadline,deleted_at,deleted_by_user_id) " +
                "values (?,'Deleted','Task',?,'TODO','MEDIUM','2026-10-20',now(),?)", liveProjectId, leader.id(), leader.id());
        });

        var selectedResponse = summary(selected, liveProjectId);
        assertThat(selectedResponse.getStatus()).isEqualTo(200);
        JsonNode selectedBody = json.readTree(selectedResponse.getContentAsString());
        assertThat(selectedBody.path("teamName").asText()).startsWith("CF05 ");
        assertThat(selectedBody.path("mentor").path("id").asLong()).isEqualTo(mentor.id());
        assertThat(selectedBody.path("progressPercent").asInt()).isEqualTo(50);
        assertThat(summary(leader, liveProjectId).getStatus()).isEqualTo(200);
        assertThat(summary(teamOnly, liveProjectId).getStatus()).isEqualTo(404);
        assertThat(summary(outsider, liveProjectId).getStatus()).isEqualTo(404);

        var emptyProject = projects.create(leaderActor, new ProjectDraft("No tasks", "Description", team, category,
            LocalDate.of(2026, 10, 1), LocalDate.of(2026, 11, 1)));
        assertThat(json.readTree(summary(leader, emptyProject.id()).getContentAsString()).path("progressPercent").asInt())
            .isZero();

        tx.executeWithoutResult(s -> {
            jdbc.update("update cf_project_member set left_at=now(),left_by_user_id=? where project_id in " +
                "(select id from cf_project where team_id=?) and left_at is null", leader.id(), team);
            jdbc.update("update cf_project set status='COMPLETED' where team_id=?", team);
            jdbc.update("update cf_team_member set left_at=now(),left_by_user_id=? where team_id=? and left_at is null", leader.id(), team);
            jdbc.update("update cf_team set closed_at=now(),closed_by_user_id=?,closure_reason='Test' where id=?", leader.id(), team);
        });
        assertThat(summary(leader, liveProjectId).getStatus()).isEqualTo(404);
        assertThat(summary(selected, liveProjectId).getStatus()).isEqualTo(404);
        assertThat(summary(mentor, liveProjectId).getStatus()).isEqualTo(200);
        assertThat(summary(admin, liveProjectId).getStatus()).isEqualTo(200);
    }

    private org.springframework.mock.web.MockHttpServletResponse summary(Session actor, long projectId) throws Exception {
        return mvc.perform(get("/api/projects/{projectId}/summary", projectId)
            .header("Authorization", "Bearer " + actor.token())).andReturn().getResponse();
    }

    private Session session(String authority) throws Exception {
        String email = "cf-summary-" + UUID.randomUUID() + "@example.test";
        long id = tx.execute(s -> {
            long created = jdbc.queryForObject(
                "insert into jhi_user(id,login,password_hash,first_name,last_name,email,activated,lang_key,created_by,created_date) " +
                    "values (nextval('sequence_generator'),?,?,?,?,?,true,'en','system',now()) returning id",
                Long.class, "cf-summary-" + UUID.randomUUID(), passwords.encode("cf-summary-password"), "Summary", "Tester", email);
            jdbc.update("insert into jhi_user_authority(user_id,authority_name) values (?,?)", created, authority);
            return created;
        });
        var response = mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/auth/login")
            .contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsBytes(Map.of("email", email, "password", "cf-summary-password"))))
            .andReturn().getResponse();
        assertThat(response.getStatus()).isEqualTo(200);
        return new Session(id, json.readTree(response.getContentAsString()).path("token").asText());
    }

    private record Session(long id, String token) {}
}
