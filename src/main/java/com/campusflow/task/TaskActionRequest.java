package com.campusflow.task;

import com.campusflow.project.StrictJsonLong;
import jakarta.validation.constraints.*;
import tools.jackson.databind.annotation.JsonDeserialize;

public record TaskActionRequest(@NotNull @PositiveOrZero @JsonDeserialize(using = StrictJsonLong.class) Long expectedVersion,
                                @Size(min = 1, max = 10000) String reason) {}

record ReasonedTaskActionRequest(@NotNull @PositiveOrZero @JsonDeserialize(using = StrictJsonLong.class) Long expectedVersion,
                                 @NotBlank @Size(max = 10000) String reason) {}
