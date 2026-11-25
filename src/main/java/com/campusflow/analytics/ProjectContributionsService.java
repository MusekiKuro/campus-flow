package com.campusflow.analytics;

import com.campusflow.access.Actor;
import com.campusflow.access.GlobalRoleResolver;
import com.campusflow.access.ProjectAccessPolicy;
import com.campusflow.analytics.AnalyticsDtos.AnalyticsUserSummaryDTO;
import com.campusflow.analytics.AnalyticsDtos.ContributionFlag;
import com.campusflow.analytics.AnalyticsDtos.ParticipantContributionDTO;
import com.campusflow.analytics.AnalyticsDtos.ProjectContributionsDTO;
import com.campusflow.domain.Project;
import com.campusflow.domain.enumeration.GlobalRole;
import com.campusflow.domain.enumeration.ProjectStatus;
import com.campusflow.domain.enumeration.TeamRole;
import com.campusflow.shared.ApiException;
import com.campusflow.shared.DeadlinePolicy;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** Computes per-participant contribution metrics and skew/inactivity flags for a project. */
@Service
public class ProjectContributionsService {

    static final int SKEW_MIN_PARTICIPANTS = 3;
    static final int SKEW_MIN_PERCENT = 65;

    private final JdbcTemplate jdbc;
    private final GlobalRoleResolver roles;
    private final ProjectAccessPolicy projectAccess;
    private final Clock clock;

    public ProjectContributionsService(JdbcTemplate jdbc, GlobalRoleResolver roles, ProjectAccessPolicy projectAccess, Clock clock) {
        this.jdbc = jdbc;
        this.roles = roles;
        this.projectAccess = projectAccess;
        this.clock = clock;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public ProjectContributionsDTO contributions(Actor actor, long projectId) {
        roles.requireCurrent(actor);
        Project project = projectAccess.requireRead(actor, projectId);
        if (actor.role() == GlobalRole.STUDENT && !isActiveLeader(project.getTeamId(), actor.userId())) {
            throw ApiException.forbidden();
        }

        Map<Long, ParticipantIdentity> roster = loadRoster(project);
        LocalDate today = LocalDate.ofInstant(clock.instant(), DeadlinePolicy.ALMATY);

        Integer totalDoneObj = jdbc.queryForObject(
            "select count(*) from cf_task where project_id = ? and deleted_at is null and status = 'DONE'",
            Integer.class,
            projectId
        );
        int totalDoneTasks = totalDoneObj == null ? 0 : totalDoneObj;

        Map<Long, TaskStats> taskStats = loadTaskStats(projectId, today);
        Map<Long, Integer> returnedCounts = loadReturnedFromReviewCounts(projectId);
        Map<Long, CountAndLast> comments = loadCommentStats(projectId);
        Map<Long, CountAndLast> attachments = loadAttachmentStats(projectId);
        Map<Long, Instant> lastHistoryActivity = loadLastTaskHistoryActivity(projectId);

        List<ParticipantRaw> raws = new ArrayList<>(roster.size());
        for (ParticipantIdentity identity : roster.values()) {
            long userId = identity.user().id();
            TaskStats ts = taskStats.getOrDefault(userId, TaskStats.EMPTY);
            int returned = returnedCounts.getOrDefault(userId, 0);
            CountAndLast comment = comments.getOrDefault(userId, CountAndLast.EMPTY);
            CountAndLast attachment = attachments.getOrDefault(userId, CountAndLast.EMPTY);
            Instant lastActivity = maxInstant(lastHistoryActivity.get(userId), comment.lastAt(), attachment.lastAt());
            raws.add(new ParticipantRaw(identity, ts, returned, comment.count(), attachment.count(), lastActivity));
        }

        boolean teamHasActiveWork = raws
            .stream()
            .anyMatch(r -> r.taskStats().done() > 0 || r.commentCount() > 0 || r.attachmentCount() > 0 || r.lastActivityAt() != null);
        int participantCount = raws.size();

        List<ParticipantContributionDTO> participants = raws
            .stream()
            .map(r -> toDto(r, participantCount, totalDoneTasks, teamHasActiveWork))
            .sorted(
                Comparator.comparing((ParticipantContributionDTO p) -> p.teamRole() != TeamRole.LEADER)
                    .thenComparing(p -> !p.activeMember())
                    .thenComparingInt(ParticipantContributionDTO::doneCount)
                    .reversed()
                    .thenComparingLong(p -> p.user().id())
            )
            .toList();

        return new ProjectContributionsDTO(projectId, totalDoneTasks, participants);
    }

    private boolean isActiveLeader(long teamId, long userId) {
        Boolean leader = jdbc.queryForObject(
            """
            select exists(
                select 1 from cf_team_member
                where team_id = ? and user_id = ? and role = 'LEADER' and left_at is null
            )
            """,
            Boolean.class,
            teamId,
            userId
        );
        return Boolean.TRUE.equals(leader);
    }

    private Map<Long, ParticipantIdentity> loadRoster(Project project) {
        Map<Long, ParticipantIdentity> roster = new LinkedHashMap<>();
        jdbc.query(
            """
            select u.id, u.first_name, u.last_name, tm.role
            from cf_team_member tm
            join jhi_user u on u.id = tm.user_id
            left join cf_project_member pm on pm.project_id = ? and pm.user_id = tm.user_id and pm.left_at is null
            where tm.team_id = ?
              and tm.left_at is null
              and u.deleted_at is null
              and (tm.role = 'LEADER' or pm.id is not null)
            order by case when tm.role = 'LEADER' then 0 else 1 end, u.id asc
            """,
            (RowCallbackHandler) rs -> {
                long userId = rs.getLong("id");
                roster.put(
                    userId,
                    new ParticipantIdentity(
                        new AnalyticsUserSummaryDTO(userId, safe(rs.getString("first_name")), safe(rs.getString("last_name"))),
                        TeamRole.valueOf(rs.getString("role")),
                        true
                    )
                );
            },
            project.getId(),
            project.getTeamId()
        );

        if (project.getStatus() == ProjectStatus.COMPLETED) {
            jdbc.query(
                """
                select distinct on (s.user_id) s.user_id, s.source, u.first_name, u.last_name
                from cf_submission_member_snapshot s
                join jhi_user u on u.id = s.user_id
                where s.project_id = ?
                order by s.user_id, s.submission_number desc, s.id desc
                """,
                (RowCallbackHandler) rs -> {
                    long userId = rs.getLong("user_id");
                    roster.putIfAbsent(
                        userId,
                        new ParticipantIdentity(
                            new AnalyticsUserSummaryDTO(userId, safe(rs.getString("first_name")), safe(rs.getString("last_name"))),
                            "LEADER".equals(rs.getString("source")) ? TeamRole.LEADER : TeamRole.MEMBER,
                            false
                        )
                    );
                },
                project.getId()
            );
        }
        return roster;
    }

    private Map<Long, TaskStats> loadTaskStats(long projectId, LocalDate today) {
        Map<Long, TaskStats> stats = new HashMap<>();
        jdbc.query(
            """
            select assignee_id,
                   count(*) filter (where status = 'TODO')::integer as todo_cnt,
                   count(*) filter (where status = 'IN_PROGRESS')::integer as in_progress_cnt,
                   count(*) filter (where status = 'REVIEW')::integer as review_cnt,
                   count(*) filter (where status = 'DONE')::integer as done_cnt,
                   count(*) filter (where status <> 'DONE' and deadline < ?)::integer as overdue_cnt
            from cf_task
            where project_id = ? and deleted_at is null and assignee_id is not null
            group by assignee_id
            """,
            (RowCallbackHandler) rs -> {
                stats.put(
                    rs.getLong("assignee_id"),
                    new TaskStats(
                        rs.getInt("todo_cnt"),
                        rs.getInt("in_progress_cnt"),
                        rs.getInt("review_cnt"),
                        rs.getInt("done_cnt"),
                        rs.getInt("overdue_cnt")
                    )
                );
            },
            today,
            projectId
        );
        return stats;
    }

    private Map<Long, Integer> loadReturnedFromReviewCounts(long projectId) {
        Map<Long, Integer> counts = new HashMap<>();
        jdbc.query(
            """
            select t.assignee_id, count(*)::integer as cnt
            from cf_task_history th
            join cf_task t on t.id = th.task_id
            where t.project_id = ? and t.deleted_at is null and t.assignee_id is not null
              and th.previous_status = 'REVIEW' and th.new_status = 'IN_PROGRESS'
            group by t.assignee_id
            """,
            (RowCallbackHandler) rs -> counts.put(rs.getLong("assignee_id"), rs.getInt("cnt")),
            projectId
        );
        return counts;
    }

    private Map<Long, CountAndLast> loadCommentStats(long projectId) {
        Map<Long, CountAndLast> stats = new HashMap<>();
        jdbc.query(
            """
            select author_id, count(*)::integer as cnt, max(created_at) as last_at
            from cf_comment
            where project_id = ? and deleted_at is null
            group by author_id
            """,
            (RowCallbackHandler) rs ->
                stats.put(rs.getLong("author_id"), new CountAndLast(rs.getInt("cnt"), toInstant(rs.getTimestamp("last_at")))),
            projectId
        );
        return stats;
    }

    private Map<Long, CountAndLast> loadAttachmentStats(long projectId) {
        Map<Long, CountAndLast> stats = new HashMap<>();
        jdbc.query(
            """
            select uploaded_by_user_id, count(*)::integer as cnt, max(uploaded_at) as last_at
            from cf_file_attachment
            where project_id = ? and deleted_at is null
            group by uploaded_by_user_id
            """,
            (RowCallbackHandler) rs ->
                stats.put(rs.getLong("uploaded_by_user_id"), new CountAndLast(rs.getInt("cnt"), toInstant(rs.getTimestamp("last_at")))),
            projectId
        );
        return stats;
    }

    private Map<Long, Instant> loadLastTaskHistoryActivity(long projectId) {
        Map<Long, Instant> last = new HashMap<>();
        jdbc.query(
            """
            select th.actor_id, max(th.occurred_at) as last_at
            from cf_task_history th
            join cf_task t on t.id = th.task_id
            where t.project_id = ? and t.deleted_at is null
            group by th.actor_id
            """,
            (RowCallbackHandler) rs -> last.put(rs.getLong("actor_id"), toInstant(rs.getTimestamp("last_at"))),
            projectId
        );
        return last;
    }

    static ParticipantContributionDTO toDto(ParticipantRaw raw, int participantCount, int totalDoneTasks, boolean teamHasActiveWork) {
        List<ContributionFlag> flags = new ArrayList<>();
        TaskStats ts = raw.taskStats();
        if (teamHasActiveWork && ts.done() == 0 && raw.commentCount() == 0 && raw.attachmentCount() == 0) {
            flags.add(ContributionFlag.ZERO_ACTIVITY);
        }
        if (
            participantCount >= SKEW_MIN_PARTICIPANTS &&
            totalDoneTasks > 0 &&
            (long) ts.done() * 100L >= (long) totalDoneTasks * SKEW_MIN_PERCENT
        ) {
            flags.add(ContributionFlag.WORKLOAD_SKEW);
        }
        return new ParticipantContributionDTO(
            raw.identity().user(),
            raw.identity().teamRole(),
            raw.identity().activeMember(),
            ts.todo(),
            ts.inProgress(),
            ts.review(),
            ts.done(),
            ts.overdue(),
            raw.returnedFromReviewCount(),
            raw.commentCount(),
            raw.attachmentCount(),
            raw.lastActivityAt(),
            List.copyOf(flags)
        );
    }

    private static Instant toInstant(Timestamp ts) {
        return ts == null ? null : ts.toInstant();
    }

    private static Instant maxInstant(Instant... candidates) {
        Instant max = null;
        for (Instant candidate : candidates) {
            if (candidate != null && (max == null || candidate.isAfter(max))) {
                max = candidate;
            }
        }
        return max;
    }

    private static String safe(String value) {
        return value == null ? "" : value;
    }

    record ParticipantIdentity(AnalyticsUserSummaryDTO user, TeamRole teamRole, boolean activeMember) {}

    record TaskStats(int todo, int inProgress, int review, int done, int overdue) {
        static final TaskStats EMPTY = new TaskStats(0, 0, 0, 0, 0);
    }

    record CountAndLast(int count, Instant lastAt) {
        static final CountAndLast EMPTY = new CountAndLast(0, null);
    }

    record ParticipantRaw(
        ParticipantIdentity identity,
        TaskStats taskStats,
        int returnedFromReviewCount,
        int commentCount,
        int attachmentCount,
        Instant lastActivityAt
    ) {}
}
