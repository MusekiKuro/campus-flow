package com.campusflow.analytics;

import com.campusflow.access.Actor;
import com.campusflow.access.GlobalRoleResolver;
import com.campusflow.analytics.AnalyticsDtos.MentorAnalyticsOverviewDTO;
import com.campusflow.analytics.AnalyticsDtos.MentorPipelineAnalyticsDTO;
import com.campusflow.analytics.AnalyticsDtos.MentorProjectHealthDTO;
import com.campusflow.analytics.AnalyticsDtos.MentorRiskReason;
import com.campusflow.analytics.AnalyticsDtos.ProjectStageFunnelDTO;
import com.campusflow.analytics.AnalyticsDtos.WeeklyVelocityPointDTO;
import com.campusflow.domain.enumeration.GlobalRole;
import com.campusflow.domain.enumeration.ProjectEventType;
import com.campusflow.domain.enumeration.ProjectStatus;
import com.campusflow.shared.ApiException;
import com.campusflow.shared.DeadlinePolicy;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** Computes mentor risk radar overview and pipeline/velocity analytics in Asia/Almaty time. */
@Service
public class MentorAnalyticsService {

    static final int DEADLINE_RISK_DAYS = 7;
    static final int DEADLINE_RISK_MIN_PROGRESS = 50;
    static final int INACTIVE_TEAM_DAYS = 7;
    static final int REVIEW_BOTTLENECK_DAYS = 3;
    static final int MIN_WEEKS = 1;
    static final int MAX_WEEKS = 24;

    private final JdbcTemplate jdbc;
    private final GlobalRoleResolver roles;
    private final Clock clock;

    public MentorAnalyticsService(JdbcTemplate jdbc, GlobalRoleResolver roles, Clock clock) {
        this.jdbc = jdbc;
        this.roles = roles;
        this.clock = clock;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public MentorAnalyticsOverviewDTO overview(Actor actor) {
        return overview(actor, null);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public MentorAnalyticsOverviewDTO overview(Actor actor, Long mentorId) {
        long subjectId = requireSubject(actor, mentorId);
        Instant now = clock.instant();
        LocalDate today = LocalDate.ofInstant(now, DeadlinePolicy.ALMATY);
        Timestamp reviewCutoff = Timestamp.from(now.minus(Duration.ofDays(REVIEW_BOTTLENECK_DAYS)));

        List<ProjectHealthRow> rows = jdbc.query(
            """
            select p.id, p.title, p.team_id, te.name as team_name, p.status, p.deadline, p.problem_flag,
                   (select count(*) from cf_task t where t.project_id = p.id and t.deleted_at is null) as total_tasks,
                   (select count(*) from cf_task t where t.project_id = p.id and t.deleted_at is null and t.status = 'DONE') as done_tasks,
                   (select count(*) from cf_task t where t.project_id = p.id and t.deleted_at is null and t.status <> 'DONE' and t.deadline < ?) as overdue_tasks,
                   (select count(*) from cf_task t where t.project_id = p.id and t.deleted_at is null and t.status = 'REVIEW'
                       and coalesce((select max(th.occurred_at) from cf_task_history th where th.task_id = t.id and th.new_status = 'REVIEW'), t.updated_at) < ?) as stuck_review_tasks,
                   (select count(*) from cf_milestone m where m.project_id = p.id and m.deleted_at is null and m.status = 'COMPLETED' and m.checked_at is null) as unchecked_milestones,
                   (select max(th.occurred_at) from cf_task_history th join cf_task t on t.id = th.task_id where t.project_id = p.id and t.deleted_at is null) as last_task_at,
                   (select max(c.created_at) from cf_comment c where c.project_id = p.id and c.deleted_at is null) as last_comment_at,
                   (select max(f.uploaded_at) from cf_file_attachment f where f.project_id = p.id and f.deleted_at is null) as last_file_at
            from cf_project p
            join cf_team te on te.id = p.team_id
            where p.deleted_at is null
              and te.deleted_at is null
              and te.closed_at is null
              and p.mentor_id = ?
            order by p.id asc
            """,
            (rs, rowNum) -> mapHealthRow(rs),
            today,
            reviewCutoff,
            subjectId
        );

        List<MentorProjectHealthDTO> projects = rows
            .stream()
            .map(row -> evaluateHealth(row, now, today))
            .sorted(
                Comparator.comparingInt((MentorProjectHealthDTO p) -> p.riskReasons().size())
                    .reversed()
                    .thenComparing(MentorProjectHealthDTO::deadline)
                    .thenComparingLong(MentorProjectHealthDTO::projectId)
            )
            .toList();

        long activeProjects = projects
            .stream()
            .filter(p -> p.status() == ProjectStatus.APPROVED || p.status() == ProjectStatus.IN_PROGRESS)
            .count();
        long atRiskProjects = projects
            .stream()
            .filter(p -> !p.riskReasons().isEmpty())
            .count();
        long overdueProjects = projects
            .stream()
            .filter(p -> p.riskReasons().contains(MentorRiskReason.OVERDUE_PROJECT))
            .count();
        long inactiveTeams = projects
            .stream()
            .filter(p -> p.riskReasons().contains(MentorRiskReason.INACTIVE_TEAM))
            .count();
        long reviewBottlenecks = projects
            .stream()
            .filter(p -> p.riskReasons().contains(MentorRiskReason.BOTTLENECK_REVIEW))
            .count();
        long problemProjects = projects.stream().filter(MentorProjectHealthDTO::problemFlag).count();

        return new MentorAnalyticsOverviewDTO(
            projects.size(),
            activeProjects,
            atRiskProjects,
            overdueProjects,
            inactiveTeams,
            reviewBottlenecks,
            problemProjects,
            projects
        );
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public MentorPipelineAnalyticsDTO velocity(Actor actor, int weeks) {
        return velocity(actor, weeks, null);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public MentorPipelineAnalyticsDTO velocity(Actor actor, int weeks, Long mentorId) {
        long subjectId = requireSubject(actor, mentorId);
        if (weeks < MIN_WEEKS || weeks > MAX_WEEKS) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "analytics.invalidWeeks");
        }

        ProjectStageFunnelDTO funnel = stageFunnel(subjectId);
        ReviewRates rates = reviewRates(subjectId);
        List<WeeklyVelocityPointDTO> weeklyVelocity = weeklyVelocity(subjectId, weeks);

        return new MentorPipelineAnalyticsDTO(
            funnel,
            rates.initialRejectionRate(),
            rates.reviewReturnRate(),
            rates.medianReviewWaitHours(),
            weeklyVelocity
        );
    }

    static MentorProjectHealthDTO evaluateHealth(ProjectHealthRow row, Instant now, LocalDate todayAlmaty) {
        int progressPercent = row.totalTasks() == 0 ? 0 : (int) Math.min(100, Math.round((row.doneTasks() * 100.0) / row.totalTasks()));

        Instant lastActivityAt = maxInstant(row.lastTaskAt(), row.lastCommentAt(), row.lastFileAt());
        Integer daysSinceActivity =
            lastActivityAt == null
                ? null
                : (int) Math.max(0, ChronoUnit.DAYS.between(LocalDate.ofInstant(lastActivityAt, DeadlinePolicy.ALMATY), todayAlmaty));

        List<MentorRiskReason> reasons = new ArrayList<>();
        if (row.problemFlag()) {
            reasons.add(MentorRiskReason.PROBLEM_FLAG);
        }
        if (row.status() != ProjectStatus.COMPLETED && row.deadline().isBefore(todayAlmaty)) {
            reasons.add(MentorRiskReason.OVERDUE_PROJECT);
        }
        if (row.status() != ProjectStatus.COMPLETED && row.status() != ProjectStatus.REJECTED) {
            long daysLeft = ChronoUnit.DAYS.between(todayAlmaty, row.deadline());
            if (daysLeft >= 0 && daysLeft <= DEADLINE_RISK_DAYS && progressPercent < DEADLINE_RISK_MIN_PROGRESS) {
                reasons.add(MentorRiskReason.DEADLINE_AT_RISK);
            }
        }
        if (row.status() == ProjectStatus.IN_PROGRESS) {
            Instant inactiveCutoff = now.minus(Duration.ofDays(INACTIVE_TEAM_DAYS));
            if (lastActivityAt == null || lastActivityAt.isBefore(inactiveCutoff)) {
                reasons.add(MentorRiskReason.INACTIVE_TEAM);
            }
        }
        if (row.stuckReviewTasks() > 0 || row.uncheckedMilestones() > 0) {
            reasons.add(MentorRiskReason.BOTTLENECK_REVIEW);
        }

        return new MentorProjectHealthDTO(
            row.projectId(),
            row.title(),
            row.teamId(),
            row.teamName(),
            row.status(),
            row.deadline(),
            progressPercent,
            lastActivityAt,
            daysSinceActivity,
            List.copyOf(reasons),
            row.overdueTasks(),
            row.uncheckedMilestones(),
            row.problemFlag()
        );
    }

    private ProjectStageFunnelDTO stageFunnel(long mentorId) {
        Map<ProjectStatus, Long> counts = new EnumMap<>(ProjectStatus.class);
        for (ProjectStatus status : ProjectStatus.values()) {
            counts.put(status, 0L);
        }
        jdbc.query(
            """
            select p.status, count(*) as cnt
            from cf_project p
            join cf_team te on te.id = p.team_id
            where p.deleted_at is null and te.deleted_at is null and p.mentor_id = ?
            group by p.status
            """,
            (RowCallbackHandler) rs -> {
                ProjectStatus status = ProjectStatus.valueOf(rs.getString("status"));
                counts.put(status, rs.getLong("cnt"));
            },
            mentorId
        );
        return new ProjectStageFunnelDTO(
            counts.get(ProjectStatus.DRAFT),
            counts.get(ProjectStatus.SUBMITTED),
            counts.get(ProjectStatus.APPROVED),
            counts.get(ProjectStatus.REJECTED),
            counts.get(ProjectStatus.IN_PROGRESS),
            counts.get(ProjectStatus.REVIEW),
            counts.get(ProjectStatus.COMPLETED)
        );
    }

    private ReviewRates reviewRates(long mentorId) {
        List<ProjectHistoryRow> history = jdbc.query(
            """
            select ph.project_id, ph.event_type, ph.previous_status, ph.new_status, ph.occurred_at
            from cf_project_history ph
            join cf_project p on p.id = ph.project_id
            join cf_team te on te.id = p.team_id
            where p.deleted_at is null and te.deleted_at is null and p.mentor_id = ?
              and ph.event_type in ('APPROVED', 'REJECTED', 'FINAL_SUBMITTED', 'RETURNED', 'COMPLETED')
            order by ph.project_id asc, ph.occurred_at asc, ph.id asc
            """,
            (rs, rowNum) ->
                new ProjectHistoryRow(
                    rs.getLong("project_id"),
                    ProjectEventType.valueOf(rs.getString("event_type")),
                    rs.getTimestamp("occurred_at").toInstant()
                ),
            mentorId
        );

        long approved = 0;
        long rejected = 0;
        long returned = 0;
        long completed = 0;
        Map<Long, Instant> reviewEnteredAt = new HashMap<>();
        List<Double> reviewWaitHours = new ArrayList<>();

        for (ProjectHistoryRow row : history) {
            switch (row.eventType()) {
                case APPROVED -> approved++;
                case REJECTED -> rejected++;
                case FINAL_SUBMITTED -> reviewEnteredAt.put(row.projectId(), row.occurredAt());
                case RETURNED -> {
                    returned++;
                    Instant entered = reviewEnteredAt.remove(row.projectId());
                    if (entered != null && !row.occurredAt().isBefore(entered)) {
                        reviewWaitHours.add(Duration.between(entered, row.occurredAt()).toMinutes() / 60.0);
                    }
                }
                case COMPLETED -> {
                    completed++;
                    Instant entered = reviewEnteredAt.remove(row.projectId());
                    if (entered != null && !row.occurredAt().isBefore(entered)) {
                        reviewWaitHours.add(Duration.between(entered, row.occurredAt()).toMinutes() / 60.0);
                    }
                }
                default -> {
                }
            }
        }

        double initialRejectionRate = approved + rejected == 0 ? 0.0 : (double) rejected / (approved + rejected);
        double reviewReturnRate = returned + completed == 0 ? 0.0 : (double) returned / (returned + completed);
        Double medianWait = computeMedian(reviewWaitHours);
        return new ReviewRates(initialRejectionRate, reviewReturnRate, medianWait);
    }

    static Double computeMedian(List<Double> values) {
        if (values.isEmpty()) {
            return null;
        }
        List<Double> sorted = values.stream().sorted().toList();
        int n = sorted.size();
        if (n % 2 == 1) {
            return sorted.get(n / 2);
        }
        return (sorted.get(n / 2 - 1) + sorted.get(n / 2)) / 2.0;
    }

    private List<WeeklyVelocityPointDTO> weeklyVelocity(long mentorId, int weeks) {
        LocalDate today = LocalDate.ofInstant(clock.instant(), DeadlinePolicy.ALMATY);
        LocalDate currentWeekStart = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        LocalDate firstWeekStart = currentWeekStart.minusWeeks(weeks - 1L);
        Instant rangeStart = firstWeekStart.atStartOfDay(DeadlinePolicy.ALMATY).toInstant();
        Instant rangeEnd = currentWeekStart.plusWeeks(1).atStartOfDay(DeadlinePolicy.ALMATY).toInstant();

        Map<LocalDate, int[]> buckets = new HashMap<>();
        for (int i = 0; i < weeks; i++) {
            buckets.put(firstWeekStart.plusWeeks(i), new int[3]);
        }

        Timestamp startTs = Timestamp.from(rangeStart);
        Timestamp endTs = Timestamp.from(rangeEnd);

        jdbc.query(
            """
            select t.created_at
            from cf_task t
            join cf_project p on p.id = t.project_id
            join cf_team te on te.id = p.team_id
            where p.deleted_at is null and te.deleted_at is null and p.mentor_id = ?
              and t.deleted_at is null and t.created_at >= ? and t.created_at < ?
            """,
            (RowCallbackHandler) rs -> {
                LocalDate week = weekStartAlmaty(rs.getTimestamp("created_at").toInstant());
                int[] counts = buckets.get(week);
                if (counts != null) counts[0]++;
            },
            mentorId,
            startTs,
            endTs
        );

        jdbc.query(
            """
            select th.occurred_at
            from cf_task_history th
            join cf_task t on t.id = th.task_id
            join cf_project p on p.id = t.project_id
            join cf_team te on te.id = p.team_id
            where p.deleted_at is null and te.deleted_at is null and p.mentor_id = ?
              and t.deleted_at is null and th.new_status = 'DONE'
              and th.occurred_at >= ? and th.occurred_at < ?
            """,
            (RowCallbackHandler) rs -> {
                LocalDate week = weekStartAlmaty(rs.getTimestamp("occurred_at").toInstant());
                int[] counts = buckets.get(week);
                if (counts != null) counts[1]++;
            },
            mentorId,
            startTs,
            endTs
        );

        jdbc.query(
            """
            select m.completed_at
            from cf_milestone m
            join cf_project p on p.id = m.project_id
            join cf_team te on te.id = p.team_id
            where p.deleted_at is null and te.deleted_at is null and p.mentor_id = ?
              and m.deleted_at is null and m.status = 'COMPLETED' and m.completed_at is not null
              and m.completed_at >= ? and m.completed_at < ?
            """,
            (RowCallbackHandler) rs -> {
                LocalDate week = weekStartAlmaty(rs.getTimestamp("completed_at").toInstant());
                int[] counts = buckets.get(week);
                if (counts != null) counts[2]++;
            },
            mentorId,
            startTs,
            endTs
        );

        List<WeeklyVelocityPointDTO> points = new ArrayList<>(weeks);
        for (int i = 0; i < weeks; i++) {
            LocalDate weekStart = firstWeekStart.plusWeeks(i);
            int[] counts = buckets.get(weekStart);
            points.add(new WeeklyVelocityPointDTO(weekStart, counts[0], counts[1], counts[2]));
        }
        return points;
    }

    static LocalDate weekStartAlmaty(Instant instant) {
        return LocalDate.ofInstant(instant, DeadlinePolicy.ALMATY).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
    }

    private long requireSubject(Actor actor, Long mentorId) {
        roles.requireCurrent(actor);
        return MentorAnalyticsSubject.resolve(jdbc, actor, mentorId);
    }

    private static ProjectHealthRow mapHealthRow(ResultSet rs) throws SQLException {
        return new ProjectHealthRow(
            rs.getLong("id"),
            rs.getString("title"),
            rs.getLong("team_id"),
            rs.getString("team_name"),
            ProjectStatus.valueOf(rs.getString("status")),
            rs.getDate("deadline").toLocalDate(),
            rs.getBoolean("problem_flag"),
            rs.getInt("total_tasks"),
            rs.getInt("done_tasks"),
            rs.getInt("overdue_tasks"),
            rs.getInt("stuck_review_tasks"),
            rs.getInt("unchecked_milestones"),
            toInstant(rs.getTimestamp("last_task_at")),
            toInstant(rs.getTimestamp("last_comment_at")),
            toInstant(rs.getTimestamp("last_file_at"))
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

    record ProjectHealthRow(
        long projectId,
        String title,
        long teamId,
        String teamName,
        ProjectStatus status,
        LocalDate deadline,
        boolean problemFlag,
        int totalTasks,
        int doneTasks,
        int overdueTasks,
        int stuckReviewTasks,
        int uncheckedMilestones,
        Instant lastTaskAt,
        Instant lastCommentAt,
        Instant lastFileAt
    ) {}

    private record ProjectHistoryRow(long projectId, ProjectEventType eventType, Instant occurredAt) {}

    private record ReviewRates(double initialRejectionRate, double reviewReturnRate, Double medianReviewWaitHours) {}
}
