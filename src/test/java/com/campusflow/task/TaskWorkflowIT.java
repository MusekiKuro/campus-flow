package com.campusflow.task;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

import com.campusflow.IntegrationTest;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint;
import org.springframework.http.MediaType;

@IntegrationTest
@AutoConfigureMockMvc(print = MockMvcPrint.NONE, printOnlyOnFailure = false)
class TaskWorkflowIT extends TaskTestSupport {
    @Test
    void cannotSkipReviewAndLeaderSelfReviewRequiresTwoHistoryEvents() throws Exception {
        Project p = project("IN_PROGRESS");
        long id = task(p, p.leader(), p.leader(), "TODO", "Self-review");
        assertThat(action(p.leader(), id, "approve", 0, null).getStatus()).isEqualTo(409);
        var started = action(p.leader(), id, "start", 0, null);
        assertThat(started.getStatus()).isEqualTo(200);
        assertThat(body(started).path("status").asText()).isEqualTo("IN_PROGRESS");
        var submitted = action(p.leader(), id, "submit-review", 1, null);
        assertThat(submitted.getStatus()).isEqualTo(200);
        assertThat(body(submitted).path("status").asText()).isEqualTo("REVIEW");
        var approved = action(p.leader(), id, "approve", 2, null);
        assertThat(approved.getStatus()).isEqualTo(200);
        assertThat(body(approved).path("status").asText()).isEqualTo("DONE");
        assertThat(jdbc.queryForList("select previous_status || '->' || new_status from cf_task_history " +
            "where task_id=? and event_type='STATUS_CHANGED' order by occurred_at,id", String.class, id))
            .containsExactly("TODO->IN_PROGRESS", "IN_PROGRESS->REVIEW", "REVIEW->DONE");
        var history = mvc.perform(get("/api/tasks/{id}/history", id).header("Authorization", p.leader().bearer()))
            .andReturn().getResponse();
        assertThat(history.getStatus()).isEqualTo(200);
        assertThat(body(history).size()).isEqualTo(3);
        for (var event : body(history)) {
            assertThat(event.path("actor").path("id").asLong()).isEqualTo(p.leader().id());
            assertThat(event.path("actor").properties().stream().map(Map.Entry::getKey))
                .containsExactlyInAnyOrder("id", "firstName", "lastName");
            assertThat(event.has("reason")).isFalse();
        }
        assertThat(body(approved).path("overdue").asBoolean()).isFalse();
    }

    @Test
    void assigneeSubmitsButOnlyLeaderCanApproveReturnAndReopen() throws Exception {
        Project p = project("IN_PROGRESS");
        long id = task(p, p.member(), p.member(), "TODO", "Review");
        assertThat(action(p.member(), id, "start", 0, null).getStatus()).isEqualTo(200);
        assertThat(action(p.member(), id, "submit-review", 1, null).getStatus()).isEqualTo(200);
        assertThat(action(p.member(), id, "approve", 2, null).getStatus()).isEqualTo(403);
        assertThat(action(p.leader(), id, "return", 2, " ").getStatus()).isEqualTo(400);
        var returned = action(p.leader(), id, "return", 2, "Needs work");
        assertThat(returned.getStatus()).isEqualTo(200);
        assertThat(body(returned).path("status").asText()).isEqualTo("IN_PROGRESS");
        assertThat(mvc.perform(put("/api/tasks/{id}/assignee", id).header("Authorization", p.member().bearer())
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of("assigneeId", p.leader().id(),
                "expectedVersion", 3)))).andReturn().getResponse().getStatus()).isEqualTo(200);
        assertThat(action(p.leader(), id, "submit-review", 4, null).getStatus()).isEqualTo(200);
        assertThat(action(p.leader(), id, "approve", 5, null).getStatus()).isEqualTo(200);
        assertThat(action(p.member(), id, "reopen", 6, "wrong").getStatus()).isEqualTo(403);
        assertThat(action(p.leader(), id, "reopen", 6, null).getStatus()).isEqualTo(400);
        var reopened = action(p.leader(), id, "reopen", 6, "Regression");
        assertThat(reopened.getStatus()).isEqualTo(200);
        assertThat(body(reopened).path("status").asText()).isEqualTo("IN_PROGRESS");
        assertThat(jdbc.queryForList("select reason from cf_task_history where task_id=? and reason is not null order by id",
            String.class, id)).containsExactly("Needs work", "Regression");
    }

    @Test
    void workflowRequiresStartedProjectAndCurrentActorEvenAfterLockWait() throws Exception {
        Project p = project("DRAFT");
        long id = task(p, p.leader(), p.member(), "TODO", "Only during work");
        assertThat(action(p.member(), id, "start", 0, null).getStatus()).isEqualTo(409);
        tx.executeWithoutResult(s -> jdbc.update("update cf_project set status='IN_PROGRESS' where id=?", p.id()));
        assertThat(action(p.outsider(), id, "start", 0, null).getStatus()).isEqualTo(404);
        assertThat(action(p.member(), id, "start", 0, null).getStatus()).isEqualTo(200);
        tx.executeWithoutResult(s -> jdbc.update("update jhi_user set activated=false where id=?", p.member().id()));
        assertThat(action(p.member(), id, "submit-review", 1, null).getStatus()).isEqualTo(401);
        assertThat(action(p.leader(), id, "submit-review", 1, null).getStatus()).isEqualTo(200);
    }

    @Test
    void historyIsImmutableAndSurvivesAssigneeDepartureWithoutGrantingFormerAuthorAccess() throws Exception {
        Project p = project("IN_PROGRESS");
        long id = task(p, p.member(), p.member(), "TODO", "Departing actor");
        assertThat(action(p.member(), id, "start", 0, null).getStatus()).isEqualTo(200);
        assertThat(action(p.leader(), id, "submit-review", 1, null).getStatus()).isEqualTo(200);
        assertThat(action(p.leader(), id, "approve", 2, null).getStatus()).isEqualTo(200);
        long historyId = jdbc.queryForObject("select min(id) from cf_task_history where task_id=?", Long.class, id);
        assertThatThrownBy(() -> tx.executeWithoutResult(s -> jdbc.update("update cf_task_history set reason='rewrite' where id=?", historyId)))
            .isInstanceOf(org.springframework.dao.DataAccessException.class);
        assertThatThrownBy(() -> tx.executeWithoutResult(s -> jdbc.update("delete from cf_task_history where id=?", historyId)))
            .isInstanceOf(org.springframework.dao.DataAccessException.class);
        tx.executeWithoutResult(s -> {
            jdbc.update("update cf_project_member set left_at=now(),left_by_user_id=? where project_id=? and user_id=?",
                p.leader().id(), p.id(), p.member().id());
            jdbc.update("update cf_team_member set left_at=now(),left_by_user_id=? where team_id=? and user_id=?",
                p.leader().id(), p.teamId(), p.member().id());
        });
        assertThat(mvc.perform(get("/api/tasks/{id}/history", id).header("Authorization", p.member().bearer()))
            .andReturn().getResponse().getStatus()).isEqualTo(404);
        var history = mvc.perform(get("/api/tasks/{id}/history", id).header("Authorization", p.leader().bearer()))
            .andReturn().getResponse();
        assertThat(history.getStatus()).isEqualTo(200);
        assertThat(body(history).get(0).path("actor").path("id").asLong()).isEqualTo(p.member().id());
    }

    private org.springframework.mock.web.MockHttpServletResponse action(Session actor, long id, String name, long version,
                                                                         String reason) throws Exception {
        Map<String,Object> request = new java.util.HashMap<>(); request.put("expectedVersion", version);
        if (reason != null) request.put("reason", reason);
        return mvc.perform(post("/api/tasks/{id}/actions/{name}", id, name).header("Authorization", actor.bearer())
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(request)))
            .andReturn().getResponse();
    }
}
