package com.campusflow.milestone;

import com.campusflow.project.StrictJsonLong;
import jakarta.validation.constraints.*;
import tools.jackson.databind.annotation.JsonDeserialize;

public record MilestoneCheckRequest(@NotNull @PositiveOrZero @JsonDeserialize(using = StrictJsonLong.class) Long expectedVersion,
                                    @Size(max = 10000) String remarks) {}
