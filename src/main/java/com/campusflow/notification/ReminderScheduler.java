package com.campusflow.notification;

import com.campusflow.shared.DeadlinePolicy;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Writes date-keyed deadline reminders to the transactional notification outbox. */
@Component
public class ReminderScheduler {

    private static final String ELIGIBLE_TARGETS_SQL = """
        select 'PROJECT' as target_type, p.id as target_id, p.id as project_id, p.deadline
        from cf_project p
        join cf_team t on t.id = p.team_id
        where p.deadline = ? and p.deleted_at is null and p.status <> 'COMPLETED'
            and t.deleted_at is null and t.closed_at is null
        union all
        select 'TASK' as target_type, task.id as target_id, task.project_id, task.deadline
        from cf_task task
        join cf_project p on p.id = task.project_id
        join cf_team t on t.id = p.team_id
        where task.deadline = ? and task.deleted_at is null and task.status <> 'DONE'
            and p.deleted_at is null and t.deleted_at is null and t.closed_at is null
        union all
        select 'MILESTONE' as target_type, milestone.id as target_id, milestone.project_id, milestone.deadline
        from cf_milestone milestone
        join cf_project p on p.id = milestone.project_id
        join cf_team t on t.id = p.team_id
        where milestone.deadline = ? and milestone.deleted_at is null and milestone.status <> 'COMPLETED'
            and p.deleted_at is null and t.deleted_at is null and t.closed_at is null
        order by project_id, target_type, target_id
        """;

    private static final String INSERT_EVENT_SQL = """
        insert into cf_outbox_event(event_id, event_key, event_type, object_id, project_id, occurred_at,
            payload_json, published_at, retry_count, available_at)
        values (?, ?, 'DEADLINE_APPROACHING', ?, ?, ?,
            jsonb_build_object('source', 'REMINDER_SCHEDULER', 'targetType', ?, 'deadline', ?::text), null, 0, ?)
        on conflict (event_key) do nothing
        """;

    private final Clock clock;
    private final DeadlinePolicy deadlines;
    private final JdbcTemplate jdbc;

    public ReminderScheduler(Clock clock, DeadlinePolicy deadlines, JdbcTemplate jdbc) {
        this.clock = clock;
        this.deadlines = deadlines;
        this.jdbc = jdbc;
    }

    @Scheduled(fixedDelayString = "${campusflow.notifications.reminder-poll-interval-ms:60000}")
    @Transactional
    public void scheduledPoll() {
        scheduleDue();
    }

    @Transactional
    public int scheduleDue() {
        Instant now = clock.instant();
        LocalDate deadline = now.atZone(DeadlinePolicy.ALMATY).toLocalDate();
        Instant reminderAt = deadlines.reminderAt(deadline);
        Instant endExclusive = deadlines.endExclusive(deadline);
        if (now.isBefore(reminderAt) || !now.isBefore(endExclusive)) return 0;

        var targets = jdbc.query(ELIGIBLE_TARGETS_SQL, (rs, rowNum) -> new ReminderTarget(
            rs.getString("target_type"), rs.getLong("target_id"), rs.getLong("project_id"),
            rs.getDate("deadline").toLocalDate()), deadline, deadline, deadline);

        int inserted = 0;
        for (ReminderTarget target : targets) {
            String eventKey = "deadline:" + target.targetType() + ":" + target.targetId() + ":" + target.deadline();
            inserted += jdbc.update(INSERT_EVENT_SQL, UUID.randomUUID(), eventKey, target.targetId(), target.projectId(),
                Timestamp.from(now), target.targetType(), target.deadline().toString(), Timestamp.from(reminderAt));
        }
        return inserted;
    }

    private record ReminderTarget(String targetType, long targetId, long projectId, LocalDate deadline) {}
}
