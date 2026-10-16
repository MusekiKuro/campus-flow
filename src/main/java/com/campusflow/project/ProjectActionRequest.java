package com.campusflow.project;

import jakarta.validation.constraints.*;
import tools.jackson.databind.annotation.JsonDeserialize;

public record ProjectActionRequest(@NotNull @PositiveOrZero @JsonDeserialize(using = StrictJsonLong.class) Long expectedVersion) {}
