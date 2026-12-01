package com.campusflow.discussion;

import com.campusflow.access.Actor;
import com.campusflow.access.ProjectAccessPolicy;
import com.campusflow.domain.enumeration.GlobalRole;
import com.campusflow.domain.enumeration.ProjectStatus;
import com.campusflow.project.ProjectWriteGuard;
import com.campusflow.shared.ApiException;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CommentService {

    private final JdbcTemplate jdbc;
    private final ProjectWriteGuard writes;
    private final ProjectAccessPolicy access;
    private final Clock clock;

    public CommentService(JdbcTemplate jdbc, ProjectWriteGuard writes, ProjectAccessPolicy access, Clock clock) {
        this.jdbc = jdbc;
        this.writes = writes;
        this.access = access;
        this.clock = clock;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public List<CommentDTO> list(Actor actor, long projectId, Long taskId) {
        access.requireContentRead(actor, projectId);
        if (taskId != null) requireLiveTask(projectId, taskId, false);
        String taskFilter = taskId == null ? "c.task_id is null" : "c.task_id=?";
        if (taskId == null) {
            return jdbc.query(
                "select c.id,c.project_id,c.task_id,c.text,c.version,c.created_at,c.updated_at," +
                    "u.id author_id,u.first_name,u.last_name from cf_comment c join jhi_user u on u.id=c.author_id " +
                    "where c.project_id=? and c.deleted_at is null and " +
                    taskFilter +
                    " order by c.created_at,c.id",
                (rs, row) -> map(rs),
                projectId
            );
        }
        return jdbc.query(
            "select c.id,c.project_id,c.task_id,c.text,c.version,c.created_at,c.updated_at," +
                "u.id author_id,u.first_name,u.last_name from cf_comment c join jhi_user u on u.id=c.author_id " +
                "where c.project_id=? and c.deleted_at is null and " +
                taskFilter +
                " order by c.created_at,c.id",
            (rs, row) -> map(rs),
            projectId,
            taskId
        );
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public CommentDTO create(Actor actor, CommentRequest request) {
        ProjectWriteGuard.LockedProject project = writes.lockProject(request.projectId());
        writes.lockUsers(actor.userId());
        writes.requireRead(actor, project);
        requireNotCompleted(project.status());
        requireCommentParticipant(actor, project);
        writes.requireVersion(project, request.expectedVersion());
        if (request.taskId() != null) requireLiveTask(project.id(), request.taskId(), true);

        String text = text(request.text());
        Instant now = clock.instant();
        long id = jdbc.queryForObject(
            "insert into cf_comment(project_id,task_id,author_id,text,created_by_user_id," +
                "updated_by_user_id,created_at,updated_at) values (?,?,?,?,?,?,?,?) returning id",
            Long.class,
            project.id(),
            request.taskId(),
            actor.userId(),
            text,
            actor.userId(),
            actor.userId(),
            Timestamp.from(now),
            Timestamp.from(now)
        );
        return comment(id, project.id());
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public CommentDTO update(Actor actor, long commentId, CommentUpdateRequest request) {
        CommentIdentity identity = identity(commentId);
        ProjectWriteGuard.LockedProject project = writes.lockProject(identity.projectId());
        writes.lockUsers(actor.userId(), identity.authorId());
        writes.requireRead(actor, project);
        requireNotCompleted(project.status());
        if (identity.taskId() != null) requireLiveTask(project.id(), identity.taskId(), true);

        CommentIdentity current = lockIdentity(commentId, project.id());
        requireCommentMutation(actor, current, project.status());
        if (current.version() != request.expectedVersion()) throw ApiException.conflict("version.conflict");
        String text = text(request.text());
        int changed = jdbc.update(
            "update cf_comment set text=?,version=version+1,updated_at=?,updated_by_user_id=? " +
                "where id=? and project_id=? and version=? and deleted_at is null",
            text,
            Timestamp.from(clock.instant()),
            actor.userId(),
            commentId,
            project.id(),
            request.expectedVersion()
        );
        if (changed != 1) throw ApiException.conflict("version.conflict");
        return comment(commentId, project.id());
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void delete(Actor actor, long commentId, long expectedVersion) {
        CommentIdentity identity = identity(commentId);
        ProjectWriteGuard.LockedProject project = writes.lockProject(identity.projectId());
        writes.lockUsers(actor.userId(), identity.authorId());
        writes.requireRead(actor, project);
        requireNotCompleted(project.status());
        if (identity.taskId() != null) requireLiveTask(project.id(), identity.taskId(), true);

        CommentIdentity current = lockIdentity(commentId, project.id());
        requireCommentMutation(actor, current, project.status());
        if (current.version() != expectedVersion) throw ApiException.conflict("version.conflict");
        Instant now = clock.instant();
        String reason = actor.role() == GlobalRole.ADMIN ? "admin.moderated" : null;
        int changed = jdbc.update(
            "update cf_comment set deleted_at=?,deleted_by_user_id=?,deletion_reason=?," +
                "updated_at=?,updated_by_user_id=?,version=version+1 where id=? and project_id=? and version=? and deleted_at is null",
            Timestamp.from(now),
            actor.userId(),
            reason,
            Timestamp.from(now),
            actor.userId(),
            commentId,
            project.id(),
            expectedVersion
        );
        if (changed != 1) throw ApiException.conflict("version.conflict");
    }

    private void requireCommentParticipant(Actor actor, ProjectWriteGuard.LockedProject project) {
        if (actor.role() == GlobalRole.ADMIN) throw ApiException.forbidden();
        if (actor.role() == GlobalRole.MENTOR && !Long.valueOf(actor.userId()).equals(project.mentorId())) throw ApiException.notFound();
    }

    private void requireCommentMutation(Actor actor, CommentIdentity comment, ProjectStatus status) {
        boolean author = actor.userId() == comment.authorId() && actor.role() != GlobalRole.ADMIN;
        boolean moderator =
            actor.role() == GlobalRole.ADMIN &&
            actor.userId() != comment.authorId() &&
            status != ProjectStatus.REVIEW &&
            status != ProjectStatus.COMPLETED;
        if (!author && !moderator) throw ApiException.forbidden();
    }

    private void requireNotCompleted(ProjectStatus status) {
        if (status == ProjectStatus.COMPLETED) throw ApiException.conflict("state.conflict");
    }

    private void requireLiveTask(long projectId, long taskId, boolean lock) {
        String sql = "select id from cf_task where id=? and project_id=? and deleted_at is null" + (lock ? " for update" : "");
        Integer found = jdbc.query(sql, rs -> rs.next() ? 1 : 0, taskId, projectId);
        if (found == 0) throw ApiException.notFound();
    }

    private CommentIdentity identity(long id) {
        return jdbc.query(
            "select id,project_id,task_id,author_id,version,deleted_at from cf_comment where id=?",
            rs -> {
                if (!rs.next() || rs.getTimestamp("deleted_at") != null) throw ApiException.notFound();
                return identity(rs);
            },
            id
        );
    }

    private CommentIdentity lockIdentity(long id, long projectId) {
        return jdbc.query(
            "select id,project_id,task_id,author_id,version,deleted_at from cf_comment " +
                "where id=? and project_id=? and deleted_at is null for update",
            rs -> {
                if (!rs.next()) throw ApiException.notFound();
                return identity(rs);
            },
            id,
            projectId
        );
    }

    private static CommentIdentity identity(ResultSet rs) throws SQLException {
        return new CommentIdentity(
            rs.getLong("id"),
            rs.getLong("project_id"),
            (Long) rs.getObject("task_id"),
            rs.getLong("author_id"),
            rs.getLong("version")
        );
    }

    private CommentDTO comment(long id, long projectId) {
        return jdbc.query(
            "select c.id,c.project_id,c.task_id,c.text,c.version,c.created_at,c.updated_at," +
                "u.id author_id,u.first_name,u.last_name from cf_comment c join jhi_user u on u.id=c.author_id " +
                "where c.id=? and c.project_id=? and c.deleted_at is null",
            rs -> {
                if (!rs.next()) throw ApiException.notFound();
                return map(rs);
            },
            id,
            projectId
        );
    }

    private static CommentDTO map(ResultSet rs) throws SQLException {
        return new CommentDTO(
            rs.getLong("id"),
            rs.getLong("project_id"),
            (Long) rs.getObject("task_id"),
            new DiscussionUserDTO(rs.getLong("author_id"), safe(rs.getString("first_name")), safe(rs.getString("last_name"))),
            rs.getString("text"),
            rs.getLong("version"),
            instant(rs, "created_at"),
            instant(rs, "updated_at")
        );
    }

    private static String text(String value) {
        if (value == null || value.isBlank() || value.strip().length() > 10000) throw new ApiException(
            HttpStatus.BAD_REQUEST,
            "request.validation"
        );
        return value.strip();
    }

    private static String safe(String value) {
        return value == null ? "" : value;
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        Timestamp value = rs.getTimestamp(column);
        return value == null ? null : value.toInstant();
    }

    private record CommentIdentity(long id, long projectId, Long taskId, long authorId, long version) {}
}
