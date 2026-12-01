package com.campusflow.calendar;

import com.campusflow.account.SessionGuard;
import com.campusflow.calendar.CalendarDtos.BookSlotRequest;
import com.campusflow.calendar.CalendarDtos.CalendarEventsDTO;
import com.campusflow.calendar.CalendarDtos.CancelBookingRequest;
import com.campusflow.calendar.CalendarDtos.CancelSlotRequest;
import com.campusflow.calendar.CalendarDtos.CreateSlotsRequest;
import com.campusflow.calendar.CalendarDtos.ProjectConsultationsDTO;
import com.campusflow.calendar.CalendarDtos.SlotDTO;
import com.campusflow.calendar.CalendarDtos.SlotsPageDTO;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class CalendarResource {

    private static final MediaType TEXT_CALENDAR = new MediaType("text", "calendar", StandardCharsets.UTF_8);

    private final CalendarService calendar;
    private final ConsultationSlotService slots;
    private final SessionGuard sessions;

    public CalendarResource(CalendarService calendar, ConsultationSlotService slots, SessionGuard sessions) {
        this.calendar = calendar;
        this.slots = slots;
        this.sessions = sessions;
    }

    @GetMapping("/api/calendar/events")
    public CalendarEventsDTO events(
        @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
        @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to
    ) {
        return calendar.events(sessions.currentActor(), from, to);
    }

    @GetMapping("/api/calendar/events.ics")
    public ResponseEntity<byte[]> eventsIcs(
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
        @RequestParam(defaultValue = "en") String lang
    ) {
        LocalDate start = from != null ? from : calendar.defaultIcsFrom();
        LocalDate end = to != null ? to : start.plusDays(CalendarService.MAX_RANGE_DAYS - 1L);
        byte[] body = calendar.ics(sessions.currentActor(), start, end, lang);
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(TEXT_CALENDAR);
        headers.setContentDisposition(ContentDisposition.attachment().filename("campusflow.ics", StandardCharsets.UTF_8).build());
        return ResponseEntity.ok().headers(headers).body(body);
    }

    @GetMapping("/api/consultation-slots")
    public SlotsPageDTO mentorSlots(
        @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
        @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to
    ) {
        return slots.mentorSlots(sessions.currentActor(), from, to);
    }

    @GetMapping("/api/projects/{projectId}/consultation-slots")
    public ProjectConsultationsDTO projectSlots(@PathVariable @Min(1) long projectId) {
        return slots.projectSlots(sessions.currentActor(), projectId);
    }

    @PostMapping("/api/consultation-slots")
    @ResponseStatus(HttpStatus.CREATED)
    public List<SlotDTO> create(@Valid @RequestBody CreateSlotsRequest request) {
        return slots.create(sessions.currentActor(), request);
    }

    @PostMapping("/api/consultation-slots/{id}/actions/book")
    public SlotDTO book(@PathVariable @Min(1) long id, @Valid @RequestBody BookSlotRequest request) {
        return slots.book(sessions.currentActor(), id, request);
    }

    @PostMapping("/api/consultation-slots/{id}/actions/cancel-booking")
    public SlotDTO cancelBooking(@PathVariable @Min(1) long id, @Valid @RequestBody CancelBookingRequest request) {
        return slots.cancelBooking(sessions.currentActor(), id, request);
    }

    @PostMapping("/api/consultation-slots/{id}/actions/cancel")
    public SlotDTO cancel(@PathVariable @Min(1) long id, @Valid @RequestBody CancelSlotRequest request) {
        return slots.cancelSlot(sessions.currentActor(), id, request);
    }
}
