package com.campusflow.analytics;

import com.campusflow.shared.ApiException;
import com.campusflow.shared.DeadlinePolicy;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import org.springframework.http.HttpStatus;

/**
 * Reporting period for analytics (ANALYTICS-02): an inclusive range of calendar days in Asia/Almaty, or "all time"
 * (both bounds null, the default and the previous behaviour).
 *
 * <p>Attribution rules used by every analytics query:
 * <ul>
 *   <li>events with a timestamp (review decisions, evaluations, task/milestone completions) belong to the period when
 *       the instant falls in [from 00:00, to+1 00:00) Almaty time;</li>
 *   <li>a project is "active in the period" when its planned span [startDate, deadline] intersects [from, to].</li>
 * </ul>
 */
public record AnalyticsPeriod(LocalDate from, LocalDate to) {
    /** Longest accepted range. */
    public static final int MAX_YEARS = 5;

    public static final AnalyticsPeriod ALL_TIME = new AnalyticsPeriod(null, null);

    /** Validates the pair. Both bounds or none; from <= to; at most {@link #MAX_YEARS} years. Violations are 400. */
    public static AnalyticsPeriod of(LocalDate from, LocalDate to) {
        if (from == null && to == null) {
            return ALL_TIME;
        }
        if (from == null || to == null) {
            throw invalid();
        }
        if (from.isAfter(to) || to.isAfter(from.plusYears(MAX_YEARS).minusDays(1))) {
            throw invalid();
        }
        return new AnalyticsPeriod(from, to);
    }

    private static ApiException invalid() {
        return new ApiException(HttpStatus.BAD_REQUEST, "analytics.invalidPeriod");
    }

    public boolean isAll() {
        return from == null;
    }

    /** Number of calendar days in the range (inclusive). */
    public long days() {
        return ChronoUnit.DAYS.between(from, to) + 1;
    }

    /** The immediately preceding range of the same length, or null for all time. */
    public AnalyticsPeriod previous() {
        if (isAll()) {
            return null;
        }
        LocalDate previousTo = from.minusDays(1);
        return new AnalyticsPeriod(previousTo.minusDays(days() - 1), previousTo);
    }

    public Instant fromInstant() {
        return from.atStartOfDay(DeadlinePolicy.ALMATY).toInstant();
    }

    /** Exclusive upper bound: midnight after the last day. */
    public Instant toExclusiveInstant() {
        return to.plusDays(1).atStartOfDay(DeadlinePolicy.ALMATY).toInstant();
    }

    public Timestamp fromTimestamp() {
        return Timestamp.from(fromInstant());
    }

    public Timestamp toExclusiveTimestamp() {
        return Timestamp.from(toExclusiveInstant());
    }

    public boolean contains(Instant instant) {
        return isAll() || (!instant.isBefore(fromInstant()) && instant.isBefore(toExclusiveInstant()));
    }

    /** True when the planned project span [start, deadline] intersects the range; always true for all time. */
    public boolean overlaps(LocalDate start, LocalDate deadline) {
        return isAll() || (!start.isAfter(to) && !deadline.isBefore(from));
    }

    /** DTO view; null for all time so that the JSON omits it. */
    public AnalyticsComparisonDtos.AnalyticsPeriodDTO toDto() {
        return isAll() ? null : new AnalyticsComparisonDtos.AnalyticsPeriodDTO(from, to);
    }
}
