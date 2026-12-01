package com.campusflow.milestone;

import com.campusflow.access.Actor;
import com.campusflow.access.ProjectAccessPolicy;
import com.campusflow.domain.enumeration.GlobalRole;
import com.campusflow.domain.enumeration.MilestoneStatus;
import com.campusflow.domain.enumeration.ProjectStatus;
import com.campusflow.project.ProjectWriteGuard;
import com.campusflow.shared.ApiException;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class MilestoneService {

    private static final ZoneId ALMATY = ZoneId.of("Asia/Almaty");
    private final JdbcTemplate jdbc;
    private final ProjectWriteGuard guard;
    private final ProjectAccessPolicy access;
    private final MilestoneAuditWriter audit;
    private final Clock clock;

    public MilestoneService(
        JdbcTemplate jdbc,
        ProjectWriteGuard guard,
        ProjectAccessPolicy access,
        MilestoneAuditWriter audit,
        Clock clock
    ) {
        this.jdbc = jdbc;
        this.guard = guard;
        this.access = access;
        this.audit = audit;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<MilestoneDTO> list(Actor actor, long projectId) {
        access.requireRead(actor, projectId);
        return jdbc.query(
            "select m.*, completed.first_name completed_first, completed.last_name completed_last," +
                "checked.first_name checked_first, checked.last_name checked_last from cf_milestone m " +
                "left join jhi_user completed on completed.id=m.completed_by_user_id " +
                "left join jhi_user checked on checked.id=m.checked_by_user_id " +
                "where m.project_id=? and m.deleted_at is null order by m.deadline,m.id",
            (rs, index) -> map(rs),
            projectId
        );
    }

    @Transactional(readOnly = true)
    public MilestoneDTO get(Actor actor, long milestoneId) {
        long projectId = parentId(milestoneId);
        access.requireRead(actor, projectId);
        MilestoneDTO value = raw(milestoneId);
        if (value == null) throw ApiException.notFound();
        return value;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public MilestoneDTO create(Actor actor, MilestoneDraft draft) {
        var project = guard.lockProject(draft.projectId());
        guard.lockUsers(actor.userId());
        guard.requireLeader(actor, project);
        guard.requireEditable(project);
        String title = text(draft.title(), 200),
            description = text(draft.description(), 10000);
        deadline(project.id(), draft.deadline());
        long id = jdbc.queryForObject(
            "insert into cf_milestone(project_id,title,description,deadline,status," +
                "created_by_user_id,updated_by_user_id) values (?,?,?,?,'NOT_STARTED',?,?) returning id",
            Long.class,
            project.id(),
            title,
            description,
            draft.deadline(),
            actor.userId(),
            actor.userId()
        );
        audit.write("CREATED", actor.userId(), null, null, audit.snapshot(id));
        return raw(id);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public MilestoneDTO change(Actor actor, long id, MilestoneChangeRequest request) {
        Locked value = lockForWrite(actor, id, true);
        guard.requireEditable(value.project());
        requireVersion(value.version(), request.expectedVersion());
        String title = text(request.title(), 200),
            description = text(request.description(), 10000);
        String reason = text(request.reason(), 10000);
        deadline(value.project().id(), request.deadline());
        boolean changed =
            !title.equals(value.title()) || !description.equals(value.description()) || !request.deadline().equals(value.deadline());
        if (!changed) return raw(id);
        jdbc.update(
            "update cf_milestone set title=?,description=?,deadline=?,checked_at=null,checked_by_user_id=null," +
                "check_remarks=null,version=version+1,updated_at=?,updated_by_user_id=? where id=?",
            title,
            description,
            request.deadline(),
            stamp(clock.instant()),
            actor.userId(),
            id
        );
        audit.write("UPDATED", actor.userId(), reason, value.snapshot(), audit.snapshot(id));
        return raw(id);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void delete(Actor actor, long id, long expectedVersion) {
        Locked value = lockForWrite(actor, id, true);
        guard.requireEditable(value.project());
        requireVersion(value.version(), expectedVersion);
        Instant now = clock.instant();
        jdbc.update(
            "update cf_milestone set deleted_at=?,deleted_by_user_id=?,version=version+1," + "updated_at=?,updated_by_user_id=? where id=?",
            stamp(now),
            actor.userId(),
            stamp(now),
            actor.userId(),
            id
        );
        audit.write("DELETED", actor.userId(), null, value.snapshot(), audit.snapshot(id));
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public MilestoneDTO start(Actor actor, long id, MilestoneActionRequest request) {
        return transition(actor, id, request, MilestoneStatus.NOT_STARTED, MilestoneStatus.IN_PROGRESS, "STARTED");
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public MilestoneDTO complete(Actor actor, long id, MilestoneActionRequest request) {
        return transition(actor, id, request, MilestoneStatus.IN_PROGRESS, MilestoneStatus.COMPLETED, "COMPLETED");
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public MilestoneDTO reopen(Actor actor, long id, MilestoneActionRequest request) {
        return transition(actor, id, request, MilestoneStatus.COMPLETED, MilestoneStatus.IN_PROGRESS, "REOPENED");
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public MilestoneDTO check(Actor actor, long id, MilestoneCheckRequest request) {
        Locked value = lockForWrite(actor, id, false);
        if (
            actor.role() != GlobalRole.MENTOR || value.project().mentorId() == null || value.project().mentorId() != actor.userId()
        ) throw ApiException.forbidden();
        if (
            value.project().status() != ProjectStatus.IN_PROGRESS || value.status() != MilestoneStatus.COMPLETED
        ) throw ApiException.conflict("state.conflict");
        requireVersion(value.version(), request.expectedVersion());
        String remarks = optionalRemarks(request.remarks());
        Instant now = clock.instant();
        jdbc.update(
            "update cf_milestone set checked_at=?,checked_by_user_id=?,check_remarks=?," +
                "version=version+1,updated_at=?,updated_by_user_id=? where id=?",
            stamp(now),
            actor.userId(),
            remarks,
            stamp(now),
            actor.userId(),
            id
        );
        audit.write("CHECKED", actor.userId(), null, value.snapshot(), audit.snapshot(id));
        return raw(id);
    }

    private MilestoneDTO transition(
        Actor actor,
        long id,
        MilestoneActionRequest request,
        MilestoneStatus from,
        MilestoneStatus to,
        String eventType
    ) {
        Locked value = lockForWrite(actor, id, true);
        if (value.project().status() != ProjectStatus.IN_PROGRESS || value.status() != from) throw ApiException.conflict("state.conflict");
        requireVersion(value.version(), request.expectedVersion());
        String reason = text(request.reason(), 10000);
        Instant now = clock.instant();
        if (to == MilestoneStatus.COMPLETED) {
            jdbc.update(
                "update cf_milestone set status='COMPLETED',completed_at=?,completed_by_user_id=?," +
                    "version=version+1,updated_at=?,updated_by_user_id=? where id=?",
                stamp(now),
                actor.userId(),
                stamp(now),
                actor.userId(),
                id
            );
        } else if (from == MilestoneStatus.COMPLETED) {
            jdbc.update(
                "update cf_milestone set status='IN_PROGRESS',completed_at=null,completed_by_user_id=null," +
                    "checked_at=null,checked_by_user_id=null,check_remarks=null,version=version+1," +
                    "updated_at=?,updated_by_user_id=? where id=?",
                stamp(now),
                actor.userId(),
                id
            );
        } else {
            jdbc.update(
                "update cf_milestone set status='IN_PROGRESS',version=version+1," + "updated_at=?,updated_by_user_id=? where id=?",
                stamp(now),
                actor.userId(),
                id
            );
        }
        audit.write(eventType, actor.userId(), reason, value.snapshot(), audit.snapshot(id));
        return raw(id);
    }

    private Locked lockForWrite(Actor actor, long id, boolean leaderAction) {
        long projectId = parentId(id);
        var project = guard.lockProject(projectId);
        guard.lockUsers(actor.userId());
        guard.requireRead(actor, project);
        if (leaderAction) guard.requireLeader(actor, project);
        Locked value = jdbc.query(
            "select id,project_id,title,description,deadline,status,version,deleted_at " + "from cf_milestone where id=? for update",
            rs -> {
                if (
                    !rs.next() || rs.getTimestamp("deleted_at") != null || rs.getLong("project_id") != project.id()
                ) throw ApiException.notFound();
                return new Locked(
                    project,
                    rs.getLong("version"),
                    rs.getString("title"),
                    rs.getString("description"),
                    rs.getDate("deadline").toLocalDate(),
                    MilestoneStatus.valueOf(rs.getString("status")),
                    null
                );
            },
            id
        );
        return new Locked(
            value.project(),
            value.version(),
            value.title(),
            value.description(),
            value.deadline(),
            value.status(),
            audit.snapshot(id)
        );
    }

    private long parentId(long id) {
        Long result = jdbc.query("select project_id from cf_milestone where id=?", rs -> rs.next() ? rs.getLong(1) : null, id);
        if (result == null) throw ApiException.notFound();
        return result;
    }

    private void deadline(long projectId, LocalDate proposed) {
        LocalDate parent = jdbc.query(
            "select deadline from cf_project where id=?",
            rs -> rs.next() ? rs.getDate(1).toLocalDate() : null,
            projectId
        );
        if (proposed == null || proposed.isAfter(parent)) throw invalid();
    }

    private static String text(String value, int limit) {
        if (value == null || value.isBlank()) throw invalid();
        String normalized = value.strip();
        if (normalized.length() > limit) throw invalid();
        return normalized;
    }

    private static String optionalRemarks(String value) {
        if (value == null) return null;
        String normalized = value.strip();
        if (normalized.length() > 10000) throw invalid();
        return normalized;
    }

    private static void requireVersion(long actual, long expected) {
        if (actual != expected) throw ApiException.conflict("version.conflict");
    }

    MilestoneDTO raw(long id) {
        return jdbc.query(
            "select m.*, completed.first_name completed_first, completed.last_name completed_last," +
                "checked.first_name checked_first, checked.last_name checked_last from cf_milestone m " +
                "left join jhi_user completed on completed.id=m.completed_by_user_id " +
                "left join jhi_user checked on checked.id=m.checked_by_user_id " +
                "where m.id=? and m.deleted_at is null",
            rs -> rs.next() ? map(rs) : null,
            id
        );
    }

    private MilestoneDTO map(ResultSet rs) throws SQLException {
        MilestoneStatus status = MilestoneStatus.valueOf(rs.getString("status"));
        LocalDate deadline = rs.getDate("deadline").toLocalDate();
        boolean overdue = status != MilestoneStatus.COMPLETED && clock.instant().atZone(ALMATY).toLocalDate().isAfter(deadline);
        Long completedId = (Long) rs.getObject("completed_by_user_id");
        Long checkedId = (Long) rs.getObject("checked_by_user_id");
        return new MilestoneDTO(
            rs.getLong("id"),
            rs.getLong("project_id"),
            rs.getString("title"),
            rs.getString("description"),
            deadline,
            status,
            overdue,
            instant(rs, "completed_at"),
            completedId == null
                ? null
                : new MilestoneUserDTO(completedId, safe(rs.getString("completed_first")), safe(rs.getString("completed_last"))),
            instant(rs, "checked_at"),
            checkedId == null
                ? null
                : new MilestoneUserDTO(checkedId, safe(rs.getString("checked_first")), safe(rs.getString("checked_last"))),
            rs.getString("check_remarks"),
            rs.getLong("version"),
            instant(rs, "created_at"),
            instant(rs, "updated_at")
        );
    }

    private static String safe(String value) {
        return value == null ? "" : value;
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        var value = rs.getTimestamp(column);
        return value == null ? null : value.toInstant();
    }

    private static java.sql.Timestamp stamp(Instant value) {
        return java.sql.Timestamp.from(value);
    }

    private static ApiException invalid() {
        return new ApiException(HttpStatus.BAD_REQUEST, "request.validation");
    }

    private record Locked(
        ProjectWriteGuard.LockedProject project,
        long version,
        String title,
        String description,
        LocalDate deadline,
        MilestoneStatus status,
        MilestoneAuditWriter.Snapshot snapshot
    ) {}
}
