package com.campusflow.milestone;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;

/** Pure date arithmetic: relative percent of the span from today to the project deadline, clamped into it. */
final class MilestoneTemplateScheduler {

    private MilestoneTemplateScheduler() {}

    /**
     * Each date is {@code today + round(span * percent / 100)} days, where span is the whole number of days from today to
     * the project deadline (zero if the deadline is today or already passed). The result is clamped to
     * {@code [today, deadline]}; when the deadline has already passed the hard limit (the deadline itself) wins.
     */
    static List<LocalDate> schedule(LocalDate today, LocalDate projectDeadline, List<Integer> percents) {
        long span = Math.max(0, ChronoUnit.DAYS.between(today, projectDeadline));
        return percents
            .stream()
            .map(percent -> {
                long clamped = Math.min(100, Math.max(0, percent));
                LocalDate date = today.plusDays((span * clamped + 50) / 100);
                if (date.isBefore(today)) date = today;
                if (date.isAfter(projectDeadline)) date = projectDeadline;
                return date;
            })
            .toList();
    }
}
