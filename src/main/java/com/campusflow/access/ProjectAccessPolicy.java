package com.campusflow.access;

import com.campusflow.domain.Project;
import com.campusflow.domain.ProjectMember;
import com.campusflow.domain.TeamMember;
import com.campusflow.domain.enumeration.GlobalRole;
import com.campusflow.domain.enumeration.TeamRole;
import com.campusflow.repository.ProjectRepository;
import com.campusflow.shared.ApiException;
import jakarta.persistence.criteria.Subquery;
import java.util.Set;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** The shared detail, query and count scope for project data. */
@Component
public class ProjectAccessPolicy {

    private final ProjectRepository projects;
    private final GlobalRoleResolver roles;
    private final JdbcTemplate jdbc;

    public ProjectAccessPolicy(ProjectRepository projects, GlobalRoleResolver roles, JdbcTemplate jdbc) {
        this.projects = projects;
        this.roles = roles;
        this.jdbc = jdbc;
    }

    @Transactional(readOnly = true)
    public Project requireRead(Actor actor, long projectId) {
        return projects
            .findOne(visibleProjects(actor).and((root, query, cb) -> cb.equal(root.get("id"), projectId)))
            .orElseThrow(ApiException::notFound);
    }

    /**
     * Read access to the project's content that stays private to the working group: discussion, mentor feedback and files.
     * The head of department sees structure, grades and analytics, but never this content.
     */
    @Transactional(readOnly = true)
    public Project requireContentRead(Actor actor, long projectId) {
        if (actor.role() == GlobalRole.HEAD) throw ApiException.forbidden();
        return requireRead(actor, projectId);
    }

    @Transactional(readOnly = true)
    public Specification<Project> visibleProjects(Actor actor) {
        roles.requireCurrent(actor);
        if (actor.role().isDepartmentViewer()) return (root, query, cb) -> cb.isNull(root.get("deletedAt"));
        if (actor.role() == GlobalRole.MENTOR) return (root, query, cb) ->
            cb.and(cb.isNull(root.get("deletedAt")), cb.equal(root.get("mentorId"), actor.userId()));

        return (root, query, cb) -> {
            Subquery<Long> leader = query.subquery(Long.class);
            var leaderMember = leader.from(TeamMember.class);
            leader
                .select(leaderMember.get("id"))
                .where(
                    cb.equal(leaderMember.get("teamId"), root.get("teamId")),
                    cb.equal(leaderMember.get("userId"), actor.userId()),
                    cb.equal(leaderMember.get("role"), TeamRole.LEADER),
                    cb.isNull(leaderMember.get("leftAt"))
                );

            Subquery<Long> selected = query.subquery(Long.class);
            var projectMember = selected.from(ProjectMember.class);
            var teamMember = selected.from(TeamMember.class);
            selected
                .select(projectMember.get("id"))
                .where(
                    cb.equal(projectMember.get("projectId"), root.get("id")),
                    cb.equal(projectMember.get("userId"), actor.userId()),
                    cb.isNull(projectMember.get("leftAt")),
                    cb.equal(teamMember.get("teamId"), root.get("teamId")),
                    cb.equal(teamMember.get("userId"), actor.userId()),
                    cb.isNull(teamMember.get("leftAt"))
                );

            return cb.and(
                cb.isNull(root.get("deletedAt")),
                cb.isNull(root.get("team").get("deletedAt")),
                cb.isNull(root.get("team").get("closedAt")),
                cb.or(cb.exists(leader), cb.exists(selected))
            );
        };
    }

    @Transactional(readOnly = true)
    public Set<Long> effectiveParticipantIds(long projectId) {
        return Set.copyOf(
            jdbc.queryForList(
                "select distinct tm.user_id from cf_project p " +
                    "join cf_team t on t.id=p.team_id " +
                    "join cf_team_member tm on tm.team_id=t.id " +
                    "join jhi_user u on u.id=tm.user_id " +
                    "left join cf_project_member pm on pm.project_id=p.id and pm.user_id=tm.user_id and pm.left_at is null " +
                    "where p.id=? and p.deleted_at is null and t.closed_at is null and t.deleted_at is null " +
                    "and tm.left_at is null and u.activated=true and u.deleted_at is null and cf_is_student(u.id) " +
                    "and (tm.role='LEADER' or pm.id is not null)",
                Long.class,
                projectId
            )
        );
    }

    @Transactional(readOnly = true)
    public long countVisible(Actor actor) {
        return projects.count(visibleProjects(actor));
    }
}
