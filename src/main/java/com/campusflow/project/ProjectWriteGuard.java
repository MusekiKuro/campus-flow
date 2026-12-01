package com.campusflow.project;

import com.campusflow.access.Actor;
import com.campusflow.domain.enumeration.GlobalRole;
import com.campusflow.domain.enumeration.ProjectStatus;
import com.campusflow.shared.ApiException;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Arrays;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** Shared write order: Team, Project, Users ascending, then Category and children. */
@Component
public class ProjectWriteGuard {

    private final JdbcTemplate jdbc;

    public ProjectWriteGuard(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public record LockedProject(long id, long teamId, long categoryId, Long mentorId, ProjectStatus status, long version) {}

    public void lockOpenTeam(long teamId) {
        Boolean open = jdbc.query(
            "select deleted_at,closed_at from cf_team where id=? for update",
            rs -> rs.next() && rs.getTimestamp("deleted_at") == null && rs.getTimestamp("closed_at") == null,
            teamId
        );
        if (!Boolean.TRUE.equals(open)) throw ApiException.notFound();
    }

    public LockedProject lockProject(long projectId) {
        Long teamId = jdbc.query("select team_id from cf_project where id=?", rs -> rs.next() ? rs.getLong(1) : null, projectId);
        if (teamId == null) throw ApiException.notFound();
        // Team precedes Project even when both already exist. Re-read after each wait.
        lockOpenTeam(teamId);
        return jdbc.query(
            "select id,team_id,category_id,mentor_id,status,version,deleted_at from cf_project where id=? for update",
            rs -> {
                if (!rs.next() || rs.getTimestamp("deleted_at") != null || rs.getLong("team_id") != teamId) throw ApiException.notFound();
                return new LockedProject(
                    rs.getLong("id"),
                    teamId,
                    rs.getLong("category_id"),
                    (Long) rs.getObject("mentor_id"),
                    ProjectStatus.valueOf(rs.getString("status")),
                    rs.getLong("version")
                );
            },
            projectId
        );
    }

    public void lockUsers(long... ids) {
        Arrays.stream(ids)
            .distinct()
            .sorted()
            .forEach(id -> {
                Integer found = jdbc.query("select id from jhi_user where id=? for update", rs -> rs.next() ? 1 : 0, id);
                if (found == 0) throw ApiException.notFound();
            });
    }

    /** Lock both IDs in the shared order, but reveal candidate existence only after the actor's permission gate. */
    public boolean lockActorAndCandidate(long actorId, long candidateId) {
        boolean candidateFound = true;
        for (long id : Arrays.stream(new long[] { actorId, candidateId })
            .distinct()
            .sorted()
            .toArray()) {
            Integer found = jdbc.query("select id from jhi_user where id=? for update", rs -> rs.next() ? 1 : 0, id);
            if (found == 0) {
                if (id == actorId) throw ApiException.notFound();
                candidateFound = false;
            }
        }
        return candidateFound;
    }

    public void requireCurrent(Actor actor) {
        String role = switch (actor.role()) {
            case STUDENT -> "ROLE_USER";
            case MENTOR -> "ROLE_MENTOR";
            case ADMIN -> "ROLE_ADMIN";
            case HEAD -> "ROLE_HEAD";
        };
        Boolean current = jdbc.query(
            "select u.activated,u.deleted_at,exists(select 1 from jhi_user_authority a " +
                "where a.user_id=u.id and a.authority_name=?) valid from jhi_user u where u.id=?",
            rs -> rs.next() && rs.getBoolean("activated") && rs.getTimestamp("deleted_at") == null && rs.getBoolean("valid"),
            role,
            actor.userId()
        );
        if (!Boolean.TRUE.equals(current)) throw ApiException.unauthorized();
        if (
            actor.role() == GlobalRole.STUDENT &&
            !Boolean.TRUE.equals(jdbc.queryForObject("select cf_is_student(?)", Boolean.class, actor.userId()))
        ) throw ApiException.unauthorized();
        if (
            actor.role() == GlobalRole.MENTOR &&
            !Boolean.TRUE.equals(
                jdbc.queryForObject(
                    "select cf_is_mentor(?) and not exists(select 1 from jhi_user_authority " +
                        "where user_id=? and authority_name='ROLE_ADMIN')",
                    Boolean.class,
                    actor.userId(),
                    actor.userId()
                )
            )
        ) throw ApiException.unauthorized();
    }

    public void requireRead(Actor actor, LockedProject p) {
        requireCurrent(actor);
        Boolean visible = jdbc.queryForObject(
            "select exists(select 1 from cf_project p join cf_team t on t.id=p.team_id " +
                "where p.id=? and p.deleted_at is null and (" +
                "? in ('ADMIN','HEAD') or (?='MENTOR' and p.mentor_id=?) or (?='STUDENT' and t.deleted_at is null and t.closed_at is null and (" +
                "exists(select 1 from cf_team_member m where m.team_id=t.id and m.user_id=? and m.role='LEADER' and m.left_at is null) " +
                "or exists(select 1 from cf_team_member m join cf_project_member pm on pm.user_id=m.user_id " +
                "where m.team_id=t.id and m.user_id=? and m.left_at is null and pm.project_id=p.id and pm.left_at is null)))))",
            Boolean.class,
            p.id(),
            actor.role().name(),
            actor.role().name(),
            actor.userId(),
            actor.role().name(),
            actor.userId(),
            actor.userId()
        );
        if (!Boolean.TRUE.equals(visible)) throw ApiException.notFound();
    }

    public void requireLeader(Actor actor, LockedProject p) {
        requireRead(actor, p);
        if (
            actor.role() != GlobalRole.STUDENT ||
            !Boolean.TRUE.equals(
                jdbc.queryForObject(
                    "select exists(select 1 from cf_team_member where team_id=? and user_id=? and role='LEADER' and left_at is null)",
                    Boolean.class,
                    p.teamId(),
                    actor.userId()
                )
            )
        ) throw ApiException.forbidden();
    }

    public void requireVersion(LockedProject p, long expected) {
        if (p.version() != expected) throw ApiException.conflict("version.conflict");
    }

    public void requireEditable(LockedProject p) {
        if (
            p.status() != ProjectStatus.DRAFT && p.status() != ProjectStatus.APPROVED && p.status() != ProjectStatus.IN_PROGRESS
        ) throw ApiException.conflict("state.conflict");
    }

    public void lockActiveCategory(long categoryId) {
        Boolean active = jdbc.query(
            "select active,deleted_at from cf_category where id=? for update",
            rs -> rs.next() && rs.getBoolean("active") && rs.getTimestamp("deleted_at") == null,
            categoryId
        );
        if (!Boolean.TRUE.equals(active)) throw ApiException.conflict("state.conflict");
    }

    public void requireStudentCandidate(long userId, long teamId) {
        Boolean valid = jdbc.queryForObject(
            "select exists(select 1 from jhi_user u join cf_team_member m on m.user_id=u.id " +
                "where u.id=? and u.activated and u.deleted_at is null and cf_is_student(u.id) " +
                "and m.team_id=? and m.left_at is null)",
            Boolean.class,
            userId,
            teamId
        );
        if (!Boolean.TRUE.equals(valid)) throw ApiException.conflict("state.conflict");
    }
}
