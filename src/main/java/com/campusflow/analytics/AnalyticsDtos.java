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
        List<MentorProjectHealthDTO> projects,
        @JsonInclude(JsonInclude.Include.NON_NULL) AnalyticsComparisonDtos.AnalyticsPeriodDTO period,
        @JsonInclude(JsonInclude.Include.NON_NULL) AnalyticsComparisonDtos.PeriodComparisonDTO comparison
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
        List<WeeklyVelocityPointDTO> weeklyVelocity,
        @JsonInclude(JsonInclude.Include.NON_NULL) AnalyticsComparisonDtos.AnalyticsPeriodDTO period,
        @JsonInclude(JsonInclude.Include.NON_NULL) AnalyticsComparisonDtos.PeriodComparisonDTO comparison
    ) {}

    public enum RubricCriterionKey {
        IDEA(15),
        IMPLEMENTATION(30),
        TASK(20),
        TECHNICAL(20),
        PRESENTATION(15);

        private final int maxPoints;

        RubricCriterionKey(int maxPoints) {
            this.maxPoints = maxPoints;
        }

        public int maxPoints() {
            return maxPoints;
        }
    }

    public record RubricCriterionStatDTO(
        RubricCriterionKey criterion,
        int maxPoints,
        double avgScore,
        double avgPercent,
        int minScore,
        int maxScore
    ) {}

    public record ScoreBucketDTO(String label, int minScore, int maxScore, int count) {}

    public record CategoryEvaluationSummaryDTO(
        long categoryId,
        String nameKk,
        String nameRu,
        String nameEn,
        int evaluatedCount,
        double averageTotalScore
    ) {}

    public record MentorRubricAnalyticsDTO(
        int evaluatedCount,
        double averageTotalScore,
        double medianTotalScore,
        @JsonInclude(JsonInclude.Include.NON_NULL) RubricCriterionKey lowestCriterion,
        List<RubricCriterionStatDTO> criteria,
        List<ScoreBucketDTO> scoreBuckets,
        List<CategoryEvaluationSummaryDTO> categoryBreakdown,
        @JsonInclude(JsonInclude.Include.NON_NULL) AnalyticsComparisonDtos.AnalyticsPeriodDTO period,
        @JsonInclude(JsonInclude.Include.NON_NULL) AnalyticsComparisonDtos.PeriodComparisonDTO comparison
    ) {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record DefenseSheetCategoryDTO(
        long id,
        String nameKk,
        String nameRu,
        String nameEn,
        String descriptionKk,
        String descriptionRu,
        String descriptionEn,
        boolean active,
        long version
    ) {}

    public record DefenseSheetMemberDTO(
        AnalyticsUserSummaryDTO user,
        TeamRole teamRole,
        Instant joinedAt,
        int doneTaskCount,
        int totalTaskCount,
        int commentCount,
        int attachmentCount
    ) {}

    public record DefenseSheetMilestoneDTO(
        long id,
        long projectId,
        String title,
        String description,
        LocalDate deadline,
        String status,
        boolean overdue,
        @JsonInclude(JsonInclude.Include.NON_NULL) Instant completedAt,
        @JsonInclude(JsonInclude.Include.NON_NULL) AnalyticsUserSummaryDTO completedBy,
        @JsonInclude(JsonInclude.Include.NON_NULL) Instant checkedAt,
        @JsonInclude(JsonInclude.Include.NON_NULL) AnalyticsUserSummaryDTO checkedBy,
        @JsonInclude(JsonInclude.Include.NON_NULL) String checkRemarks,
        long version,
        Instant createdAt,
        Instant updatedAt
    ) {}

    public record DefenseSheetAttachmentDTO(
        long id,
        long projectId,
        @JsonInclude(JsonInclude.Include.NON_NULL) Long taskId,
        String fileName,
        String mediaType,
        long sizeBytes,
        AnalyticsUserSummaryDTO uploadedBy,
        Instant uploadedAt,
        long version
    ) {}

    public record DefenseSheetEvaluationDTO(
        long id,
        long projectId,
        AnalyticsUserSummaryDTO mentor,
        int ideaScore,
        int implementationScore,
        int taskScore,
        int technicalScore,
        int presentationScore,
        int totalScore,
        String feedback,
        Instant createdAt,
        Instant updatedAt,
        long version
    ) {}

    public record ProjectDefenseSheetDTO(
        long projectId,
        String title,
        String description,
        ProjectStatus status,
        String teamName,
        DefenseSheetCategoryDTO category,
        @JsonInclude(JsonInclude.Include.NON_NULL) AnalyticsUserSummaryDTO mentor,
        LocalDate startDate,
        LocalDate deadline,
        int progressPercent,
        int totalTasks,
        int doneTasks,
        @JsonInclude(JsonInclude.Include.NON_NULL) Instant completedAt,
        Instant generatedAt,
        List<DefenseSheetMemberDTO> members,
        List<DefenseSheetMilestoneDTO> completedMilestones,
        List<DefenseSheetAttachmentDTO> attachments,
        @JsonInclude(JsonInclude.Include.NON_NULL) DefenseSheetEvaluationDTO evaluation
    ) {}
}
