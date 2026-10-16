package com.campusflow.milestone;

import com.campusflow.project.StrictJsonLong;
import jakarta.validation.constraints.*;
import java.time.LocalDate;
import tools.jackson.databind.annotation.JsonDeserialize;

public record MilestoneDraft(@NotNull @Positive @JsonDeserialize(using = StrictJsonLong.class) Long projectId,
                             @NotBlank @Size(max = 200) String title,
                             @NotBlank @Size(max = 10000) String description,
                             @NotNull LocalDate deadline) {}
