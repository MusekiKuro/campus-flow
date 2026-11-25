package com.campusflow.analytics;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.campusflow.analytics.AnalyticsDtos.MentorRubricAnalyticsDTO;
import com.campusflow.analytics.AnalyticsDtos.RubricCriterionKey;
import com.campusflow.analytics.AnalyticsDtos.RubricCriterionStatDTO;
import com.campusflow.analytics.MentorRubricAnalyticsService.EvaluationRow;
import com.campusflow.shared.ApiException;
import java.util.List;
import org.junit.jupiter.api.Test;

class RubricAndExportAnalyticsUnitTest {

    @Test
    void rubricAnalyticsHandlesEmptyEvaluationsCleanly() {
        MentorRubricAnalyticsDTO dto = MentorRubricAnalyticsService.aggregate(List.of());
        assertThat(dto.evaluatedCount()).isZero();
        assertThat(dto.averageTotalScore()).isZero();
        assertThat(dto.medianTotalScore()).isZero();
        assertThat(dto.lowestCriterion()).isNull();
        assertThat(dto.criteria()).hasSize(5);
        assertThat(dto.criteria()).allSatisfy(c -> {
            assertThat(c.avgScore()).isZero();
            assertThat(c.avgPercent()).isZero();
            assertThat(c.minScore()).isZero();
            assertThat(c.maxScore()).isZero();
        });
        assertThat(dto.scoreBuckets()).hasSize(4);
        assertThat(dto.scoreBuckets()).allSatisfy(b -> assertThat(b.count()).isZero());
        assertThat(dto.categoryBreakdown()).isEmpty();
    }

    @Test
    void rubricAnalyticsComputesExactCriterionPercentagesMedianAndBuckets() {
        // Roadmap example: 13/15, 27/30, 18/20, 17/20, 14/15 -> total 89/100
        EvaluationRow row1 = new EvaluationRow(13, 27, 18, 17, 14, 89, 1L, "Ғылым", "Наука", "Science");
        MentorRubricAnalyticsDTO single = MentorRubricAnalyticsService.aggregate(List.of(row1));
        assertThat(single.evaluatedCount()).isEqualTo(1);
        assertThat(single.averageTotalScore()).isEqualTo(89.0);
        assertThat(single.medianTotalScore()).isEqualTo(89.0);
        assertThat(single.lowestCriterion()).isEqualTo(RubricCriterionKey.TECHNICAL); // 17/20 = 85.0%

        RubricCriterionStatDTO idea = single.criteria().get(0);
        assertThat(idea.criterion()).isEqualTo(RubricCriterionKey.IDEA);
        assertThat(idea.maxPoints()).isEqualTo(15);
        assertThat(idea.avgPercent()).isEqualTo(86.67);

        RubricCriterionStatDTO impl = single.criteria().get(1);
        assertThat(impl.criterion()).isEqualTo(RubricCriterionKey.IMPLEMENTATION);
        assertThat(impl.maxPoints()).isEqualTo(30);
        assertThat(impl.avgPercent()).isEqualTo(90.0);

        RubricCriterionStatDTO pres = single.criteria().get(4);
        assertThat(pres.criterion()).isEqualTo(RubricCriterionKey.PRESENTATION);
        assertThat(pres.avgPercent()).isEqualTo(93.33);

        // Multiple rows across buckets
        EvaluationRow row2 = new EvaluationRow(6, 12, 8, 10, 6, 42, 2L, "АТ", "ИТ", "IT");
        EvaluationRow row3 = new EvaluationRow(10, 20, 12, 12, 10, 64, 1L, "Ғылым", "Наука", "Science");
        EvaluationRow row4 = new EvaluationRow(12, 24, 15, 14, 12, 77, 1L, "Ғылым", "Наука", "Science");
        MentorRubricAnalyticsDTO multi = MentorRubricAnalyticsService.aggregate(List.of(row1, row2, row3, row4));
        assertThat(multi.evaluatedCount()).isEqualTo(4);
        assertThat(multi.averageTotalScore()).isEqualTo(68.0);
        assertThat(multi.medianTotalScore()).isEqualTo(70.5); // (64 + 77) / 2
        assertThat(multi.scoreBuckets())
            .extracting(b -> b.count())
            .containsExactly(1, 1, 1, 1);
        assertThat(multi.categoryBreakdown()).hasSize(2);
        assertThat(multi.categoryBreakdown().get(0).categoryId()).isEqualTo(1L);
        assertThat(multi.categoryBreakdown().get(0).evaluatedCount()).isEqualTo(3);
    }

    @Test
    void csvSanitizerNeutralizesFormulaInjectionAndPreservesUtf8() {
        assertThat(GradeExportService.sanitizeCsvCell("=CMD('calc')")).isEqualTo("'=CMD('calc')");
        assertThat(GradeExportService.sanitizeCsvCell("+1+1")).isEqualTo("'+1+1");
        assertThat(GradeExportService.sanitizeCsvCell("-2+3")).isEqualTo("'-2+3");
        assertThat(GradeExportService.sanitizeCsvCell("@SUM(A1:A2)")).isEqualTo("'@SUM(A1:A2)");
        assertThat(GradeExportService.sanitizeCsvCell("\t=1")).isEqualTo("'\t=1");
        assertThat(GradeExportService.sanitizeCsvCell("\r=1")).isEqualTo("\"'\r=1\"");
        assertThat(GradeExportService.sanitizeCsvCell("Hello, \"World\"")).isEqualTo("\"Hello, \"\"World\"\"\"");
        assertThat(GradeExportService.sanitizeCsvCell("Жоба атауы №1")).isEqualTo("Жоба атауы №1");
        assertThat(GradeExportService.sanitizeCsvCell(null)).isEmpty();
    }

    @Test
    void normalizeLangValidatesSupportedLocales() {
        assertThat(GradeExportService.normalizeLang(null)).isEqualTo("en");
        assertThat(GradeExportService.normalizeLang(" ")).isEqualTo("en");
        assertThat(GradeExportService.normalizeLang("KK")).isEqualTo("kk");
        assertThat(GradeExportService.normalizeLang("ru")).isEqualTo("ru");
        assertThatThrownBy(() -> GradeExportService.normalizeLang("fr")).isInstanceOf(ApiException.class);
    }
}
