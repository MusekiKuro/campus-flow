package com.campusflow.milestone;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** Insert-only record of each stage action, including the check that a later edit may clear. */
@Component
final class MilestoneAuditWriter {
    record Snapshot(long id, long projectId, String status, Instant completedAt, Long completedByUserId,
                    Instant checkedAt, Long checkedByUserId, String checkRemarks) {}

    private final JdbcTemplate jdbc;
    private final Clock clock;
    MilestoneAuditWriter(JdbcTemplate jdbc, Clock clock) { this.jdbc = jdbc; this.clock = clock; }

    Snapshot snapshot(long milestoneId) {
        return jdbc.query("select id,project_id,status,completed_at,completed_by_user_id,checked_at," +
            "checked_by_user_id,check_remarks from cf_milestone where id=?", rs ->
                rs.next() ? map(rs) : null, milestoneId);
    }

    void write(String eventType, long actorId, String reason, Snapshot before, Snapshot after) {
        if (after == null) throw new IllegalArgumentException("Milestone audit requires resulting row");
        jdbc.update("insert into cf_milestone_history(milestone_id,project_id,event_type,actor_user_id,occurred_at," +
            "reason,previous_status,new_status,previous_completed_at,previous_completed_by_user_id," +
            "new_completed_at,new_completed_by_user_id,previous_checked_at,previous_checked_by_user_id," +
            "previous_check_remarks,checked_at,checked_by_user_id,check_remarks) " +
            "values (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
            after.id(), after.projectId(), eventType, actorId, java.sql.Timestamp.from(clock.instant()), reason,
            before == null ? null : before.status(), after.status(),
            stamp(before == null ? null : before.completedAt()), before == null ? null : before.completedByUserId(),
            stamp(after.completedAt()), after.completedByUserId(),
            stamp(before == null ? null : before.checkedAt()), before == null ? null : before.checkedByUserId(),
            before == null ? null : before.checkRemarks(),
            stamp(after.checkedAt()), after.checkedByUserId(), after.checkRemarks());
    }

    private static Snapshot map(ResultSet rs) throws SQLException {
        return new Snapshot(rs.getLong("id"), rs.getLong("project_id"), rs.getString("status"),
            instant(rs, "completed_at"), (Long) rs.getObject("completed_by_user_id"),
            instant(rs, "checked_at"), (Long) rs.getObject("checked_by_user_id"), rs.getString("check_remarks"));
    }
    private static Instant instant(ResultSet rs, String column) throws SQLException {
        var value = rs.getTimestamp(column); return value == null ? null : value.toInstant();
    }
    private static java.sql.Timestamp stamp(Instant value) {
        return value == null ? null : java.sql.Timestamp.from(value);
    }
}
