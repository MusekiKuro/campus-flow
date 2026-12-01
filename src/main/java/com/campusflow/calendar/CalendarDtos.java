package com.campusflow.calendar;

import com.fasterxml.jackson.annotation.JsonInclude;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

public final class CalendarDtos {

    private CalendarDtos() {}

    public enum CalendarEventType {
        PROJECT_DEADLINE,
        MILESTONE_DEADLINE,
        TASK_DEADLINE,
        CONSULTATION,
        PREDEFENSE,
    }

    public enum SlotType {
        CONSULTATION,
        PREDEFENSE,
    }

    public enum SlotStatus {
        OPEN,
        BOOKED,
        CANCELLED,
    }

    /** One calendar entry. Deadlines are all-day on {@code date}; slots carry {@code startsAt}/{@code endsAt}. */
    public record CalendarEventDTO(
        String id,
        CalendarEventType type,
        String title,
        LocalDate date,
        boolean allDay,
        @JsonInclude(JsonInclude.Include.NON_NULL) Instant startsAt,
        @JsonInclude(JsonInclude.Include.NON_NULL) Instant endsAt,
        long projectId,
        String projectTitle,
        String status,
        boolean done,
        boolean overdue,
        @JsonInclude(JsonInclude.Include.NON_NULL) String location
    ) {}

    public record CalendarEventsDTO(LocalDate from, LocalDate to, List<CalendarEventDTO> events) {}

    public record SlotDTO(
        long id,
        long mentorId,
        String mentorName,
        SlotType slotType,
        Instant startsAt,
        Instant endsAt,
        String location,
        SlotStatus status,
        @JsonInclude(JsonInclude.Include.NON_NULL) Long projectId,
        @JsonInclude(JsonInclude.Include.NON_NULL) String projectTitle,
        @JsonInclude(JsonInclude.Include.NON_NULL) String teamName,
        @JsonInclude(JsonInclude.Include.NON_NULL) String bookedByName,
        @JsonInclude(JsonInclude.Include.NON_NULL) String bookingNote,
        @JsonInclude(JsonInclude.Include.NON_NULL) String cancelReason,
        long version
    ) {}

    public record ProjectConsultationsDTO(boolean canBook, @JsonInclude(JsonInclude.Include.NON_NULL) Long mentorId, List<SlotDTO> slots) {}

    public record SlotsPageDTO(LocalDate from, LocalDate to, List<SlotDTO> slots) {}

    public record CreateSlotsRequest(
        @NotNull SlotType slotType,
        @NotNull Instant startsAt,
        @NotNull Instant endsAt,
        @NotBlank @Size(max = 300) String location,
        @Positive @jakarta.validation.constraints.Max(SlotRules.MAX_SERIES_COUNT) Integer repeatCount,
        @Positive @jakarta.validation.constraints.Max(SlotRules.MAX_SERIES_STEP_DAYS) Integer repeatEveryDays
    ) {}

    public record BookSlotRequest(
        @NotNull @PositiveOrZero Long expectedVersion,
        @NotNull @Positive Long projectId,
        @Size(max = 1000) String note
    ) {}

    public record CancelBookingRequest(@NotNull @PositiveOrZero Long expectedVersion) {}

    public record CancelSlotRequest(@NotNull @PositiveOrZero Long expectedVersion, @NotBlank @Size(max = 1000) String reason) {}
}
