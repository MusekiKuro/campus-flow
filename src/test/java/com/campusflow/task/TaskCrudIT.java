package com.campusflow.task;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

import com.campusflow.IntegrationTest;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint;
import org.springframework.http.MediaType;

@IntegrationTest
@AutoConfigureMockMvc(print = MockMvcPrint.NONE, printOnlyOnFailure = false)
class TaskCrudIT extends TaskTestSupport {
    @Test
    void effectiveProjectParticipantCanCreateAndAssignIncludingImplicitLeader() throws Exception {
        Project p = project("DRAFT");
        var hidden = mvc.perform(post("/api/tasks").header("Authorization", p.outsider().bearer())
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(draft(p.id(), p.member().id()))))
            .andReturn().getResponse();
        assertThat(hidden.getStatus()).isEqualTo(404);
        var created = mvc.perform(post("/api/tasks").header("Authorization", p.member().bearer())
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(draft(p.id(), p.leader().id()))))
            .andReturn().getResponse();
        assertThat(created.getStatus()).isEqualTo(201);
        var body = body(created);
        assertThat(body.path("status").asText()).isEqualTo("TODO");
        assertThat(body.path("assignee").path("id").asLong()).isEqualTo(p.leader().id());
        assertThat(body.path("createdByUserId").asLong()).isEqualTo(p.member().id());
        assertThat(body.properties().stream().map(Map.Entry::getKey)).containsExactlyInAnyOrder(
            "id", "projectId", "title", "description", "assignee", "status", "priority", "deadline",
            "createdByUserId", "overdue", "version", "createdAt", "updatedAt");
        assertThat(body.path("assignee").properties().stream().map(Map.Entry::getKey))
            .containsExactlyInAnyOrder("id", "firstName", "lastName");
        long id = body.path("id").asLong();
        assertThat(jdbc.queryForList("select event_type from cf_task_history where task_id=? order by occurred_at,id", String.class, id))
            .containsExactly("CREATED", "ASSIGNED");
        assertThat(jdbc.queryForObject("select count(*) from cf_outbox_event where event_type='TASK_ASSIGNED' and object_id in " +
            "(select id from cf_task_history where task_id=? and event_type='ASSIGNED')", Integer.class, id)).isEqualTo(1);
    }

    @Test
    void onlyCurrentEffectiveParticipantCanBeAssignedAndForbiddenActorGetsNoCandidateOracle() throws Exception {
        Project p = project("DRAFT");
        long task = task(p, p.leader(), p.leader(), "TODO", "Assignment");
        Session mentor = session("ROLE_MENTOR"), blocked = session("ROLE_USER"), otherTeam = session("ROLE_USER");
        tx.executeWithoutResult(s -> {
            jdbc.update("update cf_project set mentor_id=? where id=?", mentor.id(), p.id());
            jdbc.update("insert into cf_team_member(team_id,user_id,role,joined_at) values (?,?,'MEMBER',now())", p.teamId(), blocked.id());
            jdbc.update("insert into cf_team_member(team_id,user_id,role,joined_at) values (?,?,'MEMBER',now())", p.teamId(), otherTeam.id());
            jdbc.update("insert into cf_project_member(project_id,user_id,joined_at) values (?,?,now())", p.id(), blocked.id());
            jdbc.update("update jhi_user set activated=false where id=?", blocked.id());
        });
        for (long candidate : new long[]{p.member().id(), Long.MAX_VALUE}) {
            var response = mvc.perform(put("/api/tasks/{id}/assignee", task).header("Authorization", mentor.bearer())
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of("assigneeId", candidate,
                    "expectedVersion", 0)))).andReturn().getResponse();
            assertThat(response.getStatus()).isEqualTo(403);
        }
        for (long candidate : new long[]{p.outsider().id(), blocked.id(), otherTeam.id(), mentor.id(), Long.MAX_VALUE}) {
            var response = mvc.perform(put("/api/tasks/{id}/assignee", task).header("Authorization", p.leader().bearer())
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of("assigneeId", candidate,
                    "expectedVersion", 0)))).andReturn().getResponse();
            assertThat(response.getStatus()).isEqualTo(409);
        }
        var accepted = mvc.perform(put("/api/tasks/{id}/assignee", task).header("Authorization", p.leader().bearer())
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of("assigneeId", p.member().id(),
                "expectedVersion", 0)))).andReturn().getResponse();
        assertThat(accepted.getStatus()).isEqualTo(200);
        assertThat(body(accepted).path("assignee").path("id").asLong()).isEqualTo(p.member().id());
        assertThat(jdbc.queryForList("select event_type from cf_task_history where task_id=? order by id", String.class, task))
            .containsExactly("ASSIGNED");
    }

    @Test
    void membersEditTodoAndInProgressButReviewDoneAndFrozenProjectReject() throws Exception {
        Project p = project("DRAFT");
        for (String status : new String[]{"TODO", "IN_PROGRESS"}) {
            long id = task(p, p.leader(), p.leader(), status, "Before");
            var response = mvc.perform(put("/api/tasks/{id}", id).header("Authorization", p.member().bearer())
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(update(p.member().id(), 0))))
                .andReturn().getResponse();
            assertThat(response.getStatus()).isEqualTo(200);
            assertThat(body(response).path("version").asLong()).isEqualTo(1);
            assertThat(jdbc.queryForList("select event_type from cf_task_history where task_id=? order by id", String.class, id))
                .containsExactly("UPDATED", "ASSIGNED");
            assertThat(mvc.perform(put("/api/tasks/{id}", id).header("Authorization", p.member().bearer())
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(update(p.member().id(), 0))))
                .andReturn().getResponse().getStatus()).isEqualTo(409);
        }
        for (String status : new String[]{"REVIEW", "DONE"}) {
            long id = task(p, p.leader(), p.member(), status, status);
            assertThat(mvc.perform(put("/api/tasks/{id}", id).header("Authorization", p.leader().bearer())
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(update(p.leader().id(), 0))))
                .andReturn().getResponse().getStatus()).isEqualTo(409);
            assertThat(mvc.perform(delete("/api/tasks/{id}", id).param("expectedVersion", "0")
                .header("Authorization", p.leader().bearer())).andReturn().getResponse().getStatus()).isEqualTo(409);
        }
        long draftTask = task(p, p.leader(), p.leader(), "TODO", "Freeze");
        for (String status : new String[]{"SUBMITTED", "REJECTED", "REVIEW", "COMPLETED"}) {
            tx.executeWithoutResult(s -> jdbc.update("update cf_project set status=? where id=?", status, p.id()));
            assertThat(mvc.perform(put("/api/tasks/{id}", draftTask).header("Authorization", p.leader().bearer())
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(update(p.leader().id(), 0))))
                .andReturn().getResponse().getStatus()).isEqualTo(409);
        }
    }

    @Test
    void authorCanDeleteOwnTodoOnlyLeaderCanDeleteInProgressAndHistorySurvives() throws Exception {
        Project p = project("IN_PROGRESS");
        long own = task(p, p.member(), p.leader(), "TODO", "Own");
        long other = task(p, p.leader(), p.member(), "TODO", "Other");
        long progress = task(p, p.member(), p.member(), "IN_PROGRESS", "Progress");
        assertThat(mvc.perform(delete("/api/tasks/{id}", other).param("expectedVersion", "0")
            .header("Authorization", p.member().bearer())).andReturn().getResponse().getStatus()).isEqualTo(403);
        assertThat(mvc.perform(delete("/api/tasks/{id}", progress).param("expectedVersion", "0")
            .header("Authorization", p.member().bearer())).andReturn().getResponse().getStatus()).isEqualTo(403);
        assertThat(mvc.perform(delete("/api/tasks/{id}", own).param("expectedVersion", "0")
            .header("Authorization", p.member().bearer())).andReturn().getResponse().getStatus()).isEqualTo(204);
        assertThat(mvc.perform(get("/api/tasks/{id}", own).header("Authorization", p.leader().bearer()))
            .andReturn().getResponse().getStatus()).isEqualTo(404);
        assertThat(jdbc.queryForObject("select deleted_at is not null from cf_task where id=?", Boolean.class, own)).isTrue();
        assertThat(jdbc.queryForList("select event_type from cf_task_history where task_id=?", String.class, own))
            .containsExactly("DELETED");
        assertThat(mvc.perform(delete("/api/tasks/{id}", progress).param("expectedVersion", "0")
            .header("Authorization", p.leader().bearer())).andReturn().getResponse().getStatus()).isEqualTo(204);
    }

    @Test
    void malformedVersionsPathsAndUnknownFieldsAreBadRequest() throws Exception {
        Project p = project("DRAFT");
        long id = task(p, p.leader(), p.leader(), "TODO", "Validation");
        for (Object invalid : new Object[]{null, -1, 0.5, "0"}) {
            var request = new HashMap<>(update(p.leader().id(), 0)); request.put("expectedVersion", invalid);
            assertThat(mvc.perform(put("/api/tasks/{id}", id).header("Authorization", p.leader().bearer())
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(request)))
                .andReturn().getResponse().getStatus()).isEqualTo(400);
        }
        for (String invalid : new String[]{"-1", "garbage"})
            assertThat(mvc.perform(delete("/api/tasks/{id}", id).param("expectedVersion", invalid)
                .header("Authorization", p.leader().bearer())).andReturn().getResponse().getStatus()).isEqualTo(400);
        assertThat(mvc.perform(get("/api/tasks/{id}", 0).header("Authorization", p.leader().bearer()))
            .andReturn().getResponse().getStatus()).isEqualTo(400);
        var overpost = new HashMap<>(update(p.leader().id(), 0)); overpost.put("status", "DONE");
        assertThat(mvc.perform(put("/api/tasks/{id}", id).header("Authorization", p.leader().bearer())
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(overpost)))
            .andReturn().getResponse().getStatus()).isEqualTo(400);
        overpost.remove("status"); overpost.put("projectId", p.id());
        assertThat(mvc.perform(put("/api/tasks/{id}", id).header("Authorization", p.leader().bearer())
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(overpost)))
            .andReturn().getResponse().getStatus()).isEqualTo(400);
        assertThat(jdbc.queryForObject("select version from cf_task where id=?", Long.class, id)).isZero();
    }
    @Test
    void createAndOrdinaryUpdateHideCandidateExistenceUntilPermissionGate() throws Exception {
        Project p = project("DRAFT");
        Session mentor = session("ROLE_MENTOR");
        tx.executeWithoutResult(s -> jdbc.update("update cf_project set mentor_id=? where id=?", mentor.id(), p.id()));
        long id = task(p, p.leader(), p.leader(), "TODO", "Oracle");
        for (long candidate : new long[]{p.member().id(), Long.MAX_VALUE}) {
            var draft = new HashMap<>(draft(p.id(), candidate));
            assertThat(mvc.perform(post("/api/tasks").header("Authorization", mentor.bearer())
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(draft)))
                .andReturn().getResponse().getStatus()).isEqualTo(403);
            assertThat(mvc.perform(post("/api/tasks").header("Authorization", p.outsider().bearer())
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(draft)))
                .andReturn().getResponse().getStatus()).isEqualTo(404);
            assertThat(mvc.perform(put("/api/tasks/{id}", id).header("Authorization", mentor.bearer())
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(update(candidate, 0))))
                .andReturn().getResponse().getStatus()).isEqualTo(403);
            assertThat(mvc.perform(put("/api/tasks/{id}", id).header("Authorization", p.outsider().bearer())
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(update(candidate, 0))))
                .andReturn().getResponse().getStatus()).isEqualTo(404);
        }
        assertThat(mvc.perform(post("/api/tasks").header("Authorization", p.leader().bearer())
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(draft(p.id(), Long.MAX_VALUE))))
            .andReturn().getResponse().getStatus()).isEqualTo(409);
        assertThat(mvc.perform(put("/api/tasks/{id}", id).header("Authorization", p.leader().bearer())
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(update(Long.MAX_VALUE, 0))))
            .andReturn().getResponse().getStatus()).isEqualTo(409);
    }

    @Test
    void linkedCandidateCannotBeRoleChangedOrDeletedByAdmin() throws Exception {
        Project p = project("IN_PROGRESS");
        Session admin = session("ROLE_ADMIN");
        long id = task(p, p.leader(), p.member(), "TODO", "Protected assignment");
        String email = jdbc.queryForObject("select email from jhi_user where id=?", String.class, p.member().id());
        var roleChange = Map.of("firstName", "Task", "lastName", "Tester", "email", email,
            "role", "MENTOR", "preferredLocale", "en", "enabled", true, "expectedVersion", 0);
        assertThat(mvc.perform(put("/api/admin/users/{id}", p.member().id())
            .header("Authorization", admin.bearer()).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsBytes(roleChange))).andReturn().getResponse().getStatus()).isEqualTo(409);
        assertThat(mvc.perform(delete("/api/admin/users/{id}", p.member().id()).param("expectedVersion", "0")
            .header("Authorization", admin.bearer())).andReturn().getResponse().getStatus()).isEqualTo(409);
        assertThat(jdbc.queryForObject("select assignee_id from cf_task where id=?", Long.class, id)).isEqualTo(p.member().id());
        assertThat(jdbc.queryForObject("select count(*) from cf_task_history where task_id=?", Integer.class, id)).isZero();
        assertThat(jdbc.queryForObject("select count(*) from cf_outbox_event where project_id=? and event_type='TASK_ASSIGNED'",
            Integer.class, p.id())).isZero();
    }

}
