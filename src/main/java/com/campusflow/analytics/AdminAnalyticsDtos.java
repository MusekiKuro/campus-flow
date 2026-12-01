package com.campusflow.analytics;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;
import java.util.List;

/** Department-level analytics shown to ADMIN only (FEAT-09). */
public final class AdminAnalyticsDtos {

    private AdminAnalyticsDtos() {}

    /** Median and mean waiting time in hours; both are null when there are no completed reactions. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ReactionTimeDTO(int sampleCount, Double medianHours, Double averageHours) {}

    /** Rubric calibration. Averages are null when the mentor has no evaluations. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record EvaluationCalibrationDTO(
        int evaluatedCount,
        boolean sufficientSample,
        Double averageTotalScore,
        Double ideaPercent,
        Double implementationPercent,
        Double taskPercent,
        Double technicalPercent,
        Double presentationPercent
    ) {}

    public record AdminMentorLoadDTO(
        long userId,
        String firstName,
        String lastName,
        int assignedCount,
        int activeCount,
        int pendingReviewCount,
        int completedCount,
        int overdueCount,
        int problemCount,
        ReactionTimeDTO initialReview,
        ReactionTimeDTO finalReview,
        EvaluationCalibrationDTO calibration
    ) {}

    public record AdminCategorySummaryDTO(
        long categoryId,
        String nameKk,
        String nameRu,
        String nameEn,
        int submittedCount,
        int inProgressCount,
        int completedCount
    ) {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record AdminMentorAnalyticsDTO(
        Instant generatedAt,
        int calibrationMinSample,
        Double departmentAverageScore,
        List<AdminMentorLoadDTO> mentors,
        List<AdminCategorySummaryDTO> categories,
        AnalyticsComparisonDtos.AnalyticsPeriodDTO period,
        AnalyticsComparisonDtos.PeriodComparisonDTO comparison
    ) {}
}
