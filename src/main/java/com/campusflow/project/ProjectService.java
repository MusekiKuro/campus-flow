package com.campusflow.project;

import com.campusflow.access.Actor;
import com.campusflow.access.ProjectAccessPolicy;
import com.campusflow.domain.enumeration.GlobalRole;
import com.campusflow.domain.enumeration.ProjectEventType;
import com.campusflow.domain.enumeration.ProjectStatus;
import com.campusflow.shared.ApiException;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ProjectService {
    private final JdbcTemplate jdbc;
    private final ProjectWriteGuard guard;
    private final ProjectAccessPolicy access;
    private final Clock clock;

    public ProjectService(JdbcTemplate jdbc, ProjectWriteGuard guard, ProjectAccessPolicy access, Clock clock) {
        this.jdbc = jdbc; this.guard = guard; this.access = access; this.clock = clock;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ProjectDTO create(Actor actor, ProjectDraft draft) {
        guard.lockOpenTeam(draft.teamId());
        guard.lockUsers(actor.userId());
        guard.requireCurrent(actor);
        if (actor.role() != GlobalRole.STUDENT) throw ApiException.forbidden();
        Boolean leader = jdbc.queryForObject("select exists(select 1 from cf_team_member " +
            "where team_id=? and user_id=? and role='LEADER' and left_at is null)", Boolean.class, draft.teamId(), actor.userId());
        if (!Boolean.TRUE.equals(leader)) throw ApiException.notFound();
        String title = text(draft.title(), 200), description = text(draft.description(), 10000);
        dates(draft.startDate(), draft.deadline());
        guard.lockActiveCategory(draft.categoryId());
        long id = jdbc.queryForObject("insert into cf_project(team_id,category_id,title,description,status,start_date,deadline," +
            "submission_number,problem_flag,created_by_user_id,updated_by_user_id) values (?,?,?,?,'DRAFT',?,?,0,false,?,?) returning id",
            Long.class, draft.teamId(), draft.categoryId(), title, description, draft.startDate(), draft.deadline(), actor.userId(), actor.userId());
        historyEvent(id, ProjectEventType.CREATED, actor.userId(), null, ProjectStatus.DRAFT, null);
        return raw(id);
    }

    @Transactional(readOnly = true)
    public ProjectDTO get(Actor actor, long projectId) {
        access.requireRead(actor, projectId);
        return raw(projectId);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ProjectDTO update(Actor actor, long projectId, ProjectUpdateRequest request) {
        var p = guard.lockProject(projectId);
        guard.lockUsers(actor.userId());
        guard.requireLeader(actor, p);
        guard.requireVersion(p, request.expectedVersion());
        guard.requireEditable(p);
        String title = text(request.title(), 200), description = text(request.description(), 10000);
        dates(request.startDate(), request.deadline());
        if (p.categoryId() != request.categoryId()) guard.lockActiveCategory(request.categoryId());
        Boolean childrenFit = jdbc.queryForObject("select not exists(select 1 from cf_task where project_id=? and deleted_at is null and deadline>?) " +
            "and not exists(select 1 from cf_milestone where project_id=? and deleted_at is null and deadline>?)",
            Boolean.class, projectId, request.deadline(), projectId, request.deadline());
        if (!Boolean.TRUE.equals(childrenFit)) throw ApiException.conflict("state.conflict");
        jdbc.update("update cf_project set title=?,description=?,category_id=?,start_date=?,deadline=?,version=version+1," +
            "updated_at=now(),updated_by_user_id=? where id=?", title, description, request.categoryId(), request.startDate(),
            request.deadline(), actor.userId(), projectId);
        historyEvent(projectId, ProjectEventType.UPDATED, actor.userId(), p.status(), p.status(), null);
        return raw(projectId);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void delete(Actor actor, long projectId, long expectedVersion, String reason) {
        var p = guard.lockProject(projectId);
        guard.lockUsers(actor.userId());
        guard.requireRead(actor, p);
        if (actor.role() != GlobalRole.ADMIN) guard.requireLeader(actor, p);
        if (p.status() == ProjectStatus.COMPLETED || p.status() == ProjectStatus.REVIEW)
            throw ApiException.conflict("state.conflict");
        String safeReason = null;
        if (actor.role() == GlobalRole.ADMIN) safeReason = text(reason, 10000);
        else {
            if (p.status() != ProjectStatus.DRAFT && p.status() != ProjectStatus.REJECTED)
                throw ApiException.conflict("state.conflict");
            if (reason != null && !reason.isBlank()) safeReason = text(reason, 10000);
        }
        guard.requireVersion(p, expectedVersion);
        Instant now = clock.instant();
        // The deferred FK invariant forbids active project members on a deleted project.
        jdbc.update("update cf_project_member set left_at=?,left_by_user_id=?,updated_at=now(),updated_by_user_id=?,version=version+1 " +
            "where project_id=? and left_at is null", java.sql.Timestamp.from(now), actor.userId(), actor.userId(), projectId);
        jdbc.update("update cf_project set deleted_at=?,deleted_by_user_id=?,deletion_reason=?,updated_at=now()," +
            "updated_by_user_id=?,version=version+1 where id=?", java.sql.Timestamp.from(now), actor.userId(), safeReason, actor.userId(), projectId);
        historyEvent(projectId, ProjectEventType.DELETED, actor.userId(), p.status(), p.status(), safeReason);
    }

    @Transactional(readOnly = true)
    public List<ProjectHistoryDTO> history(Actor actor, long projectId) {
        access.requireRead(actor, projectId);
        return jdbc.query("select h.id,h.project_id,h.event_type,h.reason,h.occurred_at," +
            "u.id actor_id,u.first_name,u.last_name from cf_project_history h join jhi_user u on u.id=h.actor_id " +
            "where h.project_id=? order by h.occurred_at,h.id", (rs, row) ->
                new ProjectHistoryDTO(rs.getLong("id"), rs.getLong("project_id"),
                    ProjectEventType.valueOf(rs.getString("event_type")),
                    new UserSummaryDTO(rs.getLong("actor_id"), safe(rs.getString("first_name")), safe(rs.getString("last_name"))),
                    rs.getString("reason"), instant(rs, "occurred_at")), projectId);
    }

    long historyEvent(long projectId, ProjectEventType type, long actorId, ProjectStatus previous,
                      ProjectStatus next, String reason) {
        return jdbc.queryForObject("insert into cf_project_history(project_id,event_type,actor_id,previous_status,new_status," +
            "reason,occurred_at,created_by_user_id,updated_by_user_id) values (?,?,?,?,?,?,?,?,?) returning id",
            Long.class, projectId, type.name(), actorId, previous == null ? null : previous.name(),
            next == null ? null : next.name(), reason, java.sql.Timestamp.from(clock.instant()), actorId, actorId);
    }

    ProjectDTO raw(long projectId) {
        return jdbc.query("select id,team_id,category_id,mentor_id,title,description,status,start_date,deadline," +
            "created_by_user_id,problem_flag,problem_reason,problem_by_user_id,problem_at,submission_number," +
            "last_submitted_at,version,created_at,updated_at from cf_project where id=?", rs ->
            rs.next() ? map(rs) : null, projectId);
    }

    private static ProjectDTO map(ResultSet rs) throws SQLException {
        return new ProjectDTO(rs.getLong("id"), rs.getLong("team_id"), rs.getLong("category_id"),
            (Long) rs.getObject("mentor_id"), rs.getString("title"), rs.getString("description"),
            ProjectStatus.valueOf(rs.getString("status")), rs.getDate("start_date").toLocalDate(),
            rs.getDate("deadline").toLocalDate(), (Long) rs.getObject("created_by_user_id"),
            rs.getBoolean("problem_flag"), rs.getString("problem_reason"), (Long) rs.getObject("problem_by_user_id"),
            instant(rs, "problem_at"), rs.getInt("submission_number"), instant(rs, "last_submitted_at"),
            rs.getLong("version"), instant(rs, "created_at"), instant(rs, "updated_at"));
    }

    static String text(String value, int max) {
        if (value == null || value.isBlank() || value.strip().length() > max)
            throw new ApiException(HttpStatus.BAD_REQUEST, "request.validation");
        return value.strip();
    }

    static void dates(LocalDate start, LocalDate deadline) {
        if (start == null || deadline == null || start.isAfter(deadline))
            throw new ApiException(HttpStatus.BAD_REQUEST, "request.validation");
    }

    static String safe(String value) { return value == null ? "" : value; }
    static Instant instant(ResultSet rs, String key) throws SQLException {
        var value = rs.getTimestamp(key); return value == null ? null : value.toInstant();
    }
}
