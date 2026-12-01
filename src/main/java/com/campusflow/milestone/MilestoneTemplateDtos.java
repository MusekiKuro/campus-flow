package com.campusflow.milestone;

import com.campusflow.project.StrictJsonLong;
import com.fasterxml.jackson.annotation.JsonInclude;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import tools.jackson.databind.annotation.JsonDeserialize;

record MilestoneTemplateItemRequest(
    @NotBlank @Size(max = 200) String titleKk,
    @NotBlank @Size(max = 200) String titleRu,
    @NotBlank @Size(max = 200) String titleEn,
    @Size(max = 10000) String descriptionKk,
    @Size(max = 10000) String descriptionRu,
    @Size(max = 10000) String descriptionEn,
    @NotNull @Min(1) @Max(100) Integer relativePercent
) {}

record MilestoneTemplateDraft(
    @JsonDeserialize(using = StrictJsonLong.class) @Positive Long categoryId,
    @NotBlank @Size(max = 200) String nameKk,
    @NotBlank @Size(max = 200) String nameRu,
    @NotBlank @Size(max = 200) String nameEn,
    @Size(max = 10000) String descriptionKk,
    @Size(max = 10000) String descriptionRu,
    @Size(max = 10000) String descriptionEn,
    @NotNull Boolean active,
    @NotNull @Size(min = 1, max = 30) List<@NotNull @Valid MilestoneTemplateItemRequest> items
) {}

record MilestoneTemplateUpdateRequest(
    @JsonDeserialize(using = StrictJsonLong.class) @Positive Long categoryId,
    @NotBlank @Size(max = 200) String nameKk,
    @NotBlank @Size(max = 200) String nameRu,
    @NotBlank @Size(max = 200) String nameEn,
    @Size(max = 10000) String descriptionKk,
    @Size(max = 10000) String descriptionRu,
    @Size(max = 10000) String descriptionEn,
    @NotNull Boolean active,
    @NotNull @Size(min = 1, max = 30) List<@NotNull @Valid MilestoneTemplateItemRequest> items,
    @NotNull @PositiveOrZero @JsonDeserialize(using = StrictJsonLong.class) Long expectedVersion
) {}

record ApplyMilestoneTemplateRequest(
    @NotNull @Positive @JsonDeserialize(using = StrictJsonLong.class) Long templateId,
    @NotNull @Pattern(regexp = "kk|ru|en") String locale
) {}

@JsonInclude(JsonInclude.Include.NON_NULL)
record MilestoneTemplateItemDTO(
    long id,
    int sortOrder,
    String titleKk,
    String titleRu,
    String titleEn,
    String descriptionKk,
    String descriptionRu,
    String descriptionEn,
    int relativePercent
) {}

@JsonInclude(JsonInclude.Include.NON_NULL)
record MilestoneTemplateDTO(
    long id,
    Long categoryId,
    String nameKk,
    String nameRu,
    String nameEn,
    String descriptionKk,
    String descriptionRu,
    String descriptionEn,
    boolean active,
    List<MilestoneTemplateItemDTO> items,
    long version,
    Instant createdAt,
    Instant updatedAt
) {}

record MilestoneTemplatePreviewItemDTO(int sortOrder, String title, String description, int relativePercent, LocalDate deadline) {}

record MilestoneTemplatePreviewDTO(
    long templateId,
    String locale,
    LocalDate today,
    LocalDate projectDeadline,
    List<MilestoneTemplatePreviewItemDTO> items
) {}
