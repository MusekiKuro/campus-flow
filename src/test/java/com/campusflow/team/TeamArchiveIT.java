package com.campusflow.team;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.campusflow.IntegrationTest;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint;
import org.springframework.http.MediaType;

@IntegrationTest
@AutoConfigureMockMvc(print = MockMvcPrint.NONE, printOnlyOnFailure = false)
class TeamArchiveIT extends LifecycleTestSupport {

    @Test
    void closureKeepsCompletedRowsAndRevokesStudentRead() throws Exception {
        Team team = team(false);
        long projectId = project(team, "COMPLETED", false, true);
        long taskId = task(projectId, team.leader(), "DONE");
        long[] archiveIds = tx.execute(s -> {
            long projectMember = jdbc.queryForObject("insert into cf_project_member(project_id,user_id,joined_at) " +
                "values (?,?,now()) returning id", Long.class, projectId, team.leader().id());
            long evaluation = jdbc.queryForObject("insert into cf_evaluation(project_id,mentor_id,idea_score," +
                "implementation_score,task_score,technical_score,presentation_score,total_score,feedback) " +
                "values (?,?,13,27,18,17,14,89,'Accepted') returning id", Long.class, projectId, team.mentor().id());
            long snapshot = jdbc.queryForObject("insert into cf_submission_member_snapshot(project_id,submission_number," +
                "user_id,source,captured_at) values (?,1,?,'LEADER',now()) returning id", Long.class,
                projectId, team.leader().id());
            return new long[] {evaluation, snapshot, projectMember};
        });
        Map<String,Object> projectBefore = jdbc.queryForMap("select * from cf_project where id=?", projectId);
        Map<String,Object> evaluationBefore = jdbc.queryForMap("select * from cf_evaluation where id=?", archiveIds[0]);
        Map<String,Object> snapshotBefore = jdbc.queryForMap("select * from cf_submission_member_snapshot where id=?", archiveIds[1]);
        Map<String,Object> taskBefore = jdbc.queryForMap("select * from cf_task where id=?", taskId);

        var response = closeTeam(team.admin(), team.id(), 0);
        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(body(response).path("closedAt").asText()).isNotBlank();
        assertThat(body(response).path("leaderId").isMissingNode()).isTrue();
        assertThat(body(response).path("memberCount").asInt()).isZero();
        assertThat(jdbc.queryForObject("select closed_by_user_id from cf_team where id=?", Long.class, team.id()))
            .isEqualTo(team.admin().id());
        assertThat(version("cf_team", team.id())).isEqualTo(1);
        assertThat(count("select count(*) from cf_team_member where team_id=? and left_at is null", team.id())).isZero();
        assertThat(count("select count(*) from cf_project_member where id=? and left_at is not null and left_by_user_id=?",
            archiveIds[2], team.admin().id())).isEqualTo(1);
        assertThat(jdbc.queryForMap("select * from cf_project where id=?", projectId)).isEqualTo(projectBefore);
        assertThat(jdbc.queryForMap("select * from cf_evaluation where id=?", archiveIds[0])).isEqualTo(evaluationBefore);
        assertThat(jdbc.queryForMap("select * from cf_submission_member_snapshot where id=?", archiveIds[1])).isEqualTo(snapshotBefore);
        assertThat(jdbc.queryForMap("select * from cf_task where id=?", taskId)).isEqualTo(taskBefore);
        assertThat(getProject(team.leader(), projectId)).isEqualTo(404);
        assertThat(getProject(team.mentor(), projectId)).isEqualTo(200);
        assertThat(getProject(team.admin(), projectId)).isEqualTo(200);
        assertThat(projectListCount(team.leader(), team.id())).isZero();
        assertThat(projectListCount(team.mentor(), team.id())).isEqualTo(1);
        assertThat(projectListCount(team.admin(), team.id())).isEqualTo(1);
        assertThat(teamListContains(team.admin(), team.id())).isFalse();
        assertThat(catalogContains(team.admin(), team.id())).isFalse();
    }

    @Test
    void closureRejectsUnfinishedProjectsAndAdditionalMembersWithoutPartialChanges() throws Exception {
        Team unfinished = team(false);
        long projectId = project(unfinished, "IN_PROGRESS", false, true);
        assertThat(closeTeam(unfinished.admin(), unfinished.id(), 0).getStatus()).isEqualTo(409);
        assertThat(jdbc.queryForObject("select closed_at from cf_team where id=?", java.sql.Timestamp.class,
            unfinished.id())).isNull();
        assertThat(count("select count(*) from cf_team_member where team_id=? and left_at is null", unfinished.id()))
            .isEqualTo(1);
        assertThat(version("cf_project", projectId)).isZero();

        Team multiple = team(true);
        long completed = project(multiple, "COMPLETED", true, true);
        assertThat(closeTeam(multiple.admin(), multiple.id(), 0).getStatus()).isEqualTo(409);
        assertThat(count("select count(*) from cf_team_member where team_id=? and left_at is null", multiple.id()))
            .isEqualTo(3);
        assertThat(count("select count(*) from cf_project_member where project_id=? and left_at is null", completed))
            .isEqualTo(1);
        assertThat(version("cf_project", completed)).isZero();
    }

    @Test
    void closureCancelsPendingJoinRequestsAndInvitationsWithAdminAudit() throws Exception {
        Team team = team(false);
        var joinResponse = mvc.perform(post("/api/teams/{teamId}/join-requests", team.id())
            .header("Authorization", team.member().bearer())).andReturn().getResponse();
        assertThat(joinResponse.getStatus()).isEqualTo(201);
        long joinRequestId = body(joinResponse).path("id").asLong();
        var invitationResponse = mvc.perform(post("/api/teams/{teamId}/invitations", team.id())
            .header("Authorization", team.leader().bearer()).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsBytes(Map.of("userId", team.successor().id())))).andReturn().getResponse();
        assertThat(invitationResponse.getStatus()).isEqualTo(201);
        long invitationId = body(invitationResponse).path("id").asLong();
        Map<String, Object> joinBefore = jdbc.queryForMap(
            "select * from cf_team_membership_request where id=?", joinRequestId);
        Map<String, Object> invitationBefore = jdbc.queryForMap(
            "select * from cf_team_membership_request where id=?", invitationId);

        assertThat(closeTeam(team.admin(), team.id(), 0).getStatus()).isEqualTo(200);

        assertCancelledByAdmin(joinRequestId, joinBefore, team.admin().id());
        assertCancelledByAdmin(invitationId, invitationBefore, team.admin().id());
        var joinList = mvc.perform(get("/api/membership-requests").param("teamId", Long.toString(team.id()))
            .param("status", "CANCELLED").header("Authorization", team.member().bearer()))
            .andReturn().getResponse();
        assertThat(joinList.getStatus()).isEqualTo(200);
        assertThat(body(joinList).toString()).contains("\"id\":" + joinRequestId)
            .contains("\"status\":\"CANCELLED\"");
        var invitationList = mvc.perform(get("/api/membership-requests").param("teamId", Long.toString(team.id()))
            .param("status", "CANCELLED").header("Authorization", team.successor().bearer()))
            .andReturn().getResponse();
        assertThat(invitationList.getStatus()).isEqualTo(200);
        assertThat(body(invitationList).toString()).contains("\"id\":" + invitationId)
            .contains("\"status\":\"CANCELLED\"");
        var acceptAfterClose = mvc.perform(post("/api/membership-requests/{id}/decision", invitationId)
            .header("Authorization", team.successor().bearer()).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsBytes(Map.of("decision", "ACCEPT", "expectedVersion", 1))))
            .andReturn().getResponse();
        assertThat(acceptAfterClose.getStatus()).isEqualTo(404);
    }

    private void assertCancelledByAdmin(long requestId, Map<String, Object> before, long adminId) {
        Map<String, Object> after = jdbc.queryForMap("select * from cf_team_membership_request where id=?", requestId);
        assertThat(after.get("status")).isEqualTo("CANCELLED");
        assertThat(((Number) after.get("version")).longValue()).isEqualTo(1);
        assertThat(after.get("decided_by_user_id")).isEqualTo(adminId);
        assertThat(after.get("updated_by_user_id")).isEqualTo(adminId);
        assertThat(after.get("decided_at")).isNotNull();
        assertThat(after.get("updated_at")).isNotNull();
        assertThat(after.get("created_at")).isEqualTo(before.get("created_at"));
        assertThat(after.get("team_id")).isEqualTo(before.get("team_id"));
        assertThat(after.get("user_id")).isEqualTo(before.get("user_id"));
        assertThat(after.get("initiated_by_user_id")).isEqualTo(before.get("initiated_by_user_id"));
        assertThat(after.get("kind")).isEqualTo(before.get("kind"));
        assertThat(after.get("created_by_user_id")).isEqualTo(before.get("created_by_user_id"));
    }

    private long projectListCount(Session actor, long teamId) throws Exception {
        var response = mvc.perform(get("/api/projects").param("teamId", Long.toString(teamId))
            .header("Authorization", actor.bearer())).andReturn().getResponse();
        assertThat(response.getStatus()).isEqualTo(200);
        return body(response).path("totalElements").asLong();
    }

    private boolean teamListContains(Session actor, long teamId) throws Exception {
        var response = mvc.perform(get("/api/teams").header("Authorization", actor.bearer()))
            .andReturn().getResponse();
        assertThat(response.getStatus()).isEqualTo(200);
        for (var row : body(response)) if (row.path("id").asLong() == teamId) return true;
        return false;
    }

    private boolean catalogContains(Session actor, long teamId) throws Exception {
        var response = mvc.perform(get("/api/team-catalog").param("size", "100")
            .header("Authorization", actor.bearer())).andReturn().getResponse();
        assertThat(response.getStatus()).isEqualTo(200);
        for (var row : body(response).path("content")) if (row.path("teamId").asLong() == teamId) return true;
        return false;
    }
}
