package com.campusflow.analytics;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.LocalDate;
import java.util.List;

/** Period and previous-period comparison shared by department and mentor analytics (ANALYTICS-02). */
public final class AnalyticsComparisonDtos {

    private AnalyticsComparisonDtos() {}

    /** Inclusive range of calendar days, Asia/Almaty. */
    public record AnalyticsPeriodDTO(LocalDate from, LocalDate to) {}

    /**
     * One key metric for the selected and the preceding period of the same length. {@code delta} is current minus
     * previous and is null when either side has no value (for example no reactions in a period).
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record MetricComparisonDTO(String key, Double current, Double previous, Double delta) {}

    public record PeriodComparisonDTO(AnalyticsPeriodDTO previousPeriod, List<MetricComparisonDTO> metrics) {}

    public static MetricComparisonDTO metric(String key, Double current, Double previous) {
        Double delta = current == null || previous == null ? null : Math.round((current - previous) * 100d) / 100d;
        return new MetricComparisonDTO(key, current, previous, delta);
    }

    public static MetricComparisonDTO metric(String key, long current, long previous) {
        return metric(key, (double) current, (double) previous);
    }

    /** Null for all time, where there is nothing to compare with. */
    public static PeriodComparisonDTO comparison(AnalyticsPeriod period, List<MetricComparisonDTO> metrics) {
        AnalyticsPeriod previous = period.previous();
        return previous == null ? null : new PeriodComparisonDTO(previous.toDto(), List.copyOf(metrics));
    }
}
