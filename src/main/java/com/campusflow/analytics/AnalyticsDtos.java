package com.campusflow.analytics;

import com.campusflow.domain.enumeration.ProjectStatus;
import com.campusflow.domain.enumeration.TeamRole;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

public final class AnalyticsDtos {

    private AnalyticsDtos() {}

    public enum MentorRiskReason {
        PROBLEM_FLAG,
        OVERDUE_PROJECT,
        DEADLINE_AT_RISK,
        INACTIVE_TEAM,
        BOTTLENECK_REVIEW,
    }

    public enum ContributionFlag {
        ZERO_ACTIVITY,
        WORKLOAD_SKEW,
    }

    public record MentorProjectHealthDTO(
        long projectId,
        String title,
        long teamId,
        String teamName,
        ProjectStatus status,
        LocalDate deadline,
        int progressPercent,
        @JsonInclude(JsonInclude.Include.NON_NULL) Instant lastActivityAt,
        @JsonInclude(JsonInclude.Include.NON_NULL) Integer daysSinceActivity,
        List<MentorRiskReason> riskReasons,
        int overdueTaskCount,
        int uncheckedMilestoneCount,
        boolean problemFlag
    ) {}

    public record MentorAnalyticsOverviewDTO(
        long totalProjects,
        long activeProjects,
        long atRiskProjects,
        long overdueProjects,
        long inactiveTeams,
        long reviewBottlenecks,
        long problemProjects,
        List<MentorProjectHealthDTO> projects
    ) {}

    public record AnalyticsUserSummaryDTO(long id, String firstName, String lastName) {}

    public record ParticipantContributionDTO(
        AnalyticsUserSummaryDTO user,
        TeamRole teamRole,
        boolean activeMember,
        int todoCount,
        int inProgressCount,
        int reviewCount,
        int doneCount,
        int overdueTaskCount,
        int returnedFromReviewCount,
        int commentCount,
        int attachmentCount,
        @JsonInclude(JsonInclude.Include.NON_NULL) Instant lastActivityAt,
        List<ContributionFlag> flags
    ) {}

    public record ProjectContributionsDTO(long projectId, int totalDoneTasks, List<ParticipantContributionDTO> participants) {}

    public record ProjectStageFunnelDTO(
        @JsonProperty("DRAFT") long draft,
        @JsonProperty("SUBMITTED") long submitted,
        @JsonProperty("APPROVED") long approved,
        @JsonProperty("REJECTED") long rejected,
        @JsonProperty("IN_PROGRESS") long inProgress,
        @JsonProperty("REVIEW") long review,
        @JsonProperty("COMPLETED") long completed
    ) {}

    public record WeeklyVelocityPointDTO(LocalDate weekStart, int tasksCreated, int tasksDone, int milestonesCompleted) {}

    public record MentorPipelineAnalyticsDTO(
        ProjectStageFunnelDTO stageFunnel,
        double initialRejectionRate,
        double reviewReturnRate,
        @JsonInclude(JsonInclude.Include.NON_NULL) Double medianReviewWaitHours,
        List<WeeklyVelocityPointDTO> weeklyVelocity
    ) {}
}
