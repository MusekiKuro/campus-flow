package com.campusflow.discussion;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import tools.jackson.databind.annotation.JsonDeserialize;

public record ProblemFlagRequest(
    @NotNull @JsonDeserialize(using = StrictDiscussionJsonBoolean.class) Boolean flagged,
    @Size(max = 10000) String reason,
    @NotNull @PositiveOrZero @JsonDeserialize(using = StrictDiscussionJsonLong.class) Long expectedVersion
) {}
