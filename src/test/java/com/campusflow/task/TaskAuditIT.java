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
class TaskAuditIT extends TaskTestSupport {
    @Test
    void firstAndLaterAssignmentUseHistoryIdsAndSubjectInDurableOutbox() throws Exception {
        Project p = project("DRAFT");
        var created = mvc.perform(post("/api/tasks").header("Authorization", p.leader().bearer())
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(draft(p.id(), p.member().id()))))
            .andReturn().getResponse();
        assertThat(created.getStatus()).isEqualTo(201);
        long id = body(created).path("id").asLong();
        var rows = jdbc.queryForList("select id,event_type,actor_id,previous_assignee_id,new_assignee_id from cf_task_history " +
            "where task_id=? order by occurred_at,id", id);
        assertThat(rows).hasSize(2);
        assertThat(rows.get(0)).containsEntry("event_type", "CREATED").containsEntry("actor_id", p.leader().id());
        assertThat(rows.get(1)).containsEntry("event_type", "ASSIGNED").containsEntry("actor_id", p.leader().id())
            .containsEntry("new_assignee_id", p.member().id());
        assertOutbox(p.id(), ((Number) rows.get(1).get("id")).longValue(), p.leader().id(), p.member().id());
        var changed = mvc.perform(put("/api/tasks/{id}/assignee", id).header("Authorization", p.leader().bearer())
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of("assigneeId", p.leader().id(),
                "expectedVersion", 0)))).andReturn().getResponse();
        assertThat(changed.getStatus()).isEqualTo(200);
        var reassignment = jdbc.queryForMap("select id,actor_id,previous_assignee_id,new_assignee_id from cf_task_history " +
            "where task_id=? and event_type='ASSIGNED' order by id desc limit 1", id);
        assertThat(reassignment).containsEntry("actor_id", p.leader().id())
            .containsEntry("previous_assignee_id", p.member().id()).containsEntry("new_assignee_id", p.leader().id());
        assertOutbox(p.id(), ((Number) reassignment.get("id")).longValue(), p.leader().id(), p.leader().id());
        assertThat(jdbc.queryForObject("select count(distinct event_key) from cf_outbox_event where project_id=? " +
            "and event_type='TASK_ASSIGNED'", Integer.class, p.id())).isEqualTo(2);
    }

    @Test
    void outerTransactionRollbackRemovesTaskHistoryAndOutboxTogether() throws Exception {
        Project p = project("DRAFT");
        long beforeTasks = jdbc.queryForObject("select count(*) from cf_task where project_id=?", Long.class, p.id());
        assertThatThrownBy(() -> tx.executeWithoutResult(s -> {
            try {
                var response = mvc.perform(post("/api/tasks").header("Authorization", p.leader().bearer())
                    .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(draft(p.id(), p.member().id()))))
                    .andReturn().getResponse();
                assertThat(response.getStatus()).isEqualTo(201);
            } catch (Exception ex) { throw new RuntimeException(ex); }
            throw new IllegalStateException("force rollback after recorded outbox");
        })).isInstanceOf(IllegalStateException.class);
        assertThat(jdbc.queryForObject("select count(*) from cf_task where project_id=?", Long.class, p.id())).isEqualTo(beforeTasks);
        assertThat(jdbc.queryForObject("select count(*) from cf_task_history h join cf_task t on t.id=h.task_id " +
            "where t.project_id=?", Long.class, p.id())).isZero();
        assertThat(jdbc.queryForObject("select count(*) from cf_outbox_event where project_id=? and event_type='TASK_ASSIGNED'",
            Long.class, p.id())).isZero();
    }

    @Test
    void unchangedPutAndSameAssigneeDoNotBumpVersionOrWriteHistoryOrOutbox() throws Exception {
        Project p = project("DRAFT");
        var created = mvc.perform(post("/api/tasks").header("Authorization", p.leader().bearer())
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(draft(p.id(), p.leader().id()))))
            .andReturn().getResponse();
        assertThat(created.getStatus()).isEqualTo(201);
        long id = body(created).path("id").asLong();
        var same = Map.of("title", "Task title", "description", "Description", "assigneeId", p.leader().id(),
            "priority", "HIGH", "deadline", "2026-11-30", "expectedVersion", 0);
        var updated = mvc.perform(put("/api/tasks/{id}", id).header("Authorization", p.leader().bearer())
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(same)))
            .andReturn().getResponse();
        assertThat(updated.getStatus()).isEqualTo(200);
        assertThat(body(updated).path("version").asLong()).isZero();
        var assigned = mvc.perform(put("/api/tasks/{id}/assignee", id).header("Authorization", p.leader().bearer())
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of("assigneeId", p.leader().id(),
                "expectedVersion", 0)))).andReturn().getResponse();
        assertThat(assigned.getStatus()).isEqualTo(200);
        assertThat(body(assigned).path("version").asLong()).isZero();
        assertThat(jdbc.queryForObject("select count(*) from cf_task_history where task_id=?", Integer.class, id)).isEqualTo(2);
        assertThat(jdbc.queryForObject("select count(*) from cf_outbox_event where project_id=? and event_type='TASK_ASSIGNED'",
            Integer.class, p.id())).isEqualTo(1);
    }

    private void assertOutbox(long projectId, long historyId, long actorId, long subjectId) {
        var row = jdbc.queryForMap("select event_key,object_id,project_id,payload_json::text payload from cf_outbox_event " +
            "where event_type='TASK_ASSIGNED' and object_id=?", historyId);
        assertThat(row.get("event_key").toString()).contains("task:").contains("history:" + historyId);
        assertThat(((Number) row.get("object_id")).longValue()).isEqualTo(historyId);
        assertThat(((Number) row.get("project_id")).longValue()).isEqualTo(projectId);
        assertThat(row.get("payload").toString()).contains("\"actorId\": " + actorId)
            .contains("\"subjectUserId\": " + subjectId);
    }
}
