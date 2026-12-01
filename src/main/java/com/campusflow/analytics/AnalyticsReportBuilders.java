package com.campusflow.analytics;

import static com.campusflow.analytics.AnalyticsReportText.number;
import static com.campusflow.analytics.AnalyticsReportText.text;

import com.campusflow.analytics.AdminAnalyticsDtos.AdminCategorySummaryDTO;
import com.campusflow.analytics.AdminAnalyticsDtos.AdminMentorAnalyticsDTO;
import com.campusflow.analytics.AdminAnalyticsDtos.AdminMentorLoadDTO;
import com.campusflow.analytics.AnalyticsDtos.MentorAnalyticsOverviewDTO;
import com.campusflow.analytics.AnalyticsDtos.MentorPipelineAnalyticsDTO;
import com.campusflow.analytics.AnalyticsDtos.MentorRubricAnalyticsDTO;
import com.campusflow.analytics.AnalyticsDtos.RubricCriterionStatDTO;
import com.campusflow.analytics.AnalyticsDtos.ScoreBucketDTO;
import com.campusflow.analytics.AnalyticsDtos.WeeklyVelocityPointDTO;
import com.campusflow.analytics.AnalyticsReport.Table;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/** Turns analytics DTOs into localised {@link AnalyticsReport}s. Pure functions, unit tested. */
final class AnalyticsReportBuilders {

    private AnalyticsReportBuilders() {}

    static AnalyticsReport department(AdminMentorAnalyticsDTO data, AnalyticsPeriod period, String lang) {
        List<String> meta = new ArrayList<>();
        meta.add(AnalyticsReportText.periodLine(lang, period));
        if (data.comparison() != null) {
            meta.add(AnalyticsReportText.comparedWithLine(lang, data.comparison()));
        }
        meta.add(text(lang, "generated") + ": " + AnalyticsReportText.stamp(data.generatedAt()));
        if (data.departmentAverageScore() != null) {
            meta.add(text(lang, "deptAverage") + ": " + number(lang, data.departmentAverageScore()));
        }

        List<Table> tables = new ArrayList<>();
        if (data.comparison() != null) {
            tables.add(AnalyticsReportText.comparisonTable(lang, data.comparison()));
        }

        List<List<String>> workload = new ArrayList<>();
        List<List<String>> reaction = new ArrayList<>();
        List<List<String>> rubric = new ArrayList<>();
        for (AdminMentorLoadDTO mentor : data.mentors()) {
            String name = (mentor.firstName() + " " + mentor.lastName()).trim();
            workload.add(
                List.of(
                    name,
                    number(lang, mentor.assignedCount()),
                    number(lang, mentor.activeCount()),
                    number(lang, mentor.pendingReviewCount()),
                    number(lang, mentor.completedCount()),
                    number(lang, mentor.overdueCount()),
                    number(lang, mentor.problemCount())
                )
            );
            reaction.add(
                List.of(
                    name,
                    number(lang, mentor.initialReview().medianHours()),
                    number(lang, mentor.initialReview().averageHours()),
                    number(lang, mentor.initialReview().sampleCount()),
                    number(lang, mentor.finalReview().medianHours()),
                    number(lang, mentor.finalReview().averageHours()),
                    number(lang, mentor.finalReview().sampleCount()),
                    number(lang, mentor.calibration().evaluatedCount()),
                    number(lang, mentor.calibration().averageTotalScore())
                )
            );
            rubric.add(
                List.of(
                    name,
                    number(lang, mentor.calibration().ideaPercent()),
                    number(lang, mentor.calibration().implementationPercent()),
                    number(lang, mentor.calibration().taskPercent()),
                    number(lang, mentor.calibration().technicalPercent()),
                    number(lang, mentor.calibration().presentationPercent())
                )
            );
        }
        tables.add(
            new Table(
                text(lang, "mentorWorkload"),
                List.of(
                    text(lang, "mentor"),
                    text(lang, "assigned"),
                    text(lang, "active"),
                    text(lang, "pendingReview"),
                    text(lang, "completed"),
                    text(lang, "overdue"),
                    text(lang, "problems")
                ),
                workload
            )
        );
        tables.add(
            new Table(
                text(lang, "mentorReaction"),
                List.of(
                    text(lang, "mentor"),
                    text(lang, "initialMedian"),
                    text(lang, "initialMean"),
                    text(lang, "initialCount"),
                    text(lang, "finalMedian"),
                    text(lang, "finalMean"),
                    text(lang, "finalCount"),
                    text(lang, "evaluated"),
                    text(lang, "averageScore")
                ),
                reaction
            )
        );
        tables.add(
            new Table(
                text(lang, "mentorRubric"),
                List.of(
                    text(lang, "mentor"),
                    text(lang, "idea"),
                    text(lang, "implementation"),
                    text(lang, "taskScore"),
                    text(lang, "technical"),
                    text(lang, "presentation")
                ),
                rubric
            )
        );

        List<List<String>> categories = new ArrayList<>();
        for (AdminCategorySummaryDTO category : data.categories()) {
            String name = switch (lang) {
                case "kk" -> category.nameKk();
                case "ru" -> category.nameRu();
                default -> category.nameEn();
            };
            categories.add(
                List.of(
                    name,
                    number(lang, category.submittedCount()),
                    number(lang, category.inProgressCount()),
                    number(lang, category.completedCount())
                )
            );
        }
        tables.add(
            new Table(
                text(lang, "categories"),
                List.of(text(lang, "category"), text(lang, "submitted"), text(lang, "inProgress"), text(lang, "completed")),
                categories
            )
        );
        return new AnalyticsReport(text(lang, "deptTitle"), meta, tables);
    }

    static AnalyticsReport mentor(
        MentorAnalyticsOverviewDTO overview,
        MentorPipelineAnalyticsDTO pipeline,
        MentorRubricAnalyticsDTO rubric,
        AnalyticsPeriod period,
        Instant generatedAt,
        String lang
    ) {
        List<String> meta = new ArrayList<>();
        meta.add(AnalyticsReportText.periodLine(lang, period));
        if (overview.comparison() != null) {
            meta.add(AnalyticsReportText.comparedWithLine(lang, overview.comparison()));
        }
        meta.add(text(lang, "generated") + ": " + AnalyticsReportText.stamp(generatedAt));

        List<Table> tables = new ArrayList<>();
        // key metrics of the three blocks, each with its comparison when a period is chosen
        List<List<String>> kpis = new ArrayList<>();
        kpis.add(List.of(text(lang, "totalProjects"), number(lang, overview.totalProjects())));
        kpis.add(List.of(text(lang, "activeProjects"), number(lang, overview.activeProjects())));
        kpis.add(List.of(text(lang, "atRiskProjects"), number(lang, overview.atRiskProjects())));
        kpis.add(List.of(text(lang, "overdueProjects"), number(lang, overview.overdueProjects())));
        kpis.add(List.of(text(lang, "inactiveTeams"), number(lang, overview.inactiveTeams())));
        kpis.add(List.of(text(lang, "reviewBottlenecks"), number(lang, overview.reviewBottlenecks())));
        kpis.add(List.of(text(lang, "problemProjects"), number(lang, overview.problemProjects())));
        kpis.add(List.of(text(lang, "initialRejectionRate"), number(lang, round1(pipeline.initialRejectionRate() * 100))));
        kpis.add(List.of(text(lang, "reviewReturnRate"), number(lang, round1(pipeline.reviewReturnRate() * 100))));
        kpis.add(List.of(text(lang, "medianReviewWaitHours"), number(lang, pipeline.medianReviewWaitHours())));
        kpis.add(List.of(text(lang, "evaluatedCount"), number(lang, rubric.evaluatedCount())));
        kpis.add(List.of(text(lang, "averageTotalScore"), number(lang, rubric.evaluatedCount() == 0 ? null : rubric.averageTotalScore())));
        tables.add(new Table(text(lang, "summary"), List.of(text(lang, "metric"), text(lang, "current")), kpis));

        for (var comparison : new AnalyticsComparisonDtos.PeriodComparisonDTO[] {
            overview.comparison(),
            pipeline.comparison(),
            rubric.comparison(),
        }) {
            if (comparison != null) {
                tables.add(AnalyticsReportText.comparisonTable(lang, comparison));
            }
        }

        var funnel = pipeline.stageFunnel();
        List<List<String>> stages = List.of(
            List.of(text(lang, "DRAFT"), number(lang, funnel.draft())),
            List.of(text(lang, "SUBMITTED"), number(lang, funnel.submitted())),
            List.of(text(lang, "APPROVED"), number(lang, funnel.approved())),
            List.of(text(lang, "REJECTED"), number(lang, funnel.rejected())),
            List.of(text(lang, "IN_PROGRESS"), number(lang, funnel.inProgress())),
            List.of(text(lang, "REVIEW"), number(lang, funnel.review())),
            List.of(text(lang, "COMPLETED"), number(lang, funnel.completed()))
        );
        tables.add(new Table(text(lang, "funnel"), List.of(text(lang, "status"), text(lang, "count")), stages));

        List<List<String>> weeks = new ArrayList<>();
        for (WeeklyVelocityPointDTO point : pipeline.weeklyVelocity()) {
            weeks.add(
                List.of(
                    point.weekStart().toString(),
                    number(lang, point.tasksCreated()),
                    number(lang, point.tasksDone()),
                    number(lang, point.milestonesCompleted())
                )
            );
        }
        tables.add(
            new Table(
                text(lang, "velocity"),
                List.of(text(lang, "weekStart"), text(lang, "tasksCreated"), text(lang, "tasksDone"), text(lang, "milestones")),
                weeks
            )
        );

        List<List<String>> criteria = new ArrayList<>();
        for (RubricCriterionStatDTO criterion : rubric.criteria()) {
            criteria.add(
                List.of(
                    text(lang, criterionKey(criterion.criterion())),
                    number(lang, criterion.maxPoints()),
                    number(lang, criterion.avgScore()),
                    number(lang, criterion.avgPercent()),
                    number(lang, criterion.minScore()),
                    number(lang, criterion.maxScore())
                )
            );
        }
        tables.add(
            new Table(
                text(lang, "rubric"),
                List.of(
                    text(lang, "criterion"),
                    text(lang, "maxPoints"),
                    text(lang, "averageScore"),
                    text(lang, "avgPercent"),
                    text(lang, "minScore"),
                    text(lang, "maxScore")
                ),
                criteria
            )
        );

        List<List<String>> buckets = new ArrayList<>();
        for (ScoreBucketDTO bucket : rubric.scoreBuckets()) {
            buckets.add(List.of(bucket.label(), number(lang, bucket.count())));
        }
        tables.add(new Table(text(lang, "scoreBuckets"), List.of(text(lang, "range"), text(lang, "count")), buckets));
        return new AnalyticsReport(text(lang, "mentorTitle"), meta, tables);
    }

    private static String criterionKey(AnalyticsDtos.RubricCriterionKey key) {
        return switch (key) {
            case IDEA -> "idea";
            case IMPLEMENTATION -> "implementation";
            case TASK -> "taskScore";
            case TECHNICAL -> "technical";
            case PRESENTATION -> "presentation";
        };
    }

    private static Double round1(double value) {
        return Math.round(value * 10d) / 10d;
    }
}
