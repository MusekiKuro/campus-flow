package com.campusflow.task;

import com.campusflow.domain.enumeration.TaskPriority;
import com.campusflow.project.StrictJsonLong;
import jakarta.validation.constraints.*;
import java.time.LocalDate;
import tools.jackson.databind.annotation.JsonDeserialize;

public record TaskDraft(@NotNull @Positive @JsonDeserialize(using = StrictJsonLong.class) Long projectId,
                        @NotBlank @Size(max = 200) String title,
                        @NotBlank @Size(max = 10000) String description,
                        @NotNull @Positive @JsonDeserialize(using = StrictJsonLong.class) Long assigneeId,
                        @NotNull TaskPriority priority,
                        @NotNull LocalDate deadline) {}

record TaskUpdateRequest(@NotBlank @Size(max = 200) String title,
                         @NotBlank @Size(max = 10000) String description,
                         @NotNull @Positive @JsonDeserialize(using = StrictJsonLong.class) Long assigneeId,
                         @NotNull TaskPriority priority,
                         @NotNull LocalDate deadline,
                         @NotNull @PositiveOrZero @JsonDeserialize(using = StrictJsonLong.class) Long expectedVersion) {}

record TaskAssigneeRequest(@NotNull @Positive @JsonDeserialize(using = StrictJsonLong.class) Long assigneeId,
                           @NotNull @PositiveOrZero @JsonDeserialize(using = StrictJsonLong.class) Long expectedVersion) {}
