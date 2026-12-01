package com.campusflow.calendar;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.campusflow.calendar.CalendarDtos.CalendarEventDTO;
import com.campusflow.calendar.CalendarDtos.CalendarEventType;
import com.campusflow.calendar.CalendarDtos.SlotStatus;
import com.campusflow.domain.enumeration.ProjectStatus;
import com.campusflow.shared.ApiException;
import com.campusflow.shared.DeadlinePolicy;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;

class CalendarUnitTest {

    private static final Instant NOW = ZonedDateTime.of(2026, 12, 1, 10, 0, 0, 0, DeadlinePolicy.ALMATY).toInstant();

    private static Instant at(int day, int hour) {
        return ZonedDateTime.of(2026, 12, day, hour, 0, 0, 0, DeadlinePolicy.ALMATY).toInstant();
    }

    // ---- ICS ----

    private static CalendarEventDTO deadline(String id, String title, String project) {
        return new CalendarEventDTO(
            id,
            CalendarEventType.TASK_DEADLINE,
            title,
            LocalDate.of(2026, 12, 15),
            true,
            null,
            null,
            7,
            project,
            "TODO",
            false,
            false,
            null
        );
    }

    @Test
    void icsUsesCrlfEscapesTextAndEmitsAllDayDeadlines() {
        String ics = new String(
            IcsWriter.write(List.of(deadline("task-5", "Write; report, v1\\draft\nline2", "Proj")), "en", NOW),
            StandardCharsets.UTF_8
        );
        assertThat(ics).startsWith("BEGIN:VCALENDAR\r\n").endsWith("END:VCALENDAR\r\n");
        assertThat(ics.replace("\r\n", "")).doesNotContain("\n").doesNotContain("\r");
        assertThat(ics).contains("VERSION:2.0\r\n").contains("TZID:Asia/Almaty\r\n");
        assertThat(ics).contains("UID:task-5@campusflow\r\n");
        assertThat(ics).contains("DTSTART;VALUE=DATE:20261215\r\n").contains("DTEND;VALUE=DATE:20261216\r\n");
        assertThat(ics).contains("SUMMARY:Task deadline: Write\\; report\\, v1\\\\draft\\nline2\r\n");
        assertThat(ics).contains("DTSTAMP:20261201T050000Z\r\n");
    }

    @Test
    void icsTimedSlotUsesAlmatyTimeZoneAndLocation() {
        CalendarEventDTO slot = new CalendarEventDTO(
            "slot-9",
            CalendarEventType.PREDEFENSE,
            "Project",
            LocalDate.of(2026, 12, 10),
            false,
            at(10, 14),
            at(10, 15),
            3,
            "Project",
            "BOOKED",
            false,
            false,
            "Room 5, Block A"
        );
        String ics = new String(IcsWriter.write(List.of(slot), "ru", NOW), StandardCharsets.UTF_8);
        assertThat(ics).contains("DTSTART;TZID=Asia/Almaty:20261210T140000\r\n");
        assertThat(ics).contains("DTEND;TZID=Asia/Almaty:20261210T150000\r\n");
        assertThat(ics).contains("LOCATION:Room 5\\, Block A\r\n");
        assertThat(ics).contains("SUMMARY:Предзащита: Project\r\n");
    }

    @Test
    void icsFoldsLongLinesAtSeventyFiveOctetsWithoutSplittingMultiByteCharacters() {
        String longTitle = "Жоба".repeat(60) + " end";
        String ics = new String(IcsWriter.write(List.of(deadline("task-1", longTitle, "P")), "kk", NOW), StandardCharsets.UTF_8);
        String[] lines = ics.split("\r\n");
        for (String line : lines) {
            assertThat(line.getBytes(StandardCharsets.UTF_8).length).isLessThanOrEqualTo(IcsWriter.MAX_LINE_OCTETS);
        }
        String unfolded = ics.replace("\r\n ", "");
        assertThat(unfolded).contains("SUMMARY:Тапсырма мерзімі: " + longTitle);
        assertThat(unfolded).doesNotContain("�");
    }

    @Test
    void escapeDropsControlCharactersAndNormalizesNewlines() {
        assertThat(IcsWriter.escape("a\r\nb\rc\td\u0007")).isEqualTo("a\\nb\\nc d");
        assertThat(IcsWriter.escape(null)).isEmpty();
    }

    // ---- Intervals ----

    @Test
    void overlapIsHalfOpen() {
        assertThat(SlotRules.overlaps(at(2, 10), at(2, 11), at(2, 11), at(2, 12))).isFalse();
        assertThat(SlotRules.overlaps(at(2, 10), at(2, 11), at(2, 10), at(2, 11))).isTrue();
        assertThat(SlotRules.overlaps(at(2, 10), at(2, 12), at(2, 11), at(2, 13))).isTrue();
        assertThat(SlotRules.overlaps(at(2, 11), at(2, 13), at(2, 10), at(2, 12))).isTrue();
        assertThat(SlotRules.overlaps(at(2, 10), at(2, 14), at(2, 11), at(2, 12))).isTrue();
        assertThat(SlotRules.overlaps(at(2, 10), at(2, 11), at(3, 10), at(3, 11))).isFalse();
    }

    @Test
    void anyOverlapDetectsConflictWithExistingSlots() {
        var candidates = List.of(new SlotRules.Interval(at(3, 10), at(3, 11)), new SlotRules.Interval(at(10, 10), at(10, 11)));
        assertThat(SlotRules.anyOverlap(candidates, List.of(new SlotRules.Interval(at(10, 10), at(10, 12))))).isTrue();
        assertThat(SlotRules.anyOverlap(candidates, List.of(new SlotRules.Interval(at(3, 11), at(3, 12))))).isFalse();
        assertThat(SlotRules.anyOverlap(candidates, List.of())).isFalse();
    }

    @Test
    void expandBuildsWeeklySeriesInAlmatyTime() {
        var series = SlotRules.expand(at(2, 10), at(2, 11), 3, null, NOW);
        assertThat(series).hasSize(3);
        assertThat(series.get(1).start()).isEqualTo(at(9, 10));
        assertThat(series.get(2).end()).isEqualTo(at(16, 11));
        var single = SlotRules.expand(at(2, 10), at(2, 11), null, null, NOW);
        assertThat(single).hasSize(1);
    }

    @Test
    void expandRejectsInvalidIntervals() {
        assertThatThrownBy(() -> SlotRules.expand(at(2, 11), at(2, 10), 1, 7, NOW)).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> SlotRules.expand(at(2, 10), at(2, 10).plus(Duration.ofMinutes(5)), 1, 7, NOW)).isInstanceOf(
            ApiException.class
        );
        assertThatThrownBy(() -> SlotRules.expand(at(2, 10), at(2, 16), 1, 7, NOW)).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> SlotRules.expand(NOW.minusSeconds(60), NOW.plusSeconds(3600), 1, 7, NOW)).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> SlotRules.expand(at(2, 10), at(2, 11), 21, 7, NOW)).isInstanceOf(ApiException.class);
        // 3h slots every day are fine; a 4h slot with a zero-day step is rejected.
        assertThat(SlotRules.expand(at(2, 10), at(2, 13), 5, 1, NOW)).hasSize(5);
        assertThatThrownBy(() -> SlotRules.expand(at(2, 10), at(2, 13), 2, 0, NOW)).isInstanceOf(ApiException.class);
    }

    // ---- Status rules ----

    @Test
    void bookingAndCancellationRulesRespectStatusAndStartTime() {
        Instant start = at(5, 10);
        Instant before = start.minusSeconds(1);
        assertThat(SlotRules.canBook(SlotStatus.OPEN, start, before)).isTrue();
        assertThat(SlotRules.canBook(SlotStatus.OPEN, start, start)).isFalse();
        assertThat(SlotRules.canBook(SlotStatus.BOOKED, start, before)).isFalse();
        assertThat(SlotRules.canBook(SlotStatus.CANCELLED, start, before)).isFalse();

        assertThat(SlotRules.canCancelBooking(SlotStatus.BOOKED, start, before)).isTrue();
        assertThat(SlotRules.canCancelBooking(SlotStatus.BOOKED, start, start)).isFalse();
        assertThat(SlotRules.canCancelBooking(SlotStatus.OPEN, start, before)).isFalse();

        assertThat(SlotRules.canCancelByMentor(SlotStatus.OPEN, start, before)).isTrue();
        assertThat(SlotRules.canCancelByMentor(SlotStatus.BOOKED, start, before)).isTrue();
        assertThat(SlotRules.canCancelByMentor(SlotStatus.CANCELLED, start, before)).isFalse();
        assertThat(SlotRules.canCancelByMentor(SlotStatus.OPEN, start, start)).isFalse();
    }

    @Test
    void onlyActiveProjectStatusesAreBookable() {
        for (ProjectStatus status : ProjectStatus.values()) {
            boolean expected = status == ProjectStatus.APPROVED || status == ProjectStatus.IN_PROGRESS || status == ProjectStatus.REVIEW;
            assertThat(SlotRules.isBookableProjectStatus(status)).as(status.name()).isEqualTo(expected);
        }
    }

    // ---- Range ----

    @Test
    void rangeIsLimitedTo366Days() {
        LocalDate from = LocalDate.of(2026, 1, 1);
        CalendarService.requireRange(from, from);
        CalendarService.requireRange(from, from.plusDays(365));
        assertThatThrownBy(() -> CalendarService.requireRange(from, from.plusDays(366))).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> CalendarService.requireRange(from, from.minusDays(1))).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> CalendarService.requireRange(null, from)).isInstanceOf(ApiException.class);
    }

    @Test
    void languageNormalizationFallsBackToEnglish() {
        assertThat(CalendarService.normalizeLang("ru-RU")).isEqualTo("ru");
        assertThat(CalendarService.normalizeLang("KK")).isEqualTo("kk");
        assertThat(CalendarService.normalizeLang("de")).isEqualTo("en");
        assertThat(CalendarService.normalizeLang(null)).isEqualTo("en");
    }
}
