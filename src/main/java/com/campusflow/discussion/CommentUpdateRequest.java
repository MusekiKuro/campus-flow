package com.campusflow.discussion;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import tools.jackson.databind.annotation.JsonDeserialize;

public record CommentUpdateRequest(
    @NotBlank @Size(max = 10000) String text,
    @NotNull @PositiveOrZero @JsonDeserialize(using = StrictDiscussionJsonLong.class) Long expectedVersion
) {}
