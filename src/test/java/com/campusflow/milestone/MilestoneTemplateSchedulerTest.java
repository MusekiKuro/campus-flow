package com.campusflow.milestone;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

class MilestoneTemplateSchedulerTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 1);

    @Test
    void spreadsDatesProportionallyAcrossTheSpan() {
        var dates = MilestoneTemplateScheduler.schedule(TODAY, TODAY.plusDays(100), List.of(10, 50, 100));
        assertThat(dates).containsExactly(TODAY.plusDays(10), TODAY.plusDays(50), TODAY.plusDays(100));
    }

    @Test
    void closeDeadlineClampsEveryDateIntoTheInterval() {
        var dates = MilestoneTemplateScheduler.schedule(TODAY, TODAY.plusDays(2), List.of(1, 25, 50, 75, 100));
        assertThat(dates).allSatisfy(date -> assertThat(date).isBetween(TODAY, TODAY.plusDays(2)));
        assertThat(dates.get(4)).isEqualTo(TODAY.plusDays(2));
    }

    @Test
    void deadlineToday_putsEverythingOnToday() {
        var dates = MilestoneTemplateScheduler.schedule(TODAY, TODAY, List.of(1, 50, 100));
        assertThat(dates).containsOnly(TODAY);
    }

    @Test
    void passedDeadlineWinsOverToday() {
        LocalDate deadline = TODAY.minusDays(3);
        var dates = MilestoneTemplateScheduler.schedule(TODAY, deadline, List.of(1, 100));
        assertThat(dates).containsOnly(deadline);
    }

    @Test
    void outOfRangePercentIsClamped() {
        var dates = MilestoneTemplateScheduler.schedule(TODAY, TODAY.plusDays(10), List.of(0, 250));
        assertThat(dates).containsExactly(TODAY, TODAY.plusDays(10));
    }

    @Test
    void roundsHalfUp() {
        // 3 days * 50% = 1.5 -> 2
        assertThat(MilestoneTemplateScheduler.schedule(TODAY, TODAY.plusDays(3), List.of(50))).containsExactly(TODAY.plusDays(2));
    }
}
