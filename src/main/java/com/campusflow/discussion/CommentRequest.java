package com.campusflow.discussion;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import tools.jackson.databind.annotation.JsonDeserialize;

public record CommentRequest(
    @NotNull @Positive @JsonDeserialize(using = StrictDiscussionJsonLong.class) Long projectId,
    @Positive @JsonDeserialize(using = StrictDiscussionJsonLong.class) Long taskId,
    @NotBlank @Size(max = 10000) String text,
    @NotNull @PositiveOrZero @JsonDeserialize(using = StrictDiscussionJsonLong.class) Long expectedVersion
) {}
