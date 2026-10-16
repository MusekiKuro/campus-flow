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

/** Administrative closure removes active access while leaving the completed aggregate untouched. */
@Service
public class TeamArchiveService {
    private final JdbcTemplate jdbc;
    private final TeamService teams;
    private final ProjectWriteGuard projects;
    private final MembershipLifecycleService lifecycle;

    public TeamArchiveService(JdbcTemplate jdbc, TeamService teams, ProjectWriteGuard projects,
                              MembershipLifecycleService lifecycle) {
        this.jdbc = jdbc;
        this.teams = teams;
        this.projects = projects;
        this.lifecycle = lifecycle;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public TeamDTO closeTeam(Actor actor, long teamId, long expectedVersion) {
        teams.lockOpenTeam(teamId);
        List<ProjectWriteGuard.LockedProject> affected = lifecycle.lockTeamProjects(teamId);
        Long leaderId = jdbc.query("select user_id from cf_team_member where team_id=? and role='LEADER' and left_at is null",
            rs -> rs.next() ? rs.getLong(1) : null, teamId);
        if (leaderId == null) throw ApiException.conflict("state.conflict");
        projects.lockUsers(actor.userId(), leaderId);
        teams.requireCurrent(actor);
        if (actor.role() != GlobalRole.ADMIN) throw ApiException.forbidden();
        lifecycle.requireTeamVersion(teamId, expectedVersion);
        Integer members = jdbc.queryForObject("select count(*) from cf_team_member where team_id=? and left_at is null",
            Integer.class, teamId);
        if (members == null || members != 1 || affected.stream().anyMatch(p -> p.status() != ProjectStatus.COMPLETED))
            throw ApiException.conflict("state.conflict");

        jdbc.update("update cf_team_membership_request set status='CANCELLED',decided_by_user_id=?,decided_at=now()," +
                "updated_by_user_id=?,updated_at=now(),version=version+1 where team_id=? and status='PENDING'",
            actor.userId(), actor.userId(), teamId);
        for (var project : affected) {
            jdbc.update("update cf_project_member set left_at=now(),left_by_user_id=?,updated_at=now()," +
                "updated_by_user_id=?,version=version+1 where project_id=? and left_at is null",
                actor.userId(), actor.userId(), project.id());
        }
        jdbc.update("update cf_team_member set left_at=now(),left_by_user_id=?,updated_at=now()," +
            "updated_by_user_id=?,version=version+1 where team_id=? and left_at is null",
            actor.userId(), actor.userId(), teamId);
        jdbc.update("update cf_team set closed_at=now(),closed_by_user_id=?,updated_at=now()," +
            "updated_by_user_id=?,version=version+1 where id=?", actor.userId(), actor.userId(), teamId);
        return teams.rawTeam(teamId);
    }
}
