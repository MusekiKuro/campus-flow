package com.campusflow.dashboard;

import com.campusflow.domain.enumeration.GlobalRole;
import com.campusflow.domain.enumeration.TaskPriority;
import com.campusflow.domain.enumeration.TaskStatus;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

record StudentDashboardDTO(
    GlobalRole role,
    long projectCount,
    long myTaskCount,
    List<DashboardTaskDTO> dueSoonTasks,
    List<DashboardFeedbackDTO> recentFeedback,
    long leaderReviewCount
) {}

record MentorDashboardDTO(
    GlobalRole role,
    long assignedCount,
    long activeCount,
    long submittedCount,
    long reviewCount,
    long completedCount,
    long problemCount,
    long overdueCount
) {}

record AdminDashboardDTO(
    GlobalRole role,
    Map<String, Long> userCounts,
    long blockedUserCount,
    Map<String, Long> projectCounts,
    long unassignedSubmissionCount
) {}

record HeadDashboardDTO(GlobalRole role, Map<String, Long> projectCounts, long problemCount, long overdueCount) {}

record DashboardTaskDTO(
    long id,
    long projectId,
    String title,
    String description,
    DashboardTaskUserDTO assignee,
    TaskStatus status,
    TaskPriority priority,
    LocalDate deadline,
    long createdByUserId,
    boolean overdue,
    long version,
    Instant createdAt,
    Instant updatedAt
) {}

record DashboardTaskUserDTO(long id, String firstName, String lastName) {}

record DashboardFeedbackDTO(long id, long projectId, DashboardFeedbackUserDTO mentor, String text, Instant createdAt) {}

record DashboardFeedbackUserDTO(long id, String firstName, String lastName) {}
