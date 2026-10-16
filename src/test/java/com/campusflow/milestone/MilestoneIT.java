package com.campusflow.milestone;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

import com.campusflow.IntegrationTest;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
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

@IntegrationTest
@AutoConfigureMockMvc(print = MockMvcPrint.NONE, printOnlyOnFailure = false)
class MilestoneIT {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired TransactionTemplate tx;
    @Autowired PasswordEncoder passwords;
    MilestoneTestSupport f;

    @BeforeEach void fixtures() { f = new MilestoneTestSupport(mvc, json, jdbc, tx, passwords); }

    @Test void onlyLeaderChangesStage() throws Exception {
        var leader = f.session("ROLE_USER");
        var member = f.session("ROLE_USER");
        var teamOutsider = f.session("ROLE_USER");
        var mentor = f.session("ROLE_MENTOR");
        var admin = f.session("ROLE_ADMIN");
        var project = f.project(leader, mentor, "IN_PROGRESS", "2026-12-31");
        f.member(project, member, true);
        f.member(project, teamOutsider, false);
        var draft = draft(project.id(), "Stage", "2026-12-01");
        assertThat(send(member, "POST", "/api/milestones", draft).getStatus()).isEqualTo(403);
        assertThat(send(teamOutsider, "POST", "/api/milestones", draft).getStatus()).isEqualTo(404);
        assertThat(send(mentor, "POST", "/api/milestones", draft).getStatus()).isEqualTo(403);
        assertThat(send(admin, "POST", "/api/milestones", draft).getStatus()).isEqualTo(403);
        var created = create(leader, draft);
        long id = created.path("id").asLong();
        assertThat(created.path("status").asText()).isEqualTo("NOT_STARTED");
        assertThat(created.path("version").asLong()).isZero();
        assertThat(created.path("completedAt").isMissingNode()).isTrue();
        assertShape(created, false, false);
        assertThat(send(member, "GET", "/api/milestones/" + id, null).getStatus()).isEqualTo(200);
        assertThat(send(teamOutsider, "GET", "/api/milestones/" + id, null).getStatus()).isEqualTo(404);
        assertThat(send(member, "POST", "/api/milestones/" + id + "/actions/start", action(0, "started")).getStatus())
            .isEqualTo(403);
        assertThat(send(mentor, "POST", "/api/milestones/" + id + "/actions/start", action(0, "started")).getStatus())
            .isEqualTo(403);
        assertThat(send(leader, "POST", "/api/milestones/" + id + "/actions/complete", action(0, "skip")).getStatus())
            .isEqualTo(409);
        JsonNode started = ok(leader, "POST", "/api/milestones/" + id + "/actions/start", action(0, "started"));
        assertThat(started.path("status").asText()).isEqualTo("IN_PROGRESS");
        assertThat(started.path("version").asLong()).isEqualTo(1);
        JsonNode done = ok(leader, "POST", "/api/milestones/" + id + "/actions/complete", action(1, "finished"));
        assertThat(done.path("status").asText()).isEqualTo("COMPLETED");
        assertThat(done.path("version").asLong()).isEqualTo(2);
        assertThat(done.path("completedBy").path("id").asLong()).isEqualTo(leader.id());
        assertThat(done.path("completedAt").asText()).isNotBlank();
        assertThat(done.path("overdue").asBoolean()).isFalse();
        assertShape(done, true, false);
        assertThat(send(leader, "POST", "/api/milestones/" + id + "/actions/complete", action(2, "again")).getStatus())
            .isEqualTo(409);
    }

    @Test void currentMentorChecksCompletedStageDuringWork() throws Exception {
        var leader = f.session("ROLE_USER");
        var oldMentor = f.session("ROLE_MENTOR");
        var newMentor = f.session("ROLE_MENTOR");
        var project = f.project(leader, oldMentor, "IN_PROGRESS", "2026-12-31");
        long id = completed(leader, project);
        long version = version(id);
        assertThat(send(leader, "POST", "/api/milestones/" + id + "/check", check(version, "Good")).getStatus())
            .isEqualTo(403);
        assertThat(send(newMentor, "POST", "/api/milestones/" + id + "/check", check(version, "Good")).getStatus())
            .isEqualTo(404);
        JsonNode checked = ok(oldMentor, "POST", "/api/milestones/" + id + "/check", check(version, "First check"));
        assertThat(checked.path("status").asText()).isEqualTo("COMPLETED");
        assertThat(checked.path("checkedBy").path("id").asLong()).isEqualTo(oldMentor.id());
        assertThat(checked.path("checkRemarks").asText()).isEqualTo("First check");
        assertThat(checked.path("checkedAt").asText()).isNotBlank();
        assertThat(checked.path("version").asLong()).isEqualTo(version + 1);
        assertShape(checked, true, true);
        tx.executeWithoutResult(s -> jdbc.update("update cf_project set mentor_id=? where id=?", newMentor.id(), project.id()));
        assertThat(send(oldMentor, "POST", "/api/milestones/" + id + "/check",
            check(version + 1, "Former mentor")).getStatus()).isEqualTo(404);
        JsonNode rechecked = ok(newMentor, "POST", "/api/milestones/" + id + "/check",
            check(version + 1, "Second check"));
        assertThat(rechecked.path("checkedBy").path("id").asLong()).isEqualTo(newMentor.id());
        assertThat(rechecked.path("version").asLong()).isEqualTo(version + 2);
        assertThat(jdbc.queryForObject("select count(*) from cf_milestone_history where milestone_id=? and event_type='CHECKED'",
            Integer.class, id)).isEqualTo(2);
        assertThat(jdbc.queryForList("select actor_user_id,check_remarks from cf_milestone_history " +
            "where milestone_id=? and event_type='CHECKED' order by id", id))
            .extracting(row -> row.get("check_remarks")).containsExactly("First check", "Second check");
        tx.executeWithoutResult(s -> jdbc.update("update cf_project set status='REVIEW' where id=?", project.id()));
        assertThat(send(newMentor, "POST", "/api/milestones/" + id + "/check",
            check(version + 2, "During review")).getStatus()).isEqualTo(409);
    }

    @Test void leaderChangeClearsOldCheckAndAuditSurvivesReopenRecheckAndDelete() throws Exception {
        var leader = f.session("ROLE_USER");
        var mentor = f.session("ROLE_MENTOR");
        var project = f.project(leader, mentor, "IN_PROGRESS", "2026-12-31");
        long id = completed(leader, project);
        JsonNode checked = ok(mentor, "POST", "/api/milestones/" + id + "/check", check(version(id), "Original"));
        long checkedVersion = checked.path("version").asLong();
        JsonNode edited = ok(leader, "PUT", "/api/milestones/" + id,
            change("Revised", "2026-12-02", "Correction", checkedVersion));
        assertThat(edited.path("status").asText()).isEqualTo("COMPLETED");
        assertThat(edited.path("completedBy").path("id").asLong()).isEqualTo(leader.id());
        assertShape(edited, true, false);
        assertThat(edited.path("version").asLong()).isEqualTo(checkedVersion + 1);
        assertThat(jdbc.queryForObject("select count(*) from cf_milestone_history where milestone_id=? and check_remarks='Original'",
            Integer.class, id)).isGreaterThanOrEqualTo(1);
        JsonNode checkedAgain = ok(mentor, "POST", "/api/milestones/" + id + "/check",
            check(edited.path("version").asLong(), "After edit"));
        JsonNode reopened = ok(leader, "POST", "/api/milestones/" + id + "/actions/reopen",
            action(checkedAgain.path("version").asLong(), "Rework"));
        assertThat(reopened.path("status").asText()).isEqualTo("IN_PROGRESS");
        assertShape(reopened, false, false);
        JsonNode recompleted = ok(leader, "POST", "/api/milestones/" + id + "/actions/complete",
            action(reopened.path("version").asLong(), "Recompleted"));
        assertShape(recompleted, true, false);
        assertThat(send(leader, "DELETE", "/api/milestones/" + id + "?expectedVersion=" +
            recompleted.path("version").asLong(), null).getStatus()).isEqualTo(204);
        assertThat(send(leader, "GET", "/api/milestones/" + id, null).getStatus()).isEqualTo(404);
        assertThat(jdbc.queryForObject("select count(*) from cf_milestone_history where milestone_id=? and event_type='CHECKED'",
            Integer.class, id)).isEqualTo(2);
        assertThat(jdbc.queryForObject("select count(*) from cf_milestone_history where milestone_id=? and event_type='DELETED'",
            Integer.class, id)).isEqualTo(1);
        assertThatThrownBy(() -> tx.executeWithoutResult(s -> jdbc.update(
            "update cf_milestone_history set reason='tampered' where milestone_id=?", id))).isInstanceOf(Exception.class);
        assertThatThrownBy(() -> tx.executeWithoutResult(s -> jdbc.update(
            "delete from cf_milestone_history where milestone_id=?", id))).isInstanceOf(Exception.class);
    }

    @Test void overdueIsDerivedWithoutLosingWorkStateAndListIsOrdered() throws Exception {
        var leader = f.session("ROLE_USER");
        var project = f.project(leader, null, "IN_PROGRESS", "2026-12-31");
        JsonNode future = create(leader, draft(project.id(), "Future", "2026-12-01"));
        JsonNode past = create(leader, draft(project.id(), "Past", "2026-01-02"));
        JsonNode sameDate = create(leader, draft(project.id(), "Past again", "2026-01-02"));
        assertThat(past.path("overdue").asBoolean()).isTrue();
        assertThat(past.path("status").asText()).isEqualTo("NOT_STARTED");
        assertThat(future.path("overdue").asBoolean()).isFalse();
        JsonNode list = f.body(send(leader, "GET", "/api/milestones?projectId=" + project.id(), null));
        assertThat(list.isArray()).isTrue();
        assertThat(list.size()).isEqualTo(3);
        assertThat(list.get(0).path("id").asLong()).isEqualTo(past.path("id").asLong());
        assertThat(list.get(1).path("id").asLong()).isEqualTo(sameDate.path("id").asLong());
        assertThat(list.get(2).path("id").asLong()).isEqualTo(future.path("id").asLong());
        JsonNode started = ok(leader, "POST", "/api/milestones/" + past.path("id").asLong() + "/actions/start",
            action(0, "Start late"));
        assertThat(started.path("overdue").asBoolean()).isTrue();
        JsonNode completed = ok(leader, "POST", "/api/milestones/" + past.path("id").asLong() + "/actions/complete",
            action(started.path("version").asLong(), "Complete late"));
        assertThat(completed.path("overdue").asBoolean()).isFalse();
        assertThat(completed.path("status").asText()).isEqualTo("COMPLETED");
    }

    @Test void strictInputDeadlineAndFrozenStates() throws Exception {
        var leader = f.session("ROLE_USER");
        var mentor = f.session("ROLE_MENTOR");
        var project = f.project(leader, mentor, "IN_PROGRESS", "2026-11-30");
        assertThat(send(leader, "POST", "/api/milestones", draft(project.id(), "Too late", "2026-12-01"))
            .getStatus()).isEqualTo(400);
        long id = create(leader, draft(project.id(), "Strict", "2026-11-01")).path("id").asLong();
        for (String raw : new String[] {"{}", "{\"expectedVersion\":null,\"reason\":\"x\"}",
            "{\"expectedVersion\":0.5,\"reason\":\"x\"}", "{\"expectedVersion\":\"0\",\"reason\":\"x\"}",
            "{\"expectedVersion\":-1,\"reason\":\"x\"}", "{\"expectedVersion\":0}",
            "{\"expectedVersion\":0,\"reason\":\"  \"}", "{\"expectedVersion\":0,\"reason\":\"x\",\"status\":\"COMPLETED\"}"})
            assertThat(sendRaw(leader, "POST", "/api/milestones/" + id + "/actions/start", raw).getStatus())
                .as(raw).isEqualTo(400);
        assertThat(send(leader, "POST", "/api/milestones/0/actions/start", action(0, "x")).getStatus()).isEqualTo(400);
        assertThat(send(leader, "GET", "/api/milestones/0", null).getStatus()).isEqualTo(400);
        assertThat(send(leader, "DELETE", "/api/milestones/" + id + "?expectedVersion=-1", null).getStatus())
            .isEqualTo(400);
        assertThat(send(leader, "PUT", "/api/milestones/" + id,
            change("Strict", "2026-11-01", "x", 8)).getStatus()).isEqualTo(409);
        assertThat(send(mentor, "POST", "/api/milestones/" + id + "/check", check(0, null)).getStatus())
            .isEqualTo(409);
        for (String frozen : new String[] {"SUBMITTED", "REJECTED", "REVIEW", "COMPLETED"}) {
            tx.executeWithoutResult(s -> jdbc.update("update cf_project set status=? where id=?", frozen, project.id()));
            assertThat(send(leader, "PUT", "/api/milestones/" + id,
                change("Frozen", "2026-11-01", "x", 0)).getStatus()).as(frozen).isEqualTo(409);
            assertThat(send(leader, "DELETE", "/api/milestones/" + id + "?expectedVersion=0", null)
                .getStatus()).as(frozen).isEqualTo(409);
            assertThat(send(leader, "POST", "/api/milestones", draft(project.id(), "Frozen", "2026-11-01"))
                .getStatus()).as(frozen).isEqualTo(409);
        }
    }

    @Test void rollbackRemovesStageAndHistoryTogether() throws Exception {
        var leader = f.session("ROLE_USER");
        var project = f.project(leader, null, "DRAFT", "2026-12-31");
        assertThatThrownBy(() -> tx.executeWithoutResult(s -> {
            try {
                assertThat(send(leader, "POST", "/api/milestones",
                    draft(project.id(), "Rollback", "2026-12-01")).getStatus()).isEqualTo(201);
            } catch (Exception error) { throw new AssertionError(error); }
            throw new IllegalStateException("force rollback");
        })).isInstanceOf(IllegalStateException.class).hasMessage("force rollback");
        assertThat(jdbc.queryForObject("select count(*) from cf_milestone where project_id=?", Integer.class,
            project.id())).isZero();
        assertThat(jdbc.queryForObject("select count(*) from cf_milestone_history where project_id=?", Integer.class,
            project.id())).isZero();
    }

    @Test void archivedClosedTeamStageIsReadableByAdminAndCurrentMentorOnly() throws Exception {
        var leader = f.session("ROLE_USER");
        var outsider = f.session("ROLE_USER");
        var mentor = f.session("ROLE_MENTOR");
        var admin = f.session("ROLE_ADMIN");
        var project = f.project(leader, mentor, "IN_PROGRESS", "2026-12-31");
        long id = completed(leader, project);
        // CF-08 has no closure API yet. Commit a completed aggregate and closed team that satisfy
        // the current DB invariants; this tests only the surviving read scope, not the closure workflow.
        tx.executeWithoutResult(s -> {
            jdbc.update("insert into cf_task(project_id,title,description,assignee_id,status,priority,deadline," +
                "created_by_user_id,updated_by_user_id) values (?,'Archived work','Completed result',?,'DONE'," +
                "'MEDIUM','2026-12-01',?,?)", project.id(), leader.id(), leader.id(), leader.id());
            jdbc.update("insert into cf_evaluation(project_id,mentor_id,idea_score,implementation_score,task_score," +
                "technical_score,presentation_score,total_score,feedback,created_by_user_id,updated_by_user_id) " +
                "values (?,?,10,20,15,15,10,70,'Accepted result',?,?)",
                project.id(), mentor.id(), mentor.id(), mentor.id());
            jdbc.update("update cf_project set status='COMPLETED',submission_number=1 where id=?", project.id());
            jdbc.update("update cf_team_member set left_at=now(),left_by_user_id=? where team_id=? and left_at is null",
                leader.id(), project.teamId());
            jdbc.update("update cf_team set closed_at=now(),closed_by_user_id=?,closure_reason='Projects completed' " +
                "where id=?", admin.id(), project.teamId());
            jdbc.execute("set constraints all immediate");
        });
        for (var reader : new MilestoneTestSupport.Session[] {admin, mentor}) {
            var detail = send(reader, "GET", "/api/milestones/" + id, null);
            assertThat(detail.getStatus()).isEqualTo(200);
            assertThat(f.body(detail).path("status").asText()).isEqualTo("COMPLETED");
            var list = send(reader, "GET", "/api/milestones?projectId=" + project.id(), null);
            assertThat(list.getStatus()).isEqualTo(200);
            assertThat(f.body(list).get(0).path("id").asLong()).isEqualTo(id);
        }
        for (var reader : new MilestoneTestSupport.Session[] {leader, outsider}) {
            assertThat(send(reader, "GET", "/api/milestones/" + id, null).getStatus()).isEqualTo(404);
            assertThat(send(reader, "GET", "/api/milestones?projectId=" + project.id(), null).getStatus())
                .isEqualTo(404);
        }
    }

    private long completed(MilestoneTestSupport.Session leader, MilestoneTestSupport.Project project) throws Exception {
        long id = create(leader, draft(project.id(), "To check", "2026-12-01")).path("id").asLong();
        ok(leader, "POST", "/api/milestones/" + id + "/actions/start", action(0, "Start"));
        ok(leader, "POST", "/api/milestones/" + id + "/actions/complete", action(1, "Finish"));
        return id;
    }

    private long version(long id) { return jdbc.queryForObject("select version from cf_milestone where id=?", Long.class, id); }
    private static Map<String, Object> draft(long project, String title, String deadline) {
        return Map.of("projectId", project, "title", title, "description", "Milestone description", "deadline", deadline);
    }
    private static Map<String, Object> action(long version, String reason) {
        return Map.of("expectedVersion", version, "reason", reason);
    }
    private static Map<String, Object> check(long version, String remarks) {
        Map<String, Object> value = new LinkedHashMap<>(); value.put("expectedVersion", version);
        if (remarks != null) value.put("remarks", remarks);
        return value;
    }
    private static Map<String, Object> change(String title, String deadline, String reason, long version) {
        return Map.of("title", title, "description", "Milestone description", "deadline", deadline,
            "reason", reason, "expectedVersion", version);
    }

    private JsonNode create(MilestoneTestSupport.Session user, Object payload) throws Exception {
        var response = send(user, "POST", "/api/milestones", payload);
        assertThat(response.getStatus()).isEqualTo(201);
        return f.body(response);
    }
    private JsonNode ok(MilestoneTestSupport.Session user, String method, String path, Object payload) throws Exception {
        var response = send(user, method, path, payload);
        assertThat(response.getStatus()).as(method + " " + path).isEqualTo(200);
        return f.body(response);
    }
    private MockHttpServletResponse send(MilestoneTestSupport.Session user, String method, String path, Object payload)
        throws Exception {
        return sendRaw(user, method, path, payload == null ? null : json.writeValueAsString(payload));
    }
    private MockHttpServletResponse sendRaw(MilestoneTestSupport.Session user, String method, String path, String body)
        throws Exception {
        var request = org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request(
            org.springframework.http.HttpMethod.valueOf(method), path).header("Authorization", user.authorization());
        if (body != null) request.contentType(MediaType.APPLICATION_JSON).content(body);
        return mvc.perform(request).andReturn().getResponse();
    }
    private static void assertShape(JsonNode body, boolean completed, boolean checked) {
        Set<String> required = Set.of("id", "projectId", "title", "description", "deadline", "status", "overdue",
            "version", "createdAt", "updatedAt");
        Set<String> keys = body.properties().stream().map(Map.Entry::getKey).collect(Collectors.toSet());
        assertThat(keys).containsAll(required).isSubsetOf("id", "projectId", "title", "description", "deadline", "status",
            "overdue", "version", "createdAt", "updatedAt", "completedAt", "completedBy", "checkedAt", "checkedBy",
            "checkRemarks");
        assertThat(body.path("completedAt").isMissingNode()).isEqualTo(!completed);
        assertThat(body.path("completedBy").isMissingNode()).isEqualTo(!completed);
        assertThat(body.path("checkedAt").isMissingNode()).isEqualTo(!checked);
        assertThat(body.path("checkedBy").isMissingNode()).isEqualTo(!checked);
        assertThat(body.path("checkRemarks").isMissingNode()).isEqualTo(!checked);
    }
}
