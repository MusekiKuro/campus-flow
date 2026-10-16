package com.campusflow.task;

import com.campusflow.domain.enumeration.TaskEventType;
import com.campusflow.domain.enumeration.TaskPriority;
import com.campusflow.domain.enumeration.TaskStatus;
import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

final class TaskDtos { private TaskDtos() {} }
record TaskUserSummaryDTO(long id, String firstName, String lastName) {}
record TaskDTO(long id, long projectId, String title, String description, TaskUserSummaryDTO assignee,
               TaskStatus status, TaskPriority priority, LocalDate deadline, long createdByUserId,
               boolean overdue, long version, Instant createdAt, Instant updatedAt) {}
record TaskHistoryDTO(long id, long taskId, TaskEventType eventType, TaskUserSummaryDTO actor,
                      @JsonInclude(JsonInclude.Include.NON_NULL) Long previousAssigneeId,
                      @JsonInclude(JsonInclude.Include.NON_NULL) Long newAssigneeId,
                      @JsonInclude(JsonInclude.Include.NON_NULL) TaskStatus previousStatus,
                      @JsonInclude(JsonInclude.Include.NON_NULL) TaskStatus newStatus,
                      @JsonInclude(JsonInclude.Include.NON_NULL) String reason, Instant occurredAt) {}
record PageTaskDTO(List<TaskDTO> content, int page, int size, long totalElements, int totalPages) {}
