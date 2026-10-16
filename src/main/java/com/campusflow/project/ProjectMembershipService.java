package com.campusflow.project;

import com.campusflow.access.Actor;
import com.campusflow.access.ProjectAccessPolicy;
import com.campusflow.domain.enumeration.ProjectEventType;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import com.campusflow.shared.ApiException;

@Service
public class ProjectMembershipService {
    private final JdbcTemplate jdbc;
    private final ProjectWriteGuard guard;
    private final ProjectAccessPolicy access;
    private final ProjectService projects;
    public ProjectMembershipService(JdbcTemplate jdbc, ProjectWriteGuard guard, ProjectAccessPolicy access, ProjectService projects) {
        this.jdbc = jdbc; this.guard = guard; this.access = access; this.projects = projects;
    }

    @Transactional(readOnly = true)
    public List<ProjectMemberDTO> members(Actor actor, long projectId) {
        access.requireRead(actor, projectId);
        return jdbc.query("select m.id,m.project_id,m.joined_at,m.version,u.id user_id,u.first_name,u.last_name " +
            "from cf_project_member m join jhi_user u on u.id=m.user_id where m.project_id=? and m.left_at is null order by m.id",
            (rs, row) -> map(rs), projectId);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ProjectMemberDTO addMember(Actor actor, long projectId, long userId, long expectedVersion) {
        var p = guard.lockProject(projectId);
        boolean candidateExists = guard.lockActorAndCandidate(actor.userId(), userId);
        guard.requireLeader(actor, p);
        guard.requireVersion(p, expectedVersion);
        guard.requireEditable(p);
        if (!candidateExists) throw ApiException.conflict("state.conflict");
        guard.requireStudentCandidate(userId, p.teamId());
        Boolean exists = jdbc.queryForObject("select exists(select 1 from cf_project_member where project_id=? and user_id=? and left_at is null)",
            Boolean.class, projectId, userId);
        if (Boolean.TRUE.equals(exists)) throw ApiException.conflict("state.conflict");
        long id = jdbc.queryForObject("insert into cf_project_member(project_id,user_id,joined_at,created_by_user_id,updated_by_user_id) " +
            "values (?,?,now(),?,?) returning id", Long.class, projectId, userId, actor.userId(), actor.userId());
        jdbc.update("update cf_project set version=version+1,updated_at=now(),updated_by_user_id=? where id=?", actor.userId(), projectId);
        projects.historyEvent(projectId, ProjectEventType.MEMBER_ADDED, actor.userId(), p.status(), p.status(), null);
        return jdbc.query("select m.id,m.project_id,m.joined_at,m.version,u.id user_id,u.first_name,u.last_name " +
            "from cf_project_member m join jhi_user u on u.id=m.user_id where m.id=?", rs -> rs.next() ? map(rs) : null, id);
    }

    private static ProjectMemberDTO map(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new ProjectMemberDTO(rs.getLong("id"), rs.getLong("project_id"),
            new UserSummaryDTO(rs.getLong("user_id"), ProjectService.safe(rs.getString("first_name")),
                ProjectService.safe(rs.getString("last_name"))),
            ProjectService.instant(rs, "joined_at"), rs.getLong("version"));
    }
}
