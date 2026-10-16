package com.campusflow.task;

import com.campusflow.domain.enumeration.TaskEventType;
import com.campusflow.domain.enumeration.TaskStatus;
import com.campusflow.notification.BusinessEvent;
import com.campusflow.notification.DomainEvents;
import java.time.Clock;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** Immutable history and assignment outbox are written in the caller's transaction. */
@Component
class TaskHistoryWriter {
    private final JdbcTemplate jdbc;
    private final DomainEvents events;
    private final Clock clock;
    TaskHistoryWriter(JdbcTemplate jdbc, DomainEvents events, Clock clock) {
        this.jdbc = jdbc; this.events = events; this.clock = clock;
    }
    long write(long taskId, long projectId, TaskEventType type, long actorId,
               Long previousAssigneeId, Long newAssigneeId, TaskStatus previousStatus, TaskStatus newStatus, String reason) {
        long id = jdbc.queryForObject("insert into cf_task_history(task_id,event_type,actor_id,previous_assignee_id," +
            "new_assignee_id,previous_status,new_status,reason,occurred_at,created_by_user_id,updated_by_user_id) " +
            "values (?,?,?,?,?,?,?,?,?,?,?) returning id", Long.class, taskId, type.name(), actorId,
            previousAssigneeId, newAssigneeId, previousStatus == null ? null : previousStatus.name(),
            newStatus == null ? null : newStatus.name(), reason, java.sql.Timestamp.from(clock.instant()), actorId, actorId);
        if (type == TaskEventType.ASSIGNED) {
            events.record(BusinessEvent.create("task:" + taskId + ":history:" + id + ":assigned", "TASK_ASSIGNED",
                id, projectId, new BusinessEvent.Payload(actorId, newAssigneeId, "task.assigned"), clock));
        }
        return id;
    }
}
