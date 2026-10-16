package com.campusflow.task;

import com.campusflow.access.Actor;
import com.campusflow.access.ProjectAccessPolicy;
import com.campusflow.domain.enumeration.*;
import com.campusflow.project.ProjectWriteGuard;
import com.campusflow.shared.ApiException;
import com.campusflow.shared.DeadlinePolicy;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.LocalDate;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class TaskService {
    enum Action { START, SUBMIT_REVIEW, APPROVE, RETURN, REOPEN }
    private static final Map<String,String> SORT_FIELDS = Map.of(
        "id", "t.id", "title", "t.title", "createdAt", "t.created_at", "updatedAt", "t.updated_at",
        "deadline", "t.deadline", "status", "t.status", "priority", "t.priority");
    private final JdbcTemplate jdbc;
    private final ProjectWriteGuard guard;
    private final ProjectAccessPolicy access;
    private final TaskHistoryWriter history;
    private final DeadlinePolicy deadlines;
    private final Clock clock;
    public TaskService(JdbcTemplate jdbc, ProjectWriteGuard guard, ProjectAccessPolicy access,
                       TaskHistoryWriter history, DeadlinePolicy deadlines, Clock clock) {
        this.jdbc = jdbc; this.guard = guard; this.access = access; this.history = history;
        this.deadlines = deadlines; this.clock = clock;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public TaskDTO create(Actor actor, TaskDraft draft) {
        var parent = guard.lockProject(draft.projectId());
        boolean candidateExists = guard.lockActorAndCandidate(actor.userId(), draft.assigneeId());
        requireWriter(actor, parent);
        guard.requireEditable(parent);
        requireCandidate(candidateExists, draft.assigneeId(), parent.id());
        requireDeadline(draft.deadline(), parent.id());
        String title = text(draft.title(), 200), description = text(draft.description(), 10000);
        long id = jdbc.queryForObject("insert into cf_task(project_id,title,description,assignee_id,status,priority,deadline," +
            "created_by_user_id,updated_by_user_id) values (?,?,?,?,'TODO',?,?,?,?) returning id", Long.class,
            parent.id(), title, description, draft.assigneeId(), draft.priority().name(), draft.deadline(),
            actor.userId(), actor.userId());
        history.write(id, parent.id(), TaskEventType.CREATED, actor.userId(), null, null, null, TaskStatus.TODO, null);
        history.write(id, parent.id(), TaskEventType.ASSIGNED, actor.userId(), null, draft.assigneeId(), null, null, null);
        return raw(id);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public TaskDTO update(Actor actor, long id, TaskUpdateRequest request) {
        var context = lockTask(actor, id, request.assigneeId());
        requireEditableTask(context.parent(), context.task());
        requireVersion(context.task(), request.expectedVersion());
        requireCandidate(context.candidateExists(), request.assigneeId(), context.parent().id());
        requireDeadline(request.deadline(), context.parent().id());
        String title = text(request.title(), 200), description = text(request.description(), 10000);
        boolean fieldsChanged = !title.equals(context.task().title()) || !description.equals(context.task().description()) ||
            request.priority() != context.task().priority() || !request.deadline().equals(context.task().deadline());
        boolean assigneeChanged = request.assigneeId() != context.task().assigneeId();
        if (!fieldsChanged && !assigneeChanged) return raw(id);
        jdbc.update("update cf_task set title=?,description=?,assignee_id=?,priority=?,deadline=?,version=version+1," +
            "updated_at=now(),updated_by_user_id=? where id=?", title, description, request.assigneeId(),
            request.priority().name(), request.deadline(), actor.userId(), id);
        if (fieldsChanged) history.write(id, context.parent().id(), TaskEventType.UPDATED, actor.userId(),
            null, null, null, null, null);
        if (assigneeChanged) history.write(id, context.parent().id(), TaskEventType.ASSIGNED, actor.userId(),
            context.task().assigneeId(), request.assigneeId(), null, null, null);
        return raw(id);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public TaskDTO assign(Actor actor, long id, TaskAssigneeRequest request) {
        var context = lockTask(actor, id, request.assigneeId());
        requireEditableTask(context.parent(), context.task());
        requireVersion(context.task(), request.expectedVersion());
        requireCandidate(context.candidateExists(), request.assigneeId(), context.parent().id());
        if (request.assigneeId() == context.task().assigneeId()) return raw(id);
        jdbc.update("update cf_task set assignee_id=?,version=version+1,updated_at=now(),updated_by_user_id=? where id=?",
            request.assigneeId(), actor.userId(), id);
        history.write(id, context.parent().id(), TaskEventType.ASSIGNED, actor.userId(),
            context.task().assigneeId(), request.assigneeId(), null, null, null);
        return raw(id);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void delete(Actor actor, long id, long expectedVersion) {
        var context = lockTask(actor, id, null);
        guard.requireEditable(context.parent());
        requireVersion(context.task(), expectedVersion);
        boolean leader = isLeader(actor, context.parent());
        if (context.task().status() != TaskStatus.TODO && context.task().status() != TaskStatus.IN_PROGRESS)
            throw ApiException.conflict("state.conflict");
        if (!leader && (context.task().status() != TaskStatus.TODO || context.task().createdByUserId() != actor.userId()))
            throw ApiException.forbidden();
        jdbc.update("update cf_task set deleted_at=?,deleted_by_user_id=?,deletion_reason=?,version=version+1," +
            "updated_at=now(),updated_by_user_id=? where id=?", java.sql.Timestamp.from(clock.instant()), actor.userId(),
            "Task deleted", actor.userId(), id);
        history.write(id, context.parent().id(), TaskEventType.DELETED, actor.userId(), null, null,
            context.task().status(), null, null);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public TaskDTO transition(Actor actor, long id, Action action, long expectedVersion, String reason) {
        var context = lockTask(actor, id, null);
        if (context.parent().status() != ProjectStatus.IN_PROGRESS) throw ApiException.conflict("state.conflict");
        requireVersion(context.task(), expectedVersion);
        TaskStatus old = context.task().status();
        boolean leader = isLeader(actor, context.parent());
        boolean assignee = context.task().assigneeId() == actor.userId();
        TaskStatus next;
        switch (action) {
            case START -> { if (!leader && !assignee) throw ApiException.forbidden(); requireStatus(old, TaskStatus.TODO); next = TaskStatus.IN_PROGRESS; }
            case SUBMIT_REVIEW -> { if (!leader && !assignee) throw ApiException.forbidden(); requireStatus(old, TaskStatus.IN_PROGRESS); next = TaskStatus.REVIEW; }
            case APPROVE -> { if (!leader) throw ApiException.forbidden(); requireStatus(old, TaskStatus.REVIEW); next = TaskStatus.DONE; }
            case RETURN -> { if (!leader) throw ApiException.forbidden(); requireStatus(old, TaskStatus.REVIEW); next = TaskStatus.IN_PROGRESS; reason = text(reason, 10000); }
            case REOPEN -> { if (!leader) throw ApiException.forbidden(); requireStatus(old, TaskStatus.DONE); next = TaskStatus.IN_PROGRESS; reason = text(reason, 10000); }
            default -> throw ApiException.conflict("state.conflict");
        }
        jdbc.update("update cf_task set status=?,version=version+1,updated_at=now(),updated_by_user_id=? where id=?",
            next.name(), actor.userId(), id);
        history.write(id, context.parent().id(), TaskEventType.STATUS_CHANGED, actor.userId(), null, null,
            old, next, reason == null ? null : reason.strip());
        return raw(id);
    }

    @Transactional(readOnly = true)
    public TaskDTO get(Actor actor, long id) {
        access.requireRead(actor, parentOf(id));
        return jdbc.query("select id from cf_task where id=? and deleted_at is null", rs -> {
            if (!rs.next()) throw ApiException.notFound();
            return raw(id);
        }, id);
    }

    @Transactional(readOnly = true)
    public List<TaskHistoryDTO> history(Actor actor, long id) {
        access.requireRead(actor, parentOf(id));
        return jdbc.query("select h.id,h.task_id,h.event_type,h.actor_id,h.previous_assignee_id,h.new_assignee_id," +
            "h.previous_status,h.new_status,h.reason,h.occurred_at,u.first_name,u.last_name " +
            "from cf_task_history h join jhi_user u on u.id=h.actor_id where h.task_id=? order by h.occurred_at,h.id",
            (rs, row) -> new TaskHistoryDTO(rs.getLong("id"), rs.getLong("task_id"),
                TaskEventType.valueOf(rs.getString("event_type")), new TaskUserSummaryDTO(rs.getLong("actor_id"),
                    safe(rs.getString("first_name")), safe(rs.getString("last_name"))),
                nullableLong(rs, "previous_assignee_id"), nullableLong(rs, "new_assignee_id"),
                nullableStatus(rs, "previous_status"), nullableStatus(rs, "new_status"), rs.getString("reason"),
                rs.getTimestamp("occurred_at").toInstant()), id);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public PageTaskDTO list(Actor actor, long projectId, int page, int size, String sort,
                            TaskStatus status, TaskPriority priority, Long assigneeId) {
        access.requireRead(actor, projectId);
        if (page < 0 || size < 1 || size > 100 || (assigneeId != null && assigneeId <= 0)) throw bad();
        String[] ordering = sort.split(",", -1);
        if (ordering.length != 2 || !SORT_FIELDS.containsKey(ordering[0]) ||
            !(ordering[1].equalsIgnoreCase("asc") || ordering[1].equalsIgnoreCase("desc"))) throw bad();
        StringBuilder where = new StringBuilder(" from cf_task t where t.project_id=? and t.deleted_at is null");
        List<Object> args = new ArrayList<>(); args.add(projectId);
        if (status != null) { where.append(" and t.status=?"); args.add(status.name()); }
        if (priority != null) { where.append(" and t.priority=?"); args.add(priority.name()); }
        if (assigneeId != null) { where.append(" and t.assignee_id=?"); args.add(assigneeId); }
        long total = jdbc.queryForObject("select count(*)" + where, Long.class, args.toArray());
        long offset = (long) page * size;
        int pages = (int) ((total + size - 1) / size);
        if (offset > Integer.MAX_VALUE) return new PageTaskDTO(List.of(), page, size, total, pages);
        String order = SORT_FIELDS.get(ordering[0]) + (ordering[1].equalsIgnoreCase("desc") ? " desc" : " asc");
        if (!ordering[0].equals("id")) order += ", t.id asc";
        List<Object> values = new ArrayList<>(args); values.add(size); values.add(offset);
        var ids = jdbc.queryForList("select t.id" + where + " order by " + order + " limit ? offset ?", Long.class, values.toArray());
        return new PageTaskDTO(ids.stream().map(this::raw).toList(), page, size, total, pages);
    }

    private record LockedTask(long id, long projectId, String title, String description, long assigneeId,
                              TaskStatus status, TaskPriority priority, LocalDate deadline, long createdByUserId, long version) {}
    private record Context(ProjectWriteGuard.LockedProject parent, LockedTask task, boolean candidateExists) {}
    private Context lockTask(Actor actor, long taskId, Long candidateId) {
        long projectId = parentOf(taskId);
        var parent = guard.lockProject(projectId);
        boolean candidateExists = candidateId == null || guard.lockActorAndCandidate(actor.userId(), candidateId);
        if (candidateId == null) guard.lockUsers(actor.userId());
        requireWriter(actor, parent);
        LockedTask child = jdbc.query("select id,project_id,title,description,assignee_id,status,priority,deadline," +
            "created_by_user_id,version,deleted_at from cf_task where id=? for update", rs -> {
                if (!rs.next() || rs.getTimestamp("deleted_at") != null || rs.getLong("project_id") != projectId)
                    throw ApiException.notFound();
                return new LockedTask(rs.getLong("id"), rs.getLong("project_id"), rs.getString("title"),
                    rs.getString("description"), rs.getLong("assignee_id"), TaskStatus.valueOf(rs.getString("status")),
                    TaskPriority.valueOf(rs.getString("priority")), rs.getDate("deadline").toLocalDate(),
                    rs.getLong("created_by_user_id"), rs.getLong("version"));
            }, taskId);
        // The parent and users are held through commit; still re-evaluate current access after the child wait.
        requireWriter(actor, parent);
        return new Context(parent, child, candidateExists);
    }
    private void requireWriter(Actor actor, ProjectWriteGuard.LockedProject parent) {
        guard.requireRead(actor, parent);
        if (actor.role() != GlobalRole.STUDENT) throw ApiException.forbidden();
        if (!access.effectiveParticipantIds(parent.id()).contains(actor.userId())) throw ApiException.forbidden();
    }
    private void requireCandidate(boolean exists, long candidateId, long projectId) {
        if (!exists || !access.effectiveParticipantIds(projectId).contains(candidateId))
            throw ApiException.conflict("state.conflict");
    }
    private void requireDeadline(LocalDate deadline, long projectId) {
        LocalDate projectDeadline = jdbc.queryForObject("select deadline from cf_project where id=?", LocalDate.class, projectId);
        if (deadline.isAfter(projectDeadline)) throw ApiException.conflict("state.conflict");
    }
    private boolean isLeader(Actor actor, ProjectWriteGuard.LockedProject parent) {
        return Boolean.TRUE.equals(jdbc.queryForObject("select exists(select 1 from cf_team_member where team_id=? " +
            "and user_id=? and role='LEADER' and left_at is null)", Boolean.class, parent.teamId(), actor.userId()));
    }
    private void requireEditableTask(ProjectWriteGuard.LockedProject parent, LockedTask task) {
        guard.requireEditable(parent);
        if (task.status() != TaskStatus.TODO && task.status() != TaskStatus.IN_PROGRESS)
            throw ApiException.conflict("state.conflict");
    }
    private static void requireStatus(TaskStatus actual, TaskStatus expected) {
        if (actual != expected) throw ApiException.conflict("state.conflict");
    }
    private static void requireVersion(LockedTask task, long expected) {
        if (task.version() != expected) throw ApiException.conflict("version.conflict");
    }
    private long parentOf(long id) {
        Long projectId = jdbc.query("select project_id from cf_task where id=?", rs -> rs.next() ? rs.getLong(1) : null, id);
        if (projectId == null) throw ApiException.notFound();
        return projectId;
    }
    private TaskDTO raw(long id) {
        return jdbc.query("select t.id,t.project_id,t.title,t.description,t.assignee_id,t.status,t.priority,t.deadline," +
            "t.created_by_user_id,t.version,t.created_at,t.updated_at,u.first_name,u.last_name from cf_task t " +
            "join jhi_user u on u.id=t.assignee_id where t.id=?", rs -> {
                if (!rs.next()) throw ApiException.notFound();
                TaskStatus status = TaskStatus.valueOf(rs.getString("status"));
                LocalDate deadline = rs.getDate("deadline").toLocalDate();
                return new TaskDTO(id, rs.getLong("project_id"), rs.getString("title"), rs.getString("description"),
                    new TaskUserSummaryDTO(rs.getLong("assignee_id"), safe(rs.getString("first_name")),
                        safe(rs.getString("last_name"))), status, TaskPriority.valueOf(rs.getString("priority")),
                    deadline, rs.getLong("created_by_user_id"), status != TaskStatus.DONE &&
                        deadlines.isOverdue(deadline, clock.instant()), rs.getLong("version"),
                    rs.getTimestamp("created_at").toInstant(), rs.getTimestamp("updated_at").toInstant());
            }, id);
    }
    private static Long nullableLong(ResultSet rs, String column) throws SQLException { return (Long) rs.getObject(column); }
    private static TaskStatus nullableStatus(ResultSet rs, String column) throws SQLException {
        String value = rs.getString(column); return value == null ? null : TaskStatus.valueOf(value);
    }
    private static String safe(String value) { return value == null ? "" : value; }
    private static String text(String value, int max) {
        if (value == null || value.strip().isEmpty() || value.strip().length() > max) throw bad();
        return value.strip();
    }
    private static ApiException bad() { return new ApiException(HttpStatus.BAD_REQUEST, "request.invalid"); }
}
