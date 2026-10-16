package com.campusflow.project;

import com.campusflow.domain.enumeration.ProjectEventType;
import com.campusflow.domain.enumeration.ProjectStatus;
import com.fasterxml.jackson.annotation.JsonInclude;
import jakarta.validation.constraints.*;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import tools.jackson.databind.annotation.JsonDeserialize;

record ProjectUpdateRequest(@NotBlank @Size(max = 200) String title, @NotBlank @Size(max = 10000) String description,
                            @NotNull @Positive @JsonDeserialize(using = StrictJsonLong.class) Long categoryId,
                            @NotNull LocalDate startDate,
                            @NotNull LocalDate deadline,
                            @NotNull @PositiveOrZero @JsonDeserialize(using = StrictJsonLong.class) Long expectedVersion) {}
record ReasonedProjectActionRequest(@NotNull @PositiveOrZero @JsonDeserialize(using = StrictJsonLong.class) Long expectedVersion,
                                    @NotBlank @Size(max = 10000) String reason) {}
record MentorAssignmentRequest(@NotNull @Positive @JsonDeserialize(using = StrictJsonLong.class) Long mentorId,
                               @NotNull @PositiveOrZero @JsonDeserialize(using = StrictJsonLong.class) Long expectedVersion) {}
record ProjectMemberAddRequest(@NotNull @Positive @JsonDeserialize(using = StrictJsonLong.class) Long userId,
                               @NotNull @PositiveOrZero @JsonDeserialize(using = StrictJsonLong.class) Long expectedVersion) {}
record UserSummaryDTO(Long id, String firstName, String lastName) {}
record ProjectDTO(Long id, Long teamId, Long categoryId,
                  @JsonInclude(JsonInclude.Include.NON_NULL) Long mentorId, String title, String description,
                  ProjectStatus status, LocalDate startDate, LocalDate deadline, Long createdByUserId,
                  boolean problemFlag, @JsonInclude(JsonInclude.Include.NON_NULL) String problemReason,
                  @JsonInclude(JsonInclude.Include.NON_NULL) Long problemByUserId,
                  @JsonInclude(JsonInclude.Include.NON_NULL) Instant problemAt,
                  int submissionNumber, @JsonInclude(JsonInclude.Include.NON_NULL) Instant lastSubmittedAt,
                  Long version, Instant createdAt, Instant updatedAt) {}
record ProjectMemberDTO(Long id, Long projectId, UserSummaryDTO user, Instant joinedAt, Long version) {}
record ProjectHistoryDTO(Long id, Long projectId, ProjectEventType eventType, UserSummaryDTO actor,
                         @JsonInclude(JsonInclude.Include.NON_NULL) String reason, Instant occurredAt) {}
record ProjectSummaryDTO(Long id, Long teamId, String teamName, Long categoryId, String title,
                         ProjectStatus status, @JsonInclude(JsonInclude.Include.NON_NULL) UserSummaryDTO mentor,
                         LocalDate deadline, int progressPercent, Long version) {}
record PageProjectSummaryDTO(List<ProjectSummaryDTO> content, int page, int size, long totalElements, int totalPages) {}
enum InitialAction { SUBMIT, WITHDRAW, APPROVE, REJECT, REVISE, START }
