package com.campusflow.analytics;

import static org.assertj.core.api.Assertions.assertThat;

import com.campusflow.analytics.AnalyticsDtos.AnalyticsUserSummaryDTO;
import com.campusflow.analytics.AnalyticsDtos.ContributionFlag;
import com.campusflow.analytics.AnalyticsDtos.MentorProjectHealthDTO;
import com.campusflow.analytics.AnalyticsDtos.MentorRiskReason;
import com.campusflow.analytics.AnalyticsDtos.ParticipantContributionDTO;
import com.campusflow.analytics.MentorAnalyticsService.ProjectHealthRow;
import com.campusflow.analytics.ProjectContributionsService.ParticipantIdentity;
import com.campusflow.analytics.ProjectContributionsService.ParticipantRaw;
import com.campusflow.analytics.ProjectContributionsService.TaskStats;
import com.campusflow.domain.enumeration.ProjectStatus;
import com.campusflow.domain.enumeration.TeamRole;
import com.campusflow.shared.DeadlinePolicy;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;

class MentorAnalyticsUnitTest {

    @Test
    void evaluatesOverdueAndDeadlineRiskOnAlmatyDateBoundaries() {
        // 2026-10-19 23:59:59+05:00 in Almaty is still 2026-10-19
        Instant beforeMidnight = ZonedDateTime.of(2026, 10, 19, 23, 59, 59, 0, DeadlinePolicy.ALMATY).toInstant();
        LocalDate todayBefore = LocalDate.ofInstant(beforeMidnight, DeadlinePolicy.ALMATY);

        ProjectHealthRow dueToday = new ProjectHealthRow(
            1L,
            "Due Today",
            10L,
            "Team A",
            ProjectStatus.IN_PROGRESS,
            LocalDate.of(2026, 10, 19),
            false,
            4,
            1,
            0,
            0,
            0,
            beforeMidnight.minusSeconds(3600),
            null,
            null
        );
        MentorProjectHealthDTO dtoBefore = MentorAnalyticsService.evaluateHealth(dueToday, beforeMidnight, todayBefore);
        assertThat(dtoBefore.riskReasons()).containsExactly(MentorRiskReason.DEADLINE_AT_RISK);
        assertThat(dtoBefore.progressPercent()).isEqualTo(25);

        // 1 second later: 2026-10-20 00:00:00+05:00 in Almaty -> OVERDUE_PROJECT
        Instant afterMidnight = beforeMidnight.plusSeconds(1);
        LocalDate todayAfter = LocalDate.ofInstant(afterMidnight, DeadlinePolicy.ALMATY);
        MentorProjectHealthDTO dtoAfter = MentorAnalyticsService.evaluateHealth(dueToday, afterMidnight, todayAfter);
        assertThat(dtoAfter.riskReasons()).containsExactly(MentorRiskReason.OVERDUE_PROJECT);
    }

    @Test
    void deadlineAtRiskRequiresSevenOrFewerDaysAndUnderFiftyPercentDone() {
        Instant now = ZonedDateTime.of(2026, 10, 10, 12, 0, 0, 0, DeadlinePolicy.ALMATY).toInstant();
        LocalDate today = LocalDate.of(2026, 10, 10);

        ProjectHealthRow sevenDays49Pct = new ProjectHealthRow(
            1L,
            "7d 49%",
            10L,
            "Team A",
            ProjectStatus.IN_PROGRESS,
            today.plusDays(7),
            false,
            100,
            49,
            0,
            0,
            0,
            now,
            null,
            null
        );
        assertThat(MentorAnalyticsService.evaluateHealth(sevenDays49Pct, now, today).riskReasons()).containsExactly(
            MentorRiskReason.DEADLINE_AT_RISK
        );

        ProjectHealthRow sevenDays50Pct = new ProjectHealthRow(
            2L,
            "7d 50%",
            10L,
            "Team A",
            ProjectStatus.IN_PROGRESS,
            today.plusDays(7),
            false,
            100,
            50,
            0,
            0,
            0,
            now,
            null,
            null
        );
        assertThat(MentorAnalyticsService.evaluateHealth(sevenDays50Pct, now, today).riskReasons()).isEmpty();

        ProjectHealthRow eightDays0Pct = new ProjectHealthRow(
            3L,
            "8d 0%",
            10L,
            "Team A",
            ProjectStatus.IN_PROGRESS,
            today.plusDays(8),
            false,
            10,
            0,
            0,
            0,
            0,
            now,
            null,
            null
        );
        assertThat(MentorAnalyticsService.evaluateHealth(eightDays0Pct, now, today).riskReasons()).isEmpty();
    }

    @Test
    void inactiveTeamAndBottleneckAndProblemFlagRules() {
        Instant now = ZonedDateTime.of(2026, 10, 20, 12, 0, 0, 0, DeadlinePolicy.ALMATY).toInstant();
        LocalDate today = LocalDate.of(2026, 10, 20);

        ProjectHealthRow inactiveAndBottleneck = new ProjectHealthRow(
            1L,
            "Stuck",
            10L,
            "Team A",
            ProjectStatus.IN_PROGRESS,
            today.plusDays(30),
            true,
            10,
            5,
            0,
            1,
            1,
            now.minusSeconds(7L * 86400 + 1),
            null,
            null
        );
        MentorProjectHealthDTO dto = MentorAnalyticsService.evaluateHealth(inactiveAndBottleneck, now, today);
        assertThat(dto.riskReasons()).containsExactlyInAnyOrder(
            MentorRiskReason.PROBLEM_FLAG,
            MentorRiskReason.INACTIVE_TEAM,
            MentorRiskReason.BOTTLENECK_REVIEW
        );
        assertThat(dto.daysSinceActivity()).isEqualTo(7);

        ProjectHealthRow completedProject = new ProjectHealthRow(
            2L,
            "Done",
            10L,
            "Team A",
            ProjectStatus.COMPLETED,
            today.minusDays(5),
            false,
            10,
            10,
            0,
            0,
            0,
            null,
            null,
            null
        );
        assertThat(MentorAnalyticsService.evaluateHealth(completedProject, now, today).riskReasons()).isEmpty();
    }

    @Test
    void weekStartAlmatyHandlesMonthAndYearBoundaries() {
        // 2026-12-31 20:00:00Z is 2027-01-01 01:00:00+05:00 (Friday) -> Monday is 2026-12-28
        Instant newYearAlmaty = Instant.parse("2026-12-31T20:00:00Z");
        assertThat(MentorAnalyticsService.weekStartAlmaty(newYearAlmaty)).isEqualTo(LocalDate.of(2026, 12, 28));

        // 2026-01-01 12:00:00+05:00 (Thursday) -> Monday is 2025-12-29
        Instant janFirst = ZonedDateTime.of(2026, 1, 1, 12, 0, 0, 0, DeadlinePolicy.ALMATY).toInstant();
        assertThat(MentorAnalyticsService.weekStartAlmaty(janFirst)).isEqualTo(LocalDate.of(2025, 12, 29));
    }

    @Test
    void computesMedianCorrectly() {
        assertThat(MentorAnalyticsService.computeMedian(List.of())).isNull();
        assertThat(MentorAnalyticsService.computeMedian(List.of(4.0, 1.0, 9.0))).isEqualTo(4.0);
        assertThat(MentorAnalyticsService.computeMedian(List.of(10.0, 2.0, 6.0, 4.0))).isEqualTo(5.0);
    }

    @Test
    void contributionFlagsDetectZeroActivityAndWorkloadSkew() {
        ParticipantRaw skewedLeader = new ParticipantRaw(
            new ParticipantIdentity(new AnalyticsUserSummaryDTO(1L, "A", "Leader"), TeamRole.LEADER, true),
            new TaskStats(0, 0, 0, 7, 0),
            0,
            1,
            0,
            Instant.now()
        );
        ParticipantRaw idleMember = new ParticipantRaw(
            new ParticipantIdentity(new AnalyticsUserSummaryDTO(2L, "B", "Idle"), TeamRole.MEMBER, true),
            new TaskStats(1, 0, 0, 0, 0),
            0,
            0,
            0,
            null
        );

        ParticipantContributionDTO leaderDto = ProjectContributionsService.toDto(skewedLeader, 3, 10, true);
        assertThat(leaderDto.flags()).containsExactly(ContributionFlag.WORKLOAD_SKEW);

        ParticipantContributionDTO idleDto = ProjectContributionsService.toDto(idleMember, 3, 10, true);
        assertThat(idleDto.flags()).containsExactly(ContributionFlag.ZERO_ACTIVITY);

        // Team of 2 should NOT trigger WORKLOAD_SKEW even at 70%
        ParticipantContributionDTO twoMemberLeader = ProjectContributionsService.toDto(skewedLeader, 2, 10, true);
        assertThat(twoMemberLeader.flags()).isEmpty();
    }
}
