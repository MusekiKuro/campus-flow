package com.campusflow.analytics;

import com.campusflow.access.Actor;
import com.campusflow.access.GlobalRoleResolver;
import com.campusflow.analytics.AnalyticsDtos.CategoryEvaluationSummaryDTO;
import com.campusflow.analytics.AnalyticsDtos.MentorRubricAnalyticsDTO;
import com.campusflow.analytics.AnalyticsDtos.RubricCriterionKey;
import com.campusflow.analytics.AnalyticsDtos.RubricCriterionStatDTO;
import com.campusflow.analytics.AnalyticsDtos.ScoreBucketDTO;
import com.campusflow.domain.enumeration.GlobalRole;
import com.campusflow.shared.ApiException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** Computes 15/30/20/20/15 rubric evaluation analytics for projects mentored by the current mentor. */
@Service
public class MentorRubricAnalyticsService {

    private final JdbcTemplate jdbc;
    private final GlobalRoleResolver roles;

    public MentorRubricAnalyticsService(JdbcTemplate jdbc, GlobalRoleResolver roles) {
        this.jdbc = jdbc;
        this.roles = roles;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public MentorRubricAnalyticsDTO evaluations(Actor actor, Long categoryId) {
        return evaluations(actor, categoryId, null);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public MentorRubricAnalyticsDTO evaluations(Actor actor, Long categoryId, Long mentorId) {
        roles.requireCurrent(actor);
        long subjectId = MentorAnalyticsSubject.resolve(jdbc, actor, mentorId);

        StringBuilder sql = new StringBuilder(
            """
            select e.idea_score, e.implementation_score, e.task_score, e.technical_score, e.presentation_score, e.total_score,
                   c.id as category_id, c.name_kk, c.name_ru, c.name_en
            from cf_evaluation e
            join cf_project p on p.id = e.project_id
            join cf_team te on te.id = p.team_id
            join cf_category c on c.id = p.category_id
            where p.deleted_at is null
              and te.deleted_at is null
              and p.mentor_id = ?
            """
        );
        List<Object> params = new ArrayList<>();
        params.add(subjectId);
        if (categoryId != null) {
            sql.append(" and p.category_id = ?");
            params.add(categoryId);
        }
        sql.append(" order by e.id asc");

        List<EvaluationRow> rows = jdbc.query(
            sql.toString(),
            (rs, rowNum) ->
                new EvaluationRow(
                    rs.getInt("idea_score"),
                    rs.getInt("implementation_score"),
                    rs.getInt("task_score"),
                    rs.getInt("technical_score"),
                    rs.getInt("presentation_score"),
                    rs.getInt("total_score"),
                    rs.getLong("category_id"),
                    rs.getString("name_kk"),
                    rs.getString("name_ru"),
                    rs.getString("name_en")
                ),
            params.toArray()
        );

        return aggregate(rows);
    }

    static MentorRubricAnalyticsDTO aggregate(List<EvaluationRow> rows) {
        int count = rows.size();
        if (count == 0) {
            List<RubricCriterionStatDTO> emptyCriteria = List.of(
                emptyCriterion(RubricCriterionKey.IDEA),
                emptyCriterion(RubricCriterionKey.IMPLEMENTATION),
                emptyCriterion(RubricCriterionKey.TASK),
                emptyCriterion(RubricCriterionKey.TECHNICAL),
                emptyCriterion(RubricCriterionKey.PRESENTATION)
            );
            List<ScoreBucketDTO> emptyBuckets = List.of(
                new ScoreBucketDTO("0-49", 0, 49, 0),
                new ScoreBucketDTO("50-69", 50, 69, 0),
                new ScoreBucketDTO("70-84", 70, 84, 0),
                new ScoreBucketDTO("85-100", 85, 100, 0)
            );
            return new MentorRubricAnalyticsDTO(0, 0.0, 0.0, null, emptyCriteria, emptyBuckets, List.of());
        }

        double totalSum = 0.0;
        List<Double> totalScores = new ArrayList<>(count);
        int b0to49 = 0;
        int b50to69 = 0;
        int b70to84 = 0;
        int b85to100 = 0;

        Map<Long, CategoryAccumulator> categories = new LinkedHashMap<>();

        for (EvaluationRow row : rows) {
            int total = row.totalScore();
            totalSum += total;
            totalScores.add((double) total);

            if (total <= 49) {
                b0to49++;
            } else if (total <= 69) {
                b50to69++;
            } else if (total <= 84) {
                b70to84++;
            } else {
                b85to100++;
            }

            categories
                .computeIfAbsent(row.categoryId(), id -> new CategoryAccumulator(id, row.nameKk(), row.nameRu(), row.nameEn()))
                .add(total);
        }

        double avgTotal = round2(totalSum / count);
        Double medianObj = MentorAnalyticsService.computeMedian(totalScores);
        double medianTotal = medianObj == null ? 0.0 : round2(medianObj);

        List<RubricCriterionStatDTO> criteria = List.of(
            computeCriterionStat(RubricCriterionKey.IDEA, rows.stream().mapToInt(EvaluationRow::ideaScore).toArray()),
            computeCriterionStat(RubricCriterionKey.IMPLEMENTATION, rows.stream().mapToInt(EvaluationRow::implementationScore).toArray()),
            computeCriterionStat(RubricCriterionKey.TASK, rows.stream().mapToInt(EvaluationRow::taskScore).toArray()),
            computeCriterionStat(RubricCriterionKey.TECHNICAL, rows.stream().mapToInt(EvaluationRow::technicalScore).toArray()),
            computeCriterionStat(RubricCriterionKey.PRESENTATION, rows.stream().mapToInt(EvaluationRow::presentationScore).toArray())
        );

        RubricCriterionKey lowestCriterion = criteria
            .stream()
            .min(Comparator.comparingDouble(RubricCriterionStatDTO::avgPercent))
            .map(RubricCriterionStatDTO::criterion)
            .orElse(null);

        List<ScoreBucketDTO> buckets = List.of(
            new ScoreBucketDTO("0-49", 0, 49, b0to49),
            new ScoreBucketDTO("50-69", 50, 69, b50to69),
            new ScoreBucketDTO("70-84", 70, 84, b70to84),
            new ScoreBucketDTO("85-100", 85, 100, b85to100)
        );

        List<CategoryEvaluationSummaryDTO> categoryBreakdown = categories
            .values()
            .stream()
            .map(CategoryAccumulator::toDto)
            .sorted(
                Comparator.comparingInt(CategoryEvaluationSummaryDTO::evaluatedCount)
                    .reversed()
                    .thenComparingLong(CategoryEvaluationSummaryDTO::categoryId)
            )
            .toList();

        return new MentorRubricAnalyticsDTO(count, avgTotal, medianTotal, lowestCriterion, criteria, buckets, categoryBreakdown);
    }

    private static RubricCriterionStatDTO emptyCriterion(RubricCriterionKey key) {
        return new RubricCriterionStatDTO(key, key.maxPoints(), 0.0, 0.0, 0, 0);
    }

    private static RubricCriterionStatDTO computeCriterionStat(RubricCriterionKey key, int[] scores) {
        int min = Integer.MAX_VALUE;
        int max = Integer.MIN_VALUE;
        long sum = 0L;
        for (int s : scores) {
            sum += s;
            if (s < min) {
                min = s;
            }
            if (s > max) {
                max = s;
            }
        }
        double avgScore = round2((double) sum / scores.length);
        double avgPercent = round2(Math.min(100.0, ((double) sum / (scores.length * (double) key.maxPoints())) * 100.0));
        return new RubricCriterionStatDTO(key, key.maxPoints(), avgScore, avgPercent, min, max);
    }

    private static double round2(double value) {
        return Math.round(value * 100.0) / 100.0;
    }

    record EvaluationRow(
        int ideaScore,
        int implementationScore,
        int taskScore,
        int technicalScore,
        int presentationScore,
        int totalScore,
        long categoryId,
        String nameKk,
        String nameRu,
        String nameEn
    ) {}

    private static final class CategoryAccumulator {

        private final long categoryId;
        private final String nameKk;
        private final String nameRu;
        private final String nameEn;
        private int count;
        private long sum;

        private CategoryAccumulator(long categoryId, String nameKk, String nameRu, String nameEn) {
            this.categoryId = categoryId;
            this.nameKk = nameKk;
            this.nameRu = nameRu;
            this.nameEn = nameEn;
        }

        private void add(int totalScore) {
            this.count++;
            this.sum += totalScore;
        }

        private CategoryEvaluationSummaryDTO toDto() {
            return new CategoryEvaluationSummaryDTO(categoryId, nameKk, nameRu, nameEn, count, round2((double) sum / count));
        }
    }
}
