package com.campusflow.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.campusflow.shared.DeadlinePolicy;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.TestPropertySource;
import tools.jackson.databind.JsonNode;

/** FEAT-08: calendar access, slot rules, concurrent booking and outbox-driven localized notifications. */
@TestPropertySource(properties = "spring.datasource.hikari.maximum-pool-size=8")
class ConsultationSlotIT extends NotificationTestSupport {

    private static Instant future(int days, int hour) {
        return Instant.now().plus(days, ChronoUnit.DAYS).truncatedTo(ChronoUnit.DAYS).plus(hour, ChronoUnit.HOURS);
    }

    private MockHttpServletResponse createSlot(Session mentor, Instant start, int minutes, Integer repeat) throws Exception {
        Map<String, Object> body = new HashMap<>();
        body.put("slotType", "CONSULTATION");
        body.put("startsAt", start.toString());
        body.put("endsAt", start.plus(minutes, ChronoUnit.MINUTES).toString());
        body.put("location", "Room 101");
        if (repeat != null) body.put("repeatCount", repeat);
        return mvc
            .perform(
                post("/api/consultation-slots")
                    .header("Authorization", mentor.bearer())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(json.writeValueAsBytes(body))
            )
            .andReturn()
            .getResponse();
    }

    private long createOneSlot(Session mentor, Instant start) throws Exception {
        MockHttpServletResponse response = createSlot(mentor, start, 30, null);
        assertThat(response.getStatus()).isEqualTo(201);
        return json.readTree(response.getContentAsString()).get(0).path("id").asLong();
    }

    private MockHttpServletResponse book(Session actor, long slotId, long projectId, long version) throws Exception {
        return mvc
            .perform(
                post("/api/consultation-slots/{id}/actions/book", slotId)
                    .header("Authorization", actor.bearer())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(json.writeValueAsBytes(Map.of("expectedVersion", version, "projectId", projectId, "note", "Need review")))
            )
            .andReturn()
            .getResponse();
    }

    private MockHttpServletResponse action(Session actor, String path, long slotId, Map<String, Object> body) throws Exception {
        return mvc
            .perform(
                post("/api/consultation-slots/{id}/actions/" + path, slotId)
                    .header("Authorization", actor.bearer())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(json.writeValueAsBytes(body))
            )
            .andReturn()
            .getResponse();
    }

    private String errorCode(MockHttpServletResponse response) throws Exception {
        return json.readTree(response.getContentAsString()).path("code").asText();
    }

    @Test
    void mentorRulesRejectOverlapsAndCreateSeries() throws Exception {
        Fixture f = fixture("IN_PROGRESS");
        Instant start = future(10, 6);

        assertThat(createSlot(f.leader(), start, 30, null).getStatus()).isEqualTo(403);
        assertThat(createSlot(f.admin(), start, 30, null).getStatus()).isEqualTo(403);

        long slot = createOneSlot(f.mentor(), start);
        assertThat(slot).isPositive();
        MockHttpServletResponse overlap = createSlot(f.mentor(), start.plus(15, ChronoUnit.MINUTES), 30, null);
        assertThat(overlap.getStatus()).isEqualTo(409);
        assertThat(errorCode(overlap)).isEqualTo("slot.overlap");
        // Back-to-back is allowed.
        assertThat(createSlot(f.mentor(), start.plus(30, ChronoUnit.MINUTES), 30, null).getStatus()).isEqualTo(201);

        MockHttpServletResponse series = createSlot(f.mentor(), future(20, 6), 45, 3);
        assertThat(series.getStatus()).isEqualTo(201);
        assertThat(json.readTree(series.getContentAsString()).size()).isEqualTo(3);
        // Series that collides with an existing slot is rejected as a whole.
        MockHttpServletResponse colliding = createSlot(f.mentor(), future(13, 6), 45, 2);
        assertThat(colliding.getStatus()).isEqualTo(409);
        assertThat(errorCode(colliding)).isEqualTo("slot.overlap");
        assertThat(
            jdbc.queryForObject(
                "select count(*) from cf_consultation_slot where mentor_id=? and starts_at=?",
                Integer.class,
                f.mentor().id(),
                java.sql.Timestamp.from(future(13, 6))
            )
        ).isZero();
        assertThat(createSlot(f.mentor(), Instant.now().minus(1, ChronoUnit.HOURS), 30, null).getStatus()).isEqualTo(400);
    }

    @Test
    void concurrentBookingOfOneSlotByTwoLeadersYieldsOneOkAndOneConflict() throws Exception {
        Fixture first = fixture("IN_PROGRESS");
        Fixture second = fixture("IN_PROGRESS");
        tx.executeWithoutResult(s -> jdbc.update("update cf_project set mentor_id=? where id=?", first.mentor().id(), second.projectId()));
        long slotId = createOneSlot(first.mentor(), future(5, 6));
        long slotVersion = jdbc.queryForObject("select version from cf_consultation_slot where id=?", Long.class, slotId);

        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch go = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            List<Future<Integer>> results = new ArrayList<>();
            for (Fixture f : List.of(first, second)) {
                results.add(
                    pool.submit(() -> {
                        ready.countDown();
                        go.await();
                        return book(f.leader(), slotId, f.projectId(), slotVersion).getStatus();
                    })
                );
            }
            ready.await(10, TimeUnit.SECONDS);
            go.countDown();
            List<Integer> statuses = new ArrayList<>();
            for (Future<Integer> result : results) statuses.add(result.get(30, TimeUnit.SECONDS));
            assertThat(statuses).containsExactlyInAnyOrder(200, 409);
        } finally {
            pool.shutdownNow();
        }
        assertThat(jdbc.queryForObject("select status from cf_consultation_slot where id=?", String.class, slotId)).isEqualTo("BOOKED");
        assertThat(
            jdbc.queryForObject(
                "select count(*) from cf_outbox_event where event_type='CONSULTATION_BOOKED' and object_id=?",
                Integer.class,
                slotId
            )
        ).isEqualTo(1);
    }

    @Test
    void bookingRulesRestrictWhoWhenAndWhichProject() throws Exception {
        Fixture f = fixture("IN_PROGRESS");
        Fixture other = fixture("IN_PROGRESS");
        long slotId = createOneSlot(f.mentor(), future(6, 6));
        long version = 0;

        assertThat(book(f.member(), slotId, f.projectId(), version).getStatus()).isEqualTo(403);
        assertThat(book(f.outsider(), slotId, f.projectId(), version).getStatus()).isEqualTo(404);
        assertThat(book(f.mentor(), slotId, f.projectId(), version).getStatus()).isEqualTo(403);
        // The project of another mentor cannot book this mentor's slot.
        assertThat(book(other.leader(), slotId, other.projectId(), version).getStatus()).isEqualTo(404);
        // Wrong version.
        assertThat(book(f.leader(), slotId, f.projectId(), 5).getStatus()).isEqualTo(409);
        // Inactive project status.
        tx.executeWithoutResult(s -> jdbc.update("update cf_project set status='SUBMITTED' where id=?", f.projectId()));
        assertThat(book(f.leader(), slotId, f.projectId(), version).getStatus()).isEqualTo(409);
        tx.executeWithoutResult(s -> jdbc.update("update cf_project set status='REVIEW' where id=?", f.projectId()));

        MockHttpServletResponse ok = book(f.leader(), slotId, f.projectId(), version);
        assertThat(ok.getStatus()).isEqualTo(200);
        JsonNode booked = json.readTree(ok.getContentAsString());
        assertThat(booked.path("status").asText()).isEqualTo("BOOKED");
        assertThat(booked.path("version").asLong()).isEqualTo(1);
        // Already booked.
        assertThat(book(f.leader(), slotId, f.projectId(), 1).getStatus()).isEqualTo(409);

        // One upcoming booking of the same type per project.
        long secondSlot = createOneSlot(f.mentor(), future(7, 6));
        MockHttpServletResponse limit = book(f.leader(), secondSlot, f.projectId(), 0);
        assertThat(limit.getStatus()).isEqualTo(409);
        assertThat(errorCode(limit)).isEqualTo("slot.projectLimit");

        // Only the leader cancels the booking, and the slot reopens.
        assertThat(action(f.member(), "cancel-booking", slotId, Map.of("expectedVersion", 1)).getStatus()).isEqualTo(403);
        MockHttpServletResponse cancelled = action(f.leader(), "cancel-booking", slotId, Map.of("expectedVersion", 1));
        assertThat(cancelled.getStatus()).isEqualTo(200);
        JsonNode reopened = json.readTree(cancelled.getContentAsString());
        assertThat(reopened.path("status").asText()).isEqualTo("OPEN");
        assertThat(reopened.path("projectId").isMissingNode()).isTrue();

        // After the start time a booking cannot be made or cancelled.
        long startedSlot = createOneSlot(f.mentor(), future(8, 6));
        assertThat(book(f.leader(), startedSlot, f.projectId(), 0).getStatus()).isEqualTo(200);
        tx.executeWithoutResult(s ->
            jdbc.update(
                "update cf_consultation_slot set starts_at=now()-interval '2 hours',ends_at=now()-interval '1 hour' where id=?",
                startedSlot
            )
        );
        MockHttpServletResponse late = action(f.leader(), "cancel-booking", startedSlot, Map.of("expectedVersion", 1));
        assertThat(late.getStatus()).isEqualTo(409);
        assertThat(errorCode(late)).isEqualTo("slot.started");
    }

    @Test
    void bookingAndCancellationsPublishOutboxEventsAndLocalizedNotifications() throws Exception {
        Fixture f = fixture("IN_PROGRESS");
        tx.executeWithoutResult(s -> {
            jdbc.update("update jhi_user set lang_key='en' where id=?", f.mentor().id());
            jdbc.update("update jhi_user set lang_key='kk' where id=?", f.leader().id());
            jdbc.update("update jhi_user set lang_key='ru' where id=?", f.member().id());
        });
        long slotId = createOneSlot(f.mentor(), future(9, 6));

        assertThat(book(f.leader(), slotId, f.projectId(), 0).getStatus()).isEqualTo(200);
        Map<String, Object> event = jdbc.queryForMap(
            "select event_key,event_type,project_id,payload_json->>'detailCode' detail from cf_outbox_event where object_id=? and event_type='CONSULTATION_BOOKED'",
            slotId
        );
        assertThat(event.get("event_key")).isEqualTo("consultation-slot:" + slotId + ":v1:BOOKED");
        assertThat(((Number) event.get("project_id")).longValue()).isEqualTo(f.projectId());
        assertThat(event.get("detail")).isEqualTo("BOOKED");

        assertThat(pollWorker()).isGreaterThanOrEqualTo(1);
        JsonNode mentorList = body(list(f.mentor(), 0, 20, false)).path("content");
        JsonNode bookedNotice = null;
        for (JsonNode n : mentorList) if ("CONSULTATION_BOOKED".equals(n.path("type").asText())) bookedNotice = n;
        assertThat(bookedNotice).isNotNull();
        assertThat(bookedNotice.path("title").asText()).isEqualTo(NotificationText.title(NotificationType.CONSULTATION_BOOKED, "en"));
        assertThat(bookedNotice.path("targetType").asText()).isEqualTo("PROJECT");
        assertThat(bookedNotice.path("targetId").asLong()).isEqualTo(f.projectId());
        assertThat(
            body(list(f.leader(), 0, 20, false))
                .path("totalElements")
                .asLong()
        ).isZero();
        assertThat(
            jdbc.queryForObject(
                "select count(*) from cf_notification_delivery d join cf_notification n on n.id=d.notification_id " +
                    "where n.template_key='CONSULTATION_BOOKED' and n.recipient_id=? and d.channel='EMAIL'",
                Integer.class,
                f.mentor().id()
            )
        ).isEqualTo(1);

        // Mentor cancels the booked slot: leader (kk) and member (ru) are notified in their languages.
        MockHttpServletResponse cancel = action(f.mentor(), "cancel", slotId, Map.of("expectedVersion", 1, "reason", "Sick leave"));
        assertThat(cancel.getStatus()).isEqualTo(200);
        assertThat(json.readTree(cancel.getContentAsString()).path("cancelReason").asText()).isEqualTo("Sick leave");
        assertThat(pollWorker()).isGreaterThanOrEqualTo(1);
        assertThat(titleOf(f.leader(), "CONSULTATION_CANCELLED")).isEqualTo(
            NotificationText.title(NotificationType.CONSULTATION_CANCELLED, "kk")
        );
        assertThat(titleOf(f.member(), "CONSULTATION_CANCELLED")).isEqualTo(
            NotificationText.title(NotificationType.CONSULTATION_CANCELLED, "ru")
        );
        assertThat(titleOf(f.outsider(), "CONSULTATION_CANCELLED")).isNull();

        // Leader cancellation notifies the mentor in English.
        long second = createOneSlot(f.mentor(), future(11, 6));
        assertThat(book(f.leader(), second, f.projectId(), 0).getStatus()).isEqualTo(200);
        assertThat(action(f.leader(), "cancel-booking", second, Map.of("expectedVersion", 1)).getStatus()).isEqualTo(200);
        assertThat(pollWorker()).isGreaterThanOrEqualTo(1);
        assertThat(titleOf(f.mentor(), "CONSULTATION_CANCELLED")).isEqualTo(
            NotificationText.title(NotificationType.CONSULTATION_CANCELLED, "en")
        );
        assertThat(
            jdbc.queryForObject(
                "select event_key from cf_outbox_event where object_id=? and event_type='CONSULTATION_CANCELLED'",
                String.class,
                second
            )
        ).isEqualTo("consultation-slot:" + second + ":v2:CANCELLED_BY_LEADER");

        // Cancelling an unbooked slot needs a reason and publishes nothing.
        long open = createOneSlot(f.mentor(), future(12, 6));
        assertThat(action(f.mentor(), "cancel", open, Map.of("expectedVersion", 0, "reason", " ")).getStatus()).isEqualTo(400);
        assertThat(action(f.mentor(), "cancel", open, Map.of("expectedVersion", 0, "reason", "Not needed")).getStatus()).isEqualTo(200);
        assertThat(
            jdbc.queryForObject(
                "select count(*) from cf_outbox_event where object_id=? and event_type like 'CONSULTATION%'",
                Integer.class,
                open
            )
        ).isZero();
        assertThat(action(f.mentor(), "cancel", open, Map.of("expectedVersion", 1, "reason", "Again")).getStatus()).isEqualTo(409);
    }

    private String titleOf(Session recipient, String type) throws Exception {
        for (JsonNode n : body(list(recipient, 0, 50, false)).path("content")) {
            if (type.equals(n.path("type").asText())) return n.path("title").asText();
        }
        return null;
    }

    @Test
    void calendarShowsOnlyAccessibleItemsAndExportsIcs() throws Exception {
        Fixture f = fixture("IN_PROGRESS");
        Fixture foreign = fixture("IN_PROGRESS");
        LocalDate today = LocalDate.now(DeadlinePolicy.ALMATY);
        LocalDate deadline = today.plusDays(30);
        tx.executeWithoutResult(s -> {
            jdbc.update("update cf_project set deadline=? where id in (?,?)", deadline, f.projectId(), foreign.projectId());
            jdbc.update(
                "insert into cf_milestone(project_id,title,description,deadline,status,created_by_user_id,updated_by_user_id) " +
                    "values (?, 'Milestone one', 'Desc', ?, 'NOT_STARTED', ?, ?)",
                f.projectId(),
                today.plusDays(10),
                f.leader().id(),
                f.leader().id()
            );
            jdbc.update(
                "insert into cf_task(project_id,title,description,assignee_id,status,priority,deadline,created_by_user_id,updated_by_user_id) " +
                    "values (?, 'Mine', 'Desc', ?, 'TODO', 'HIGH', ?, ?, ?), (?, 'Other', 'Desc', ?, 'TODO', 'HIGH', ?, ?, ?)",
                f.projectId(),
                f.member().id(),
                today.plusDays(12),
                f.leader().id(),
                f.leader().id(),
                f.projectId(),
                f.leader().id(),
                today.plusDays(12),
                f.leader().id(),
                f.leader().id()
            );
        });
        long slotId = createOneSlot(f.mentor(), future(3, 6));
        assertThat(book(f.leader(), slotId, f.projectId(), 0).getStatus()).isEqualTo(200);

        String range = "from=" + today + "&to=" + today.plusDays(60);
        JsonNode member = json.readTree(
            mvc
                .perform(get("/api/calendar/events?" + range).header("Authorization", f.member().bearer()))
                .andReturn()
                .getResponse()
                .getContentAsString()
        );
        List<String> types = new ArrayList<>();
        for (JsonNode e : member.path("events")) types.add(e.path("type").asText() + ":" + e.path("title").asText());
        assertThat(types).anyMatch(t -> t.startsWith("PROJECT_DEADLINE"));
        assertThat(types).contains("MILESTONE_DEADLINE:Milestone one", "TASK_DEADLINE:Mine");
        assertThat(types).doesNotContain("TASK_DEADLINE:Other");
        assertThat(types).anyMatch(t -> t.startsWith("CONSULTATION"));
        for (JsonNode e : member.path("events")) assertThat(e.path("projectId").asLong()).isEqualTo(f.projectId());

        JsonNode mentor = json.readTree(
            mvc
                .perform(get("/api/calendar/events?" + range).header("Authorization", f.mentor().bearer()))
                .andReturn()
                .getResponse()
                .getContentAsString()
        );
        List<String> mentorTypes = new ArrayList<>();
        for (JsonNode e : mentor.path("events")) mentorTypes.add(e.path("type").asText());
        assertThat(mentorTypes).doesNotContain("TASK_DEADLINE").contains("PROJECT_DEADLINE", "MILESTONE_DEADLINE", "CONSULTATION");

        JsonNode outsider = json.readTree(
            mvc
                .perform(get("/api/calendar/events?" + range).header("Authorization", f.outsider().bearer()))
                .andReturn()
                .getResponse()
                .getContentAsString()
        );
        assertThat(outsider.path("events").size()).isZero();
        assertThat(
            mvc
                .perform(get("/api/calendar/events?" + range).header("Authorization", f.admin().bearer()))
                .andReturn()
                .getResponse()
                .getStatus()
        ).isEqualTo(403);
        assertThat(
            mvc
                .perform(get("/api/calendar/events?" + range))
                .andReturn()
                .getResponse()
                .getStatus()
        ).isEqualTo(401);
        String tooLong = "from=" + today + "&to=" + today.plusDays(366);
        assertThat(
            mvc
                .perform(get("/api/calendar/events?" + tooLong).header("Authorization", f.member().bearer()))
                .andReturn()
                .getResponse()
                .getStatus()
        ).isEqualTo(400);

        MockHttpServletResponse ics = mvc
            .perform(get("/api/calendar/events.ics?" + range + "&lang=ru").header("Authorization", f.member().bearer()))
            .andReturn()
            .getResponse();
        assertThat(ics.getStatus()).isEqualTo(200);
        assertThat(ics.getContentType()).startsWith("text/calendar");
        String text = ics.getContentAsString(StandardCharsets.UTF_8);
        assertThat(text).startsWith("BEGIN:VCALENDAR\r\n").contains("TZID:Asia/Almaty").contains("Дедлайн задачи: Mine");
        assertThat(text).doesNotContain("Other");
        assertThat(
            mvc.perform(get("/api/calendar/events.ics").header("Authorization", f.member().bearer())).andReturn().getResponse().getStatus()
        ).isEqualTo(200);
    }

    @Test
    void projectConsultationsExposeOpenSlotsAndBookingAbilityOnlyToTheLeader() throws Exception {
        Fixture f = fixture("APPROVED");
        long slotId = createOneSlot(f.mentor(), future(14, 6));

        JsonNode asLeader = json.readTree(
            mvc
                .perform(get("/api/projects/{id}/consultation-slots", f.projectId()).header("Authorization", f.leader().bearer()))
                .andReturn()
                .getResponse()
                .getContentAsString()
        );
        assertThat(asLeader.path("canBook").asBoolean()).isTrue();
        assertThat(asLeader.path("slots").get(0).path("id").asLong()).isEqualTo(slotId);
        JsonNode asMember = json.readTree(
            mvc
                .perform(get("/api/projects/{id}/consultation-slots", f.projectId()).header("Authorization", f.member().bearer()))
                .andReturn()
                .getResponse()
                .getContentAsString()
        );
        assertThat(asMember.path("canBook").asBoolean()).isFalse();
        assertThat(
            mvc
                .perform(get("/api/projects/{id}/consultation-slots", f.projectId()).header("Authorization", f.outsider().bearer()))
                .andReturn()
                .getResponse()
                .getStatus()
        ).isEqualTo(404);
        assertThat(
            mvc
                .perform(get("/api/projects/{id}/consultation-slots", f.projectId()).header("Authorization", f.replacement().bearer()))
                .andReturn()
                .getResponse()
                .getStatus()
        ).isEqualTo(404);
    }
}
