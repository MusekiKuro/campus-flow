package com.campusflow.analytics;

import com.campusflow.access.Actor;
import com.campusflow.access.GlobalRoleResolver;
import com.campusflow.analytics.AdminAnalyticsDtos.AdminCategorySummaryDTO;
import com.campusflow.analytics.AdminAnalyticsDtos.AdminMentorAnalyticsDTO;
import com.campusflow.analytics.AdminAnalyticsDtos.AdminMentorLoadDTO;
import com.campusflow.analytics.AdminAnalyticsDtos.EvaluationCalibrationDTO;
import com.campusflow.analytics.AdminAnalyticsDtos.ReactionTimeDTO;
import com.campusflow.analytics.AnalyticsComparisonDtos.MetricComparisonDTO;
import com.campusflow.analytics.AnalyticsComparisonDtos.PeriodComparisonDTO;
import com.campusflow.domain.enumeration.GlobalRole;
import com.campusflow.domain.enumeration.ProjectEventType;
import com.campusflow.shared.ApiException;
import com.campusflow.shared.DeadlinePolicy;
import java.sql.Date;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Department workload and calibration analytics for ADMIN. Only live projects (not soft-deleted, in a live team) and
 * active MENTOR users are counted, so deleted projects and deactivated users never distort the queue figures.
 */
@Service
public class AdminMentorAnalyticsService {

    /** Minimum number of evaluations before a mentor's averages are considered representative. */
    static final int CALIBRATION_MIN_SAMPLE = 3;

    private static final double MILLIS_PER_HOUR = 3_600_000d;

    /** Live projects with their completion instant; the optional period filter is appended after this derived table. */
    private static final String PROJECT_BASE = """
    select b.id, b.mentor_id, b.category_id, b.status, b.deadline, b.problem_flag, b.submission_number, b.completed_at
    from (
        select pr.id, pr.mentor_id, pr.category_id, pr.status, pr.deadline, pr.problem_flag, pr.submission_number, pr.start_date,
               (select max(ph.occurred_at) from cf_project_history ph where ph.project_id = pr.id and ph.event_type = 'COMPLETED') as completed_at
        from cf_project pr
        join cf_team te on te.id = pr.team_id
        where pr.deleted_at is null and te.deleted_at is null
    ) b
    """;

    private final JdbcTemplate jdbc;
    private final GlobalRoleResolver roles;
    private final Clock clock;

    public AdminMentorAnalyticsService(JdbcTemplate jdbc, GlobalRoleResolver roles, Clock clock) {
        this.jdbc = jdbc;
        this.roles = roles;
        this.clock = clock;
    }

    /** All-time department analytics (the behaviour before ANALYTICS-02). */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public AdminMentorAnalyticsDTO mentors(Actor actor) {
        return mentors(actor, AnalyticsPeriod.ALL_TIME);
    }

    /**
     * Department analytics for a period. Attribution: a project belongs to the period when its planned span
     * [start, deadline] intersects it or it was completed inside it; the "completed" counter follows the date of the
     * COMPLETED event, review reaction times follow the date of the mentor's decision, evaluation figures follow the
     * date the evaluation was recorded. The other status counters describe the current state of the projects that
     * belong to the period. The comparison block holds the key metrics for the preceding period of equal length and is
     * absent for all time.
     */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public AdminMentorAnalyticsDTO mentors(Actor actor, AnalyticsPeriod period) {
        requireAccess(actor);
        Instant now = clock.instant();
        LocalDate today = LocalDate.ofInstant(now, DeadlinePolicy.ALMATY);

        List<DatedReaction> reactions = datedReactions(historyEvents());
        Computed current = compute(period, today, reactions);
        PeriodComparisonDTO comparison = null;
        if (!period.isAll()) {
            Computed previous = compute(period.previous(), today, reactions);
            comparison = AnalyticsComparisonDtos.comparison(period, summaryMetrics(current, previous));
        }
        return new AdminMentorAnalyticsDTO(
            now,
            CALIBRATION_MIN_SAMPLE,
            current.departmentAverage(),
            current.mentors(),
            current.categories(),
            period.toDto(),
            comparison
        );
    }

    /** The single access check shared by the analytics read and its exports. */
    void requireAccess(Actor actor) {
        roles.requireCurrent(actor);
        if (!actor.role().isDepartmentViewer()) {
            throw ApiException.forbidden();
        }
    }

    private static List<MetricComparisonDTO> summaryMetrics(Computed current, Computed previous) {
        return List.of(
            AnalyticsComparisonDtos.metric("assignedProjects", current.assigned(), previous.assigned()),
            AnalyticsComparisonDtos.metric("completedProjects", current.completed(), previous.completed()),
            AnalyticsComparisonDtos.metric("initialReviewMedianHours", current.initial().medianHours(), previous.initial().medianHours()),
            AnalyticsComparisonDtos.metric(
                "finalReviewMedianHours",
                current.finalReview().medianHours(),
                previous.finalReview().medianHours()
            ),
            AnalyticsComparisonDtos.metric("evaluatedCount", current.evaluated(), previous.evaluated()),
            AnalyticsComparisonDtos.metric("averageScore", current.departmentAverage(), previous.departmentAverage())
        );
    }

    private Computed compute(AnalyticsPeriod period, LocalDate today, List<DatedReaction> allReactions) {
        List<Object> loadParams = new ArrayList<>();
        String completedPredicate = completedPredicate(period, loadParams);
        loadParams.add(today);
        String projectFilter = projectFilter(period, loadParams);
        List<LoadRow> loads = jdbc.query(
            """
            select u.id, coalesce(u.first_name, '') as first_name, coalesce(u.last_name, '') as last_name,
                   count(p.id) as assigned,
                   count(p.id) filter (where p.status in ('APPROVED', 'IN_PROGRESS')) as active,
                   count(p.id) filter (where p.status in ('SUBMITTED', 'REVIEW')) as pending_review,
                   count(p.id) filter (where %s) as completed,
                   count(p.id) filter (where p.status in ('SUBMITTED', 'APPROVED', 'IN_PROGRESS', 'REVIEW') and p.deadline < ?) as overdue,
                   count(p.id) filter (where p.problem_flag and p.status <> 'COMPLETED') as problems
            from jhi_user u
            left join (%s%s) p on p.mentor_id = u.id
            where u.activated and u.deleted_at is null and cf_is_mentor(u.id)
            group by u.id, u.first_name, u.last_name
            order by lower(coalesce(u.last_name, '')), lower(coalesce(u.first_name, '')), u.id
            """.formatted(completedPredicate, PROJECT_BASE, projectFilter),
            (rs, rowNum) ->
                new LoadRow(
                    rs.getLong("id"),
                    rs.getString("first_name"),
                    rs.getString("last_name"),
                    rs.getInt("assigned"),
                    rs.getInt("active"),
                    rs.getInt("pending_review"),
                    rs.getInt("completed"),
                    rs.getInt("overdue"),
                    rs.getInt("problems")
                ),
            loadParams.toArray()
        );

        Map<Long, List<Long>> initialWaits = new HashMap<>();
        Map<Long, List<Long>> finalWaits = new HashMap<>();
        List<Long> allInitial = new ArrayList<>();
        List<Long> allFinal = new ArrayList<>();
        for (DatedReaction dated : allReactions) {
            if (!period.contains(dated.decidedAt())) {
                continue;
            }
            Reaction reaction = dated.reaction();
            boolean initial = reaction.kind() == ReactionKind.INITIAL;
            (initial ? initialWaits : finalWaits).computeIfAbsent(reaction.mentorId(), id -> new ArrayList<>()).add(reaction.millis());
            (initial ? allInitial : allFinal).add(reaction.millis());
        }

        Map<Long, EvaluationAggregate> evaluations = new HashMap<>();
        List<Object> evaluationParams = new ArrayList<>();
        String evaluationPeriod = "";
        if (!period.isAll()) {
            evaluationPeriod = " and e.created_at >= ? and e.created_at < ?";
            evaluationParams.add(period.fromTimestamp());
            evaluationParams.add(period.toExclusiveTimestamp());
        }
        jdbc.query(
            """
            select e.mentor_id, count(*) as cnt, avg(e.total_score) as total, avg(e.idea_score) as idea,
                   avg(e.implementation_score) as impl, avg(e.task_score) as task,
                   avg(e.technical_score) as tech, avg(e.presentation_score) as pres
            from cf_evaluation e
            join cf_project p on p.id = e.project_id
            join cf_team te on te.id = p.team_id
            where p.deleted_at is null and te.deleted_at is null%s
            group by e.mentor_id
            """.formatted(evaluationPeriod),
            rs -> {
                evaluations.put(
                    rs.getLong("mentor_id"),
                    new EvaluationAggregate(
                        rs.getInt("cnt"),
                        rs.getDouble("total"),
                        rs.getDouble("idea"),
                        rs.getDouble("impl"),
                        rs.getDouble("task"),
                        rs.getDouble("tech"),
                        rs.getDouble("pres")
                    )
                );
            },
            evaluationParams.toArray()
        );

        List<AdminMentorLoadDTO> mentors = new ArrayList<>();
        double weightedTotal = 0;
        int weightedCount = 0;
        int assigned = 0;
        int completed = 0;
        for (LoadRow row : loads) {
            EvaluationAggregate evaluation = evaluations.get(row.userId());
            if (evaluation != null) {
                weightedTotal += evaluation.total() * evaluation.count();
                weightedCount += evaluation.count();
            }
            assigned += row.assigned();
            completed += row.completed();
            mentors.add(
                new AdminMentorLoadDTO(
                    row.userId(),
                    row.firstName(),
                    row.lastName(),
                    row.assigned(),
                    row.active(),
                    row.pendingReview(),
                    row.completed(),
                    row.overdue(),
                    row.problems(),
                    reactionTime(initialWaits.get(row.userId())),
                    reactionTime(finalWaits.get(row.userId())),
                    calibration(evaluation)
                )
            );
        }

        return new Computed(
            mentors,
            categories(period),
            weightedCount == 0 ? null : round1(weightedTotal / weightedCount),
            weightedCount,
            assigned,
            completed,
            reactionTime(allInitial),
            reactionTime(allFinal)
        );
    }

    /** Predicate for "completed": the current status for all time, otherwise completed inside the period. */
    private static String completedPredicate(AnalyticsPeriod period, List<Object> params) {
        if (period.isAll()) {
            return "p.status = 'COMPLETED'";
        }
        params.add(period.fromTimestamp());
        params.add(period.toExclusiveTimestamp());
        return "p.status = 'COMPLETED' and p.completed_at >= ? and p.completed_at < ?";
    }

    /** Projects belonging to the period: planned span intersects it, or completed inside it. */
    private static String projectFilter(AnalyticsPeriod period, List<Object> params) {
        if (period.isAll()) {
            return "";
        }
        params.add(Date.valueOf(period.to()));
        params.add(Date.valueOf(period.from()));
        params.add(period.fromTimestamp());
        params.add(period.toExclusiveTimestamp());
        return " where (b.start_date <= ? and b.deadline >= ?) or (b.status = 'COMPLETED' and b.completed_at >= ? and b.completed_at < ?)";
    }

    private List<AdminCategorySummaryDTO> categories(AnalyticsPeriod period) {
        List<Object> params = new ArrayList<>();
        String completedPredicate = completedPredicate(period, params);
        String projectFilter = projectFilter(period, params);
        return jdbc.query(
            """
            select c.id, c.name_kk, c.name_ru, c.name_en,
                   count(p.id) filter (where p.status <> 'DRAFT' or p.submission_number > 0) as submitted,
                   count(p.id) filter (where p.status in ('APPROVED', 'IN_PROGRESS')) as in_progress,
                   count(p.id) filter (where %s) as completed
            from cf_category c
            left join (%s%s) p on p.category_id = c.id
            where c.deleted_at is null
            group by c.id, c.name_kk, c.name_ru, c.name_en
            order by c.id
            """.formatted(completedPredicate, PROJECT_BASE, projectFilter),
            (rs, rowNum) ->
                new AdminCategorySummaryDTO(
                    rs.getLong("id"),
                    rs.getString("name_kk"),
                    rs.getString("name_ru"),
                    rs.getString("name_en"),
                    rs.getInt("submitted"),
                    rs.getInt("in_progress"),
                    rs.getInt("completed")
                ),
            params.toArray()
        );
    }

    private List<HistoryEvent> historyEvents() {
        return jdbc.query(
            """
            select ph.project_id, ph.event_type, ph.actor_id, ph.occurred_at
            from cf_project_history ph
            join cf_project p on p.id = ph.project_id
            join cf_team te on te.id = p.team_id
            where p.deleted_at is null and te.deleted_at is null
              and ph.event_type in ('SUBMITTED', 'WITHDRAWN', 'APPROVED', 'REJECTED', 'FINAL_SUBMITTED', 'RETURNED', 'COMPLETED')
            order by ph.project_id, ph.occurred_at, ph.id
            """,
            (rs, rowNum) ->
                new HistoryEvent(
                    rs.getLong("project_id"),
                    ProjectEventType.valueOf(rs.getString("event_type")),
                    rs.getLong("actor_id"),
                    rs.getTimestamp("occurred_at").toInstant()
                )
        );
    }

    // ---- pure calculations (unit tested) -------------------------------------------------------------------------

    enum ReactionKind {
        INITIAL,
        FINAL,
    }

    record HistoryEvent(long projectId, ProjectEventType type, long actorId, Instant at) {}

    record Reaction(ReactionKind kind, long mentorId, long millis) {}

    /** A reaction together with the instant of the closing decision, which decides the period it belongs to. */
    record DatedReaction(Reaction reaction, Instant decidedAt) {}

    record LoadRow(
        long userId,
        String firstName,
        String lastName,
        int assigned,
        int active,
        int pendingReview,
        int completed,
        int overdue,
        int problems
    ) {}

    record EvaluationAggregate(
        int count,
        double total,
        double idea,
        double implementation,
        double task,
        double technical,
        double presentation
    ) {}

    private record Computed(
        List<AdminMentorLoadDTO> mentors,
        List<AdminCategorySummaryDTO> categories,
        Double departmentAverage,
        int evaluated,
        int assigned,
        int completed,
        ReactionTimeDTO initial,
        ReactionTimeDTO finalReview
    ) {}

    /**
     * Pairs every submission with the decision that closes it. Events must be ordered by project, then time. SUBMITTED
     * waits for APPROVED/REJECTED; FINAL_SUBMITTED waits for COMPLETED/RETURNED. A withdrawal or a newer submission
     * drops the unanswered one, so only answered submissions contribute, attributed to the deciding mentor.
     */
    static List<Reaction> reactions(List<HistoryEvent> events) {
        return datedReactions(events).stream().map(DatedReaction::reaction).toList();
    }

    static List<DatedReaction> datedReactions(List<HistoryEvent> events) {
        List<DatedReaction> result = new ArrayList<>();
        long currentProject = Long.MIN_VALUE;
        Instant pendingInitial = null;
        Instant pendingFinal = null;
        for (HistoryEvent event : events) {
            if (event.projectId() != currentProject) {
                currentProject = event.projectId();
                pendingInitial = null;
                pendingFinal = null;
            }
            switch (event.type()) {
                case SUBMITTED -> pendingInitial = event.at();
                case WITHDRAWN -> pendingInitial = null;
                case APPROVED, REJECTED -> {
                    if (pendingInitial != null) {
                        result.add(
                            new DatedReaction(
                                new Reaction(ReactionKind.INITIAL, event.actorId(), wait(pendingInitial, event.at())),
                                event.at()
                            )
                        );
                        pendingInitial = null;
                    }
                }
                case FINAL_SUBMITTED -> pendingFinal = event.at();
                case COMPLETED, RETURNED -> {
                    if (pendingFinal != null) {
                        result.add(
                            new DatedReaction(new Reaction(ReactionKind.FINAL, event.actorId(), wait(pendingFinal, event.at())), event.at())
                        );
                        pendingFinal = null;
                    }
                }
                default -> {
                }
            }
        }
        return result;
    }

    private static long wait(Instant from, Instant to) {
        return Math.max(0, to.toEpochMilli() - from.toEpochMilli());
    }

    static ReactionTimeDTO reactionTime(List<Long> millis) {
        if (millis == null || millis.isEmpty()) {
            return new ReactionTimeDTO(0, null, null);
        }
        List<Long> sorted = new ArrayList<>(millis);
        sorted.sort(null);
        int size = sorted.size();
        double median = size % 2 == 1 ? sorted.get(size / 2) : (sorted.get(size / 2 - 1) + sorted.get(size / 2)) / 2d;
        double average = sorted.stream().mapToLong(Long::longValue).average().orElse(0);
        return new ReactionTimeDTO(size, round1(median / MILLIS_PER_HOUR), round1(average / MILLIS_PER_HOUR));
    }

    static EvaluationCalibrationDTO calibration(EvaluationAggregate evaluation) {
        if (evaluation == null || evaluation.count() == 0) {
            return new EvaluationCalibrationDTO(0, false, null, null, null, null, null, null);
        }
        return new EvaluationCalibrationDTO(
            evaluation.count(),
            evaluation.count() >= CALIBRATION_MIN_SAMPLE,
            round1(evaluation.total()),
            round1((evaluation.idea() / 15) * 100),
            round1((evaluation.implementation() / 30) * 100),
            round1((evaluation.task() / 20) * 100),
            round1((evaluation.technical() / 20) * 100),
            round1((evaluation.presentation() / 15) * 100)
        );
    }

    static double round1(double value) {
        return Math.round(value * 10d) / 10d;
    }
}
