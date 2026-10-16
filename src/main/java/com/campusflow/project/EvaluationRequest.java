package com.campusflow.project;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import tools.jackson.databind.annotation.JsonDeserialize;

public record EvaluationRequest(
    @NotNull @Min(0) @Max(15) @JsonDeserialize(using = StrictJsonInteger.class) Integer ideaScore,
    @NotNull @Min(0) @Max(30) @JsonDeserialize(using = StrictJsonInteger.class) Integer implementationScore,
    @NotNull @Min(0) @Max(20) @JsonDeserialize(using = StrictJsonInteger.class) Integer taskScore,
    @NotNull @Min(0) @Max(20) @JsonDeserialize(using = StrictJsonInteger.class) Integer technicalScore,
    @NotNull @Min(0) @Max(15) @JsonDeserialize(using = StrictJsonInteger.class) Integer presentationScore,
    @NotBlank @Size(max = 10000) String feedback,
    @NotNull @PositiveOrZero @JsonDeserialize(using = StrictJsonLong.class) Long expectedVersion
) {}
