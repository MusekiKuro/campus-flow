package com.campusflow.showcase;

import com.campusflow.access.Actor;
import com.campusflow.access.GlobalRoleResolver;
import com.campusflow.domain.enumeration.GlobalRole;
import com.campusflow.shared.ApiException;
import com.campusflow.showcase.ShowcaseDtos.ShowcaseConsentRequest;
import com.campusflow.showcase.ShowcaseDtos.ShowcaseManagementDTO;
import com.campusflow.showcase.ShowcaseDtos.ShowcaseRecommendRequest;
import com.campusflow.showcase.ShowcaseDtos.ShowcaseState;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Publication workflow: RECOMMENDED (assigned mentor or admin) -> leader consent with summary edit -> PUBLISHED (admin);
 * admin may hide at any time. All writes are guarded by optimistic {@code version}.
 */
@Service
public class ShowcaseService {

    private final JdbcTemplate jdbc;
    private final GlobalRoleResolver roles;
    private final Clock clock;

    public ShowcaseService(JdbcTemplate jdbc, GlobalRoleResolver roles, Clock clock) {
        this.jdbc = jdbc;
        this.roles = roles;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public ShowcaseManagementDTO get(Actor actor, long projectId) {
        roles.requireCurrent(actor);
        ProjectContext project = project(projectId, false);
        Capacity capacity = capacity(actor, project);
        return view(project, capacity, row(projectId));
    }

    @Transactional
    public ShowcaseManagementDTO recommend(Actor actor, long projectId, ShowcaseRecommendRequest request) {
        roles.requireCurrent(actor);
        ProjectContext project = project(projectId, true);
        Capacity capacity = capacity(actor, project);
        if (!capacity.admin() && !capacity.mentor()) throw ApiException.forbidden();
        requireCompleted(project);
        String summary = summary(request.publicSummary());
        String url = ShowcaseUrlPolicy.normalize(request.externalDemoUrl());
        Timestamp now = Timestamp.from(clock.instant());
        Row existing = row(projectId);
        if (existing == null) {
            jdbc.update(
                """
                insert into cf_project_showcase(project_id, state, public_summary, external_demo_url, recommended_by_user_id,
                    recommended_at, version, created_at, updated_at)
                values (?, 'RECOMMENDED', ?, ?, ?, ?, 0, ?, ?)
                """,
                projectId,
                summary,
                url,
                actor.userId(),
                now,
                now,
                now
            );
        } else {
            if (existing.state() != ShowcaseState.HIDDEN) throw ApiException.conflict("showcase.invalidState");
            requireVersion(request.expectedVersion(), existing);
            update(
                """
                update cf_project_showcase set state = 'RECOMMENDED', public_summary = ?, external_demo_url = ?,
                    recommended_by_user_id = ?, recommended_at = ?, leader_consented_by_user_id = null, leader_consented_at = null,
                    published_by_user_id = null, published_at = null, hidden_by_user_id = null, hidden_at = null,
                    version = version + 1, updated_at = ?
                where project_id = ? and version = ?
                """,
                existing,
                summary,
                url,
                actor.userId(),
                now,
                now
            );
        }
        return view(project, capacity, row(projectId));
    }

    @Transactional
    public ShowcaseManagementDTO consent(Actor actor, long projectId, ShowcaseConsentRequest request) {
        roles.requireCurrent(actor);
        ProjectContext project = project(projectId, true);
        Capacity capacity = capacity(actor, project);
        if (!capacity.leader()) throw ApiException.forbidden();
        requireCompleted(project);
        Row existing = row(projectId);
        if (existing == null || existing.state() != ShowcaseState.RECOMMENDED) throw ApiException.conflict("showcase.invalidState");
        requireVersion(request.expectedVersion(), existing);
        String summary = summary(request.publicSummary());
        String url = ShowcaseUrlPolicy.normalize(request.externalDemoUrl());
        Timestamp now = Timestamp.from(clock.instant());
        update(
            """
            update cf_project_showcase set public_summary = ?, external_demo_url = ?, leader_consented_by_user_id = ?,
                leader_consented_at = ?, version = version + 1, updated_at = ?
            where project_id = ? and version = ?
            """,
            existing,
            summary,
            url,
            actor.userId(),
            now,
            now
        );
        return view(project, capacity, row(projectId));
    }

    @Transactional
    public ShowcaseManagementDTO publish(Actor actor, long projectId, long expectedVersion) {
        roles.requireCurrent(actor);
        ProjectContext project = project(projectId, true);
        Capacity capacity = capacity(actor, project);
        if (!capacity.admin()) throw ApiException.forbidden();
        requireCompleted(project);
        Row existing = row(projectId);
        if (existing == null || existing.state() != ShowcaseState.RECOMMENDED || existing.leaderConsentedAt() == null) {
            throw ApiException.conflict("showcase.invalidState");
        }
        requireVersion(expectedVersion, existing);
        Timestamp now = Timestamp.from(clock.instant());
        update(
            """
            update cf_project_showcase set state = 'PUBLISHED', published_by_user_id = ?, published_at = ?,
                version = version + 1, updated_at = ?
            where project_id = ? and version = ?
            """,
            existing,
            actor.userId(),
            now,
            now
        );
        return view(project, capacity, row(projectId));
    }

    @Transactional
    public ShowcaseManagementDTO hide(Actor actor, long projectId, long expectedVersion) {
        roles.requireCurrent(actor);
        ProjectContext project = project(projectId, true);
        Capacity capacity = capacity(actor, project);
        if (!capacity.admin()) throw ApiException.forbidden();
        Row existing = row(projectId);
        if (existing == null || existing.state() == ShowcaseState.HIDDEN) throw ApiException.conflict("showcase.invalidState");
        requireVersion(expectedVersion, existing);
        Timestamp now = Timestamp.from(clock.instant());
        update(
            """
            update cf_project_showcase set state = 'HIDDEN', hidden_by_user_id = ?, hidden_at = ?,
                version = version + 1, updated_at = ?
            where project_id = ? and version = ?
            """,
            existing,
            actor.userId(),
            now,
            now
        );
        return view(project, capacity, row(projectId));
    }

    private void update(String sql, Row existing, Object... leading) {
        Object[] args = new Object[leading.length + 2];
        System.arraycopy(leading, 0, args, 0, leading.length);
        args[leading.length] = existing.projectId();
        args[leading.length + 1] = existing.version();
        if (jdbc.update(sql, args) != 1) throw ApiException.conflict("state.conflict");
    }

    private static void requireVersion(Long expected, Row existing) {
        if (expected == null || expected != existing.version()) throw ApiException.conflict("state.conflict");
    }

    private static void requireCompleted(ProjectContext project) {
        if (!"COMPLETED".equals(project.status())) throw ApiException.conflict("showcase.projectNotCompleted");
    }

    private static String summary(String raw) {
        String value = raw == null ? "" : raw.trim();
        if (value.isEmpty() || value.length() > 2000) throw new ApiException(HttpStatus.BAD_REQUEST, "request.validation");
        return value;
    }

    private ProjectContext project(long projectId, boolean lock) {
        List<ProjectContext> rows = jdbc.query(
            "select id, team_id, mentor_id, status, submission_number from cf_project where id = ? and deleted_at is null" +
                (lock ? " for share" : ""),
            (rs, n) ->
                new ProjectContext(
                    rs.getLong("id"),
                    rs.getLong("team_id"),
                    (Long) rs.getObject("mentor_id"),
                    rs.getString("status"),
                    rs.getInt("submission_number")
                ),
            projectId
        );
        if (rows.isEmpty()) throw ApiException.notFound();
        return rows.get(0);
    }

    /** Unrelated callers get the same 404 as a missing project. */
    private Capacity capacity(Actor actor, ProjectContext project) {
        boolean admin = actor.role() == GlobalRole.ADMIN;
        boolean mentor = actor.role() == GlobalRole.MENTOR && project.mentorId() != null && project.mentorId() == actor.userId();
        boolean leader = actor.role() == GlobalRole.STUDENT && isLeader(actor.userId(), project);
        if (!admin && !mentor && !leader) throw ApiException.notFound();
        return new Capacity(admin, mentor, leader);
    }

    private boolean isLeader(long userId, ProjectContext project) {
        Boolean found = jdbc.queryForObject(
            """
            select exists (select 1 from cf_team_member tm where tm.team_id = ? and tm.user_id = ? and tm.role = 'LEADER' and tm.left_at is null)
                or exists (select 1 from cf_submission_member_snapshot s where s.project_id = ? and s.submission_number = ?
                           and s.user_id = ? and s.source = 'LEADER')
            """,
            Boolean.class,
            project.teamId(),
            userId,
            project.id(),
            project.submissionNumber(),
            userId
        );
        return Boolean.TRUE.equals(found);
    }

    private Row row(long projectId) {
        List<Row> rows = jdbc.query(
            """
            select project_id, state, public_summary, external_demo_url, recommended_at, leader_consented_at, published_at, version
            from cf_project_showcase where project_id = ?
            """,
            (rs, n) ->
                new Row(
                    rs.getLong("project_id"),
                    ShowcaseState.valueOf(rs.getString("state")),
                    rs.getString("public_summary"),
                    rs.getString("external_demo_url"),
                    instant(rs.getTimestamp("recommended_at")),
                    instant(rs.getTimestamp("leader_consented_at")),
                    instant(rs.getTimestamp("published_at")),
                    rs.getLong("version")
                ),
            projectId
        );
        return rows.isEmpty() ? null : rows.get(0);
    }

    private static Instant instant(Timestamp value) {
        return value == null ? null : value.toInstant();
    }

    private static ShowcaseManagementDTO view(ProjectContext project, Capacity capacity, Row row) {
        boolean completed = "COMPLETED".equals(project.status());
        ShowcaseState state = row == null ? null : row.state();
        boolean canRecommend = completed && (capacity.admin() || capacity.mentor()) && (row == null || state == ShowcaseState.HIDDEN);
        boolean canConsent = completed && capacity.leader() && state == ShowcaseState.RECOMMENDED;
        boolean canPublish = completed && capacity.admin() && state == ShowcaseState.RECOMMENDED && row.leaderConsentedAt() != null;
        boolean canHide = capacity.admin() && (state == ShowcaseState.RECOMMENDED || state == ShowcaseState.PUBLISHED);
        return new ShowcaseManagementDTO(
            project.id(),
            completed,
            state,
            row == null ? null : row.publicSummary(),
            row == null ? null : row.externalDemoUrl(),
            row == null ? null : row.recommendedAt(),
            row == null ? null : row.leaderConsentedAt(),
            row == null ? null : row.publishedAt(),
            row == null ? null : row.version(),
            canRecommend,
            canConsent,
            canPublish,
            canHide
        );
    }

    private record ProjectContext(long id, long teamId, Long mentorId, String status, int submissionNumber) {}

    private record Capacity(boolean admin, boolean mentor, boolean leader) {}

    private record Row(
        long projectId,
        ShowcaseState state,
        String publicSummary,
        String externalDemoUrl,
        Instant recommendedAt,
        Instant leaderConsentedAt,
        Instant publishedAt,
        long version
    ) {}
}
