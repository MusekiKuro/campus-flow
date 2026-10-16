package com.campusflow.project;

import jakarta.validation.constraints.*;
import java.time.LocalDate;
import tools.jackson.databind.annotation.JsonDeserialize;

public record ProjectDraft(@NotBlank @Size(max = 200) String title,
                           @NotBlank @Size(max = 10000) String description,
                           @NotNull @Positive @JsonDeserialize(using = StrictJsonLong.class) Long teamId,
                           @NotNull @Positive @JsonDeserialize(using = StrictJsonLong.class) Long categoryId,
                           @NotNull LocalDate startDate,
                           @NotNull LocalDate deadline) {}
