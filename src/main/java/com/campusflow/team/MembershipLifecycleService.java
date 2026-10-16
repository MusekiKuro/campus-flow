package com.campusflow.team;

import com.campusflow.access.Actor;
import com.campusflow.domain.enumeration.GlobalRole;
import com.campusflow.domain.enumeration.ProjectStatus;
import com.campusflow.project.ProjectWriteGuard;
import com.campusflow.shared.ApiException;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** Ends current access without changing historical membership, task authorship or submissions. */
@Service
public class MembershipLifecycleService {
    private final JdbcTemplate jdbc;
    private final TeamService teams;
    private final ProjectWriteGuard projects;

    public MembershipLifecycleService(JdbcTemplate jdbc, TeamService teams, ProjectWriteGuard projects) {
        this.jdbc = jdbc;
        this.teams = teams;
        this.projects = projects;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void leaveProject(Actor actor, long projectId, long userId, long expectedVersion) {
        var project = projects.lockProject(projectId);
        projects.lockUsers(actor.userId(), userId);
        projects.requireRead(actor, project);
        if (actor.role() != GlobalRole.STUDENT) throw ApiException.forbidden();
        if (actor.userId() != userId) projects.requireLeader(actor, project);
        projects.requireVersion(project, expectedVersion);
        projects.requireEditable(project);
        if (!activeProjectMember(projectId, userId)) throw ApiException.notFound();
        // An explicit link can end without losing effective access if this user remains LEADER.
        if (!leader(project.teamId(), userId) && hasUnfinishedTask(projectId, userId))
            throw ApiException.conflict("membership.assignedTasks");
        closeProjectMember(projectId, userId, actor.userId());
        recordProjectRemoval(project.id(), project.status(), actor.userId());
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void leaveTeam(Actor actor, long teamId, long userId, long expectedVersion) {
        teams.lockOpenTeam(teamId);
        List<ProjectWriteGuard.LockedProject> affected = lockTeamProjects(teamId);
        projects.lockUsers(actor.userId(), userId);
        teams.requireCurrent(actor);
        if (actor.role() != GlobalRole.STUDENT) throw ApiException.forbidden();
        teams.requireMember(teamId, actor.userId());
        if (actor.userId() != userId) teams.requireLeader(teamId, actor.userId());
        String targetRole = activeTeamRole(teamId, userId);
        if (targetRole == null) throw ApiException.notFound();
        if ("LEADER".equals(targetRole)) throw ApiException.conflict("membership.transferRequired");
        requireTeamVersion(teamId, expectedVersion);

        for (var project : affected) {
            boolean member = activeProjectMember(project.id(), userId);
            if (!member) continue;
            if (frozen(project.status()) || (editable(project.status()) && hasUnfinishedTask(project.id(), userId)))
                throw ApiException.conflict("state.conflict");
        }
        for (var project : affected) {
            if (!activeProjectMember(project.id(), userId)) continue;
            closeProjectMember(project.id(), userId, actor.userId());
            if (editable(project.status())) recordProjectRemoval(project.id(), project.status(), actor.userId());
            // COMPLETED is immutable. Its active access link may end; its Project row/history/snapshot may not change.
        }
        jdbc.update("update cf_team_member set left_at=now(),left_by_user_id=?,updated_at=now()," +
            "updated_by_user_id=?,version=version+1 where team_id=? and user_id=? and left_at is null",
            actor.userId(), actor.userId(), teamId, userId);
        jdbc.update("update cf_team set version=version+1,updated_at=now(),updated_by_user_id=? where id=?",
            actor.userId(), teamId);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public TeamDTO transferLeadership(Actor actor, long teamId, long successorId, long expectedVersion) {
        teams.lockOpenTeam(teamId);
        List<ProjectWriteGuard.LockedProject> affected = lockTeamProjects(teamId);
        projects.lockUsers(actor.userId(), successorId);
        teams.requireStudent(actor);
        teams.requireLeader(teamId, actor.userId());
        requireTeamVersion(teamId, expectedVersion);
        if (successorId == actor.userId() || !"MEMBER".equals(activeTeamRole(teamId, successorId)) ||
            !Boolean.TRUE.equals(jdbc.queryForObject("select u.activated and u.deleted_at is null and cf_is_student(u.id) " +
                "from jhi_user u where u.id=?", Boolean.class, successorId)))
            throw ApiException.conflict("membership.successorUnavailable");

        for (var project : affected) {
            if (frozen(project.status())) throw ApiException.conflict("state.conflict");
            if (editable(project.status()) && !activeProjectMember(project.id(), actor.userId()) &&
                hasUnfinishedTask(project.id(), actor.userId())) throw ApiException.conflict("membership.assignedTasks");
        }
        // End the previous role periods, then insert the new periods. Closed rows preserve historical leadership.
        jdbc.update("update cf_team_member set left_at=now(),left_by_user_id=?,updated_at=now()," +
            "updated_by_user_id=?,version=version+1 where team_id=? and user_id in (?,?) and left_at is null",
            actor.userId(), actor.userId(), teamId, actor.userId(), successorId);
        jdbc.update("insert into cf_team_member(team_id,user_id,role,joined_at,created_by_user_id,updated_by_user_id) " +
            "values (?,?,'MEMBER',now(),?,?)", teamId, actor.userId(), actor.userId(), actor.userId());
        jdbc.update("insert into cf_team_member(team_id,user_id,role,joined_at,created_by_user_id,updated_by_user_id) " +
            "values (?,?,'LEADER',now(),?,?)", teamId, successorId, actor.userId(), actor.userId());
        jdbc.update("update cf_team set version=version+1,updated_at=now(),updated_by_user_id=? where id=?",
            actor.userId(), teamId);
        return teams.rawTeam(teamId);
    }

    List<ProjectWriteGuard.LockedProject> lockTeamProjects(long teamId) {
        return jdbc.queryForList("select id from cf_project where team_id=? and deleted_at is null order by id",
            Long.class, teamId).stream().map(projects::lockProject).toList();
    }

    void requireTeamVersion(long teamId, long expectedVersion) {
        if (teams.rawTeam(teamId).version() != expectedVersion) throw ApiException.conflict("version.conflict");
    }

    private String activeTeamRole(long teamId, long userId) {
        return jdbc.query("select role from cf_team_member where team_id=? and user_id=? and left_at is null",
            rs -> rs.next() ? rs.getString(1) : null, teamId, userId);
    }

    private boolean leader(long teamId, long userId) {
        return "LEADER".equals(activeTeamRole(teamId, userId));
    }

    private boolean activeProjectMember(long projectId, long userId) {
        return Boolean.TRUE.equals(jdbc.queryForObject("select exists(select 1 from cf_project_member " +
            "where project_id=? and user_id=? and left_at is null)", Boolean.class, projectId, userId));
    }

    private boolean hasUnfinishedTask(long projectId, long userId) {
        return Boolean.TRUE.equals(jdbc.queryForObject("select exists(select 1 from cf_task where project_id=? " +
            "and assignee_id=? and deleted_at is null and status<>'DONE')", Boolean.class, projectId, userId));
    }

    private void closeProjectMember(long projectId, long userId, long actorId) {
        jdbc.update("update cf_project_member set left_at=now(),left_by_user_id=?,updated_at=now()," +
            "updated_by_user_id=?,version=version+1 where project_id=? and user_id=? and left_at is null",
            actorId, actorId, projectId, userId);
    }

    private void recordProjectRemoval(long projectId, ProjectStatus status, long actorId) {
        jdbc.update("update cf_project set version=version+1,updated_at=now(),updated_by_user_id=? where id=?",
            actorId, projectId);
        jdbc.update("insert into cf_project_history(project_id,event_type,actor_id,previous_status,new_status," +
            "occurred_at,created_by_user_id,updated_by_user_id) values (?,'MEMBER_REMOVED',?,?,?,now(),?,?)",
            projectId, actorId, status.name(), status.name(), actorId, actorId);
    }

    private static boolean frozen(ProjectStatus status) {
        return status == ProjectStatus.SUBMITTED || status == ProjectStatus.REVIEW;
    }

    private static boolean editable(ProjectStatus status) {
        return status == ProjectStatus.DRAFT || status == ProjectStatus.APPROVED || status == ProjectStatus.IN_PROGRESS;
    }
}
