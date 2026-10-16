package com.campusflow.milestone;

import com.campusflow.domain.enumeration.MilestoneStatus;
import com.campusflow.project.StrictJsonLong;
import com.fasterxml.jackson.annotation.JsonInclude;
import jakarta.validation.constraints.*;
import java.time.Instant;
import java.time.LocalDate;
import tools.jackson.databind.annotation.JsonDeserialize;

record MilestoneChangeRequest(@NotBlank @Size(max = 200) String title,
                              @NotBlank @Size(max = 10000) String description,
                              @NotNull LocalDate deadline,
                              @NotBlank @Size(max = 10000) String reason,
                              @NotNull @PositiveOrZero @JsonDeserialize(using = StrictJsonLong.class) Long expectedVersion) {}
record MilestoneActionRequest(@NotNull @PositiveOrZero @JsonDeserialize(using = StrictJsonLong.class) Long expectedVersion,
                              @NotBlank @Size(max = 10000) String reason) {}
record MilestoneUserDTO(long id, String firstName, String lastName) {}
record MilestoneDTO(long id, long projectId, String title, String description, LocalDate deadline,
                    MilestoneStatus status, boolean overdue,
                    @JsonInclude(JsonInclude.Include.NON_NULL) Instant completedAt,
                    @JsonInclude(JsonInclude.Include.NON_NULL) MilestoneUserDTO completedBy,
                    @JsonInclude(JsonInclude.Include.NON_NULL) Instant checkedAt,
                    @JsonInclude(JsonInclude.Include.NON_NULL) MilestoneUserDTO checkedBy,
                    @JsonInclude(JsonInclude.Include.NON_NULL) String checkRemarks,
                    long version, Instant createdAt, Instant updatedAt) {}
