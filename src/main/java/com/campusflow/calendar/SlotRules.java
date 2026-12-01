package com.campusflow.calendar;

import com.campusflow.calendar.CalendarDtos.SlotStatus;
import com.campusflow.domain.enumeration.ProjectStatus;
import com.campusflow.shared.ApiException;
import com.campusflow.shared.DeadlinePolicy;
import java.time.Duration;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.springframework.http.HttpStatus;

/** Pure consultation-slot rules: interval validation, weekly series expansion, overlap and status checks. */
final class SlotRules {

    static final int MAX_SERIES_COUNT = 20;
    static final int MAX_SERIES_STEP_DAYS = 31;
    static final Duration MIN_DURATION = Duration.ofMinutes(10);
    static final Duration MAX_DURATION = Duration.ofHours(4);
    static final Set<ProjectStatus> BOOKABLE_PROJECT_STATUSES = Set.of(
        ProjectStatus.APPROVED,
        ProjectStatus.IN_PROGRESS,
        ProjectStatus.REVIEW
    );

    private SlotRules() {}

    record Interval(Instant start, Instant end) {}

    /** Half-open intervals: back-to-back slots do not overlap. */
    static boolean overlaps(Instant aStart, Instant aEnd, Instant bStart, Instant bEnd) {
        return aStart.isBefore(bEnd) && bStart.isBefore(aEnd);
    }

    /** Expands a single slot or a series (every {@code everyDays} days in Asia/Almaty) into non-overlapping intervals. */
    static List<Interval> expand(Instant start, Instant end, Integer repeatCount, Integer repeatEveryDays, Instant now) {
        if (start == null || end == null || !end.isAfter(start)) throw invalid();
        Duration length = Duration.between(start, end);
        if (length.compareTo(MIN_DURATION) < 0 || length.compareTo(MAX_DURATION) > 0) throw invalid();
        if (!start.isAfter(now)) throw invalid();
        int count = repeatCount == null ? 1 : repeatCount;
        int step = repeatEveryDays == null ? 7 : repeatEveryDays;
        if (count < 1 || count > MAX_SERIES_COUNT || step < 1 || step > MAX_SERIES_STEP_DAYS) throw invalid();

        ZonedDateTime first = start.atZone(DeadlinePolicy.ALMATY);
        List<Interval> result = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            Instant s = first.plusDays((long) i * step).toInstant();
            result.add(new Interval(s, s.plus(length)));
        }
        for (int i = 1; i < result.size(); i++) {
            if (overlaps(result.get(i - 1).start(), result.get(i - 1).end(), result.get(i).start(), result.get(i).end())) {
                throw invalid();
            }
        }
        return result;
    }

    static boolean anyOverlap(List<Interval> candidates, List<Interval> existing) {
        for (Interval c : candidates) {
            for (Interval e : existing) {
                if (overlaps(c.start(), c.end(), e.start(), e.end())) return true;
            }
        }
        return false;
    }

    static boolean isBookableProjectStatus(ProjectStatus status) {
        return BOOKABLE_PROJECT_STATUSES.contains(status);
    }

    /** Slots can be booked or cancelled only strictly before they start. */
    static boolean hasStarted(Instant startsAt, Instant now) {
        return !now.isBefore(startsAt);
    }

    static boolean canBook(SlotStatus status, Instant startsAt, Instant now) {
        return status == SlotStatus.OPEN && !hasStarted(startsAt, now);
    }

    static boolean canCancelBooking(SlotStatus status, Instant startsAt, Instant now) {
        return status == SlotStatus.BOOKED && !hasStarted(startsAt, now);
    }

    static boolean canCancelByMentor(SlotStatus status, Instant startsAt, Instant now) {
        return status != SlotStatus.CANCELLED && !hasStarted(startsAt, now);
    }

    private static ApiException invalid() {
        return new ApiException(HttpStatus.BAD_REQUEST, "request.validation");
    }
}
