package com.campusflow.showcase;

import com.fasterxml.jackson.annotation.JsonInclude;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/** Public and management DTOs of the project showcase. Public records contain only whitelisted fields. */
public final class ShowcaseDtos {

    private ShowcaseDtos() {}

    public enum ShowcaseState {
        RECOMMENDED,
        PUBLISHED,
        HIDDEN,
    }

    /** Localized category label; the only category data exposed publicly. */
    public record ShowcaseCategoryDTO(long id, String nameKk, String nameRu, String nameEn) {}

    /**
     * The complete public projection of a published project. Never add scores, tasks, comments, files or contact data.
     */
    public record ShowcaseProjectDTO(
        long projectId,
        String title,
        String publicSummary,
        ShowcaseCategoryDTO category,
        String teamName,
        List<String> members,
        @JsonInclude(JsonInclude.Include.NON_NULL) String mentorName,
        LocalDate completedOn,
        @JsonInclude(JsonInclude.Include.NON_NULL) String externalDemoUrl
    ) {}

    public record PageShowcaseProjectDTO(List<ShowcaseProjectDTO> content, int page, int size, long totalElements, int totalPages) {}

    /** Management view for the leader, assigned mentor and administrator. */
    public record ShowcaseManagementDTO(
        long projectId,
        boolean projectCompleted,
        @JsonInclude(JsonInclude.Include.NON_NULL) ShowcaseState state,
        @JsonInclude(JsonInclude.Include.NON_NULL) String publicSummary,
        @JsonInclude(JsonInclude.Include.NON_NULL) String externalDemoUrl,
        @JsonInclude(JsonInclude.Include.NON_NULL) Instant recommendedAt,
        @JsonInclude(JsonInclude.Include.NON_NULL) Instant leaderConsentedAt,
        @JsonInclude(JsonInclude.Include.NON_NULL) Instant publishedAt,
        @JsonInclude(JsonInclude.Include.NON_NULL) Long version,
        boolean canRecommend,
        boolean canConsent,
        boolean canPublish,
        boolean canHide
    ) {}

    public record ShowcaseRecommendRequest(
        @PositiveOrZero Long expectedVersion,
        @NotBlank @Size(max = 2000) String publicSummary,
        @Size(max = 500) String externalDemoUrl
    ) {}

    public record ShowcaseConsentRequest(
        @NotNull @PositiveOrZero Long expectedVersion,
        @NotBlank @Size(max = 2000) String publicSummary,
        @Size(max = 500) String externalDemoUrl
    ) {}

    public record ShowcaseVersionRequest(@NotNull @PositiveOrZero Long expectedVersion) {}
}
