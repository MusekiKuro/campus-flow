package com.campusflow.calendar;

import com.campusflow.access.Actor;
import com.campusflow.access.ProjectAccessPolicy;
import com.campusflow.calendar.CalendarDtos.BookSlotRequest;
import com.campusflow.calendar.CalendarDtos.CancelBookingRequest;
import com.campusflow.calendar.CalendarDtos.CancelSlotRequest;
import com.campusflow.calendar.CalendarDtos.CreateSlotsRequest;
import com.campusflow.calendar.CalendarDtos.ProjectConsultationsDTO;
import com.campusflow.calendar.CalendarDtos.SlotDTO;
import com.campusflow.calendar.CalendarDtos.SlotStatus;
import com.campusflow.calendar.CalendarDtos.SlotType;
import com.campusflow.calendar.CalendarDtos.SlotsPageDTO;
import com.campusflow.domain.Project;
import com.campusflow.domain.enumeration.GlobalRole;
import com.campusflow.notification.BusinessEvent;
import com.campusflow.notification.DomainEvents;
import com.campusflow.project.ProjectWriteGuard;
import com.campusflow.shared.ApiException;
import com.campusflow.shared.DeadlinePolicy;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** Mentor consultation / pre-defense slots and their booking by the project leader. */
@Service
public class ConsultationSlotService {

    private static final String SLOT_SELECT =
        "select s.id,s.mentor_id,mu.first_name mentor_first,mu.last_name mentor_last,s.slot_type,s.starts_at,s.ends_at," +
        "s.location,s.status,s.project_id,p.title project_title,te.name team_name,bu.first_name booker_first," +
        "bu.last_name booker_last,s.booking_note,s.cancel_reason,s.version from cf_consultation_slot s " +
        "join jhi_user mu on mu.id=s.mentor_id left join cf_project p on p.id=s.project_id " +
        "left join cf_team te on te.id=p.team_id left join jhi_user bu on bu.id=s.booked_by_user_id ";
    private static final int PROJECT_SLOT_LIMIT = 100;

    private final JdbcTemplate jdbc;
    private final ProjectWriteGuard guard;
    private final ProjectAccessPolicy projectAccess;
    private final DomainEvents events;
    private final Clock clock;

    public ConsultationSlotService(
        JdbcTemplate jdbc,
        ProjectWriteGuard guard,
        ProjectAccessPolicy projectAccess,
        DomainEvents events,
        Clock clock
    ) {
        this.jdbc = jdbc;
        this.guard = guard;
        this.projectAccess = projectAccess;
        this.events = events;
        this.clock = clock;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public SlotsPageDTO mentorSlots(Actor actor, LocalDate from, LocalDate to) {
        guard.requireCurrent(actor);
        if (actor.role() != GlobalRole.MENTOR) throw ApiException.forbidden();
        CalendarService.requireRange(from, to);
        Instant start = from.atStartOfDay(DeadlinePolicy.ALMATY).toInstant();
        Instant end = to.plusDays(1).atStartOfDay(DeadlinePolicy.ALMATY).toInstant();
        List<SlotDTO> slots = jdbc.query(
            SLOT_SELECT + "where s.mentor_id=? and s.starts_at>=? and s.starts_at<? order by s.starts_at,s.id",
            this::map,
            actor.userId(),
            Timestamp.from(start),
            Timestamp.from(end)
        );
        return new SlotsPageDTO(from, to, slots);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public ProjectConsultationsDTO projectSlots(Actor actor, long projectId) {
        guard.requireCurrent(actor);
        if (actor.role() != GlobalRole.STUDENT && actor.role() != GlobalRole.MENTOR) throw ApiException.forbidden();
        Project project = projectAccess.requireRead(actor, projectId);
        Long mentorId = project.getMentorId();
        Instant now = clock.instant();
        List<SlotDTO> slots = new ArrayList<>();
        if (mentorId != null) {
            slots.addAll(
                jdbc.query(
                    SLOT_SELECT +
                        "where (s.mentor_id=? and s.status='OPEN' and s.starts_at>?) or (s.project_id=? and s.status='BOOKED' and s.ends_at>?) " +
                        "order by s.starts_at,s.id limit ?",
                    this::map,
                    mentorId,
                    Timestamp.from(now),
                    projectId,
                    Timestamp.from(now),
                    PROJECT_SLOT_LIMIT
                )
            );
        }
        boolean canBook =
            actor.role() == GlobalRole.STUDENT &&
            mentorId != null &&
            SlotRules.isBookableProjectStatus(project.getStatus()) &&
            isLeader(project.getTeamId(), actor.userId());
        return new ProjectConsultationsDTO(canBook, mentorId, slots);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public List<SlotDTO> create(Actor actor, CreateSlotsRequest request) {
        guard.requireCurrent(actor);
        if (actor.role() != GlobalRole.MENTOR) throw ApiException.forbidden();
        Instant now = clock.instant();
        String location = request.location().trim();
        if (location.isEmpty()) throw new ApiException(HttpStatus.BAD_REQUEST, "request.validation");
        List<SlotRules.Interval> intervals = SlotRules.expand(
            request.startsAt(),
            request.endsAt(),
            request.repeatCount(),
            request.repeatEveryDays(),
            now
        );
        // Serialize all slot creation for this mentor so the overlap check below cannot race another insert.
        guard.lockUsers(actor.userId());
        Instant windowStart = intervals.get(0).start();
        Instant windowEnd = intervals.get(intervals.size() - 1).end();
        List<SlotRules.Interval> existing = jdbc.query(
            "select starts_at,ends_at from cf_consultation_slot where mentor_id=? and status<>'CANCELLED' " +
                "and starts_at<? and ends_at>?",
            (rs, row) -> new SlotRules.Interval(rs.getTimestamp("starts_at").toInstant(), rs.getTimestamp("ends_at").toInstant()),
            actor.userId(),
            Timestamp.from(windowEnd),
            Timestamp.from(windowStart)
        );
        if (SlotRules.anyOverlap(intervals, existing)) throw ApiException.conflict("slot.overlap");

        UUID series = intervals.size() > 1 ? UUID.randomUUID() : null;
        List<Long> ids = new ArrayList<>();
        for (SlotRules.Interval interval : intervals) {
            ids.add(
                jdbc.queryForObject(
                    "insert into cf_consultation_slot(mentor_id,slot_type,starts_at,ends_at,location,status,series_id," +
                        "created_by_user_id,updated_by_user_id) values (?,?,?,?,?,'OPEN',?,?,?) returning id",
                    Long.class,
                    actor.userId(),
                    request.slotType().name(),
                    Timestamp.from(interval.start()),
                    Timestamp.from(interval.end()),
                    location,
                    series,
                    actor.userId(),
                    actor.userId()
                )
            );
        }
        return ids.stream().map(this::require).toList();
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public SlotDTO book(Actor actor, long slotId, BookSlotRequest request) {
        guard.requireCurrent(actor);
        if (actor.role() != GlobalRole.STUDENT) throw ApiException.forbidden();
        // Lock order: Team, Project, User, then the slot row (SELECT ... FOR UPDATE).
        ProjectWriteGuard.LockedProject project = guard.lockProject(request.projectId());
        guard.requireLeader(actor, project);
        guard.lockUsers(actor.userId());
        if (project.mentorId() == null || !SlotRules.isBookableProjectStatus(project.status())) {
            throw ApiException.conflict("state.conflict");
        }
        SlotRow slot = lockSlot(slotId);
        if (slot.mentorId() != project.mentorId()) throw ApiException.notFound();
        Instant now = clock.instant();
        if (SlotRules.hasStarted(slot.startsAt(), now)) throw ApiException.conflict("slot.started");
        if (slot.status() != SlotStatus.OPEN) throw ApiException.conflict("slot.unavailable");
        if (slot.version() != request.expectedVersion()) throw ApiException.conflict("version.conflict");
        Boolean hasUpcoming = jdbc.queryForObject(
            "select exists(select 1 from cf_consultation_slot where project_id=? and status='BOOKED' and slot_type=? and ends_at>?)",
            Boolean.class,
            project.id(),
            slot.type().name(),
            Timestamp.from(now)
        );
        if (Boolean.TRUE.equals(hasUpcoming)) throw ApiException.conflict("slot.projectLimit");
        String note = request.note() == null || request.note().isBlank() ? null : request.note().trim();
        jdbc.update(
            "update cf_consultation_slot set status='BOOKED',project_id=?,booked_by_user_id=?,booked_at=?,booking_note=?," +
                "version=version+1,updated_at=?,updated_by_user_id=? where id=?",
            project.id(),
            actor.userId(),
            Timestamp.from(now),
            note,
            Timestamp.from(now),
            actor.userId(),
            slotId
        );
        recordEvent(slotId, slot.version() + 1, "CONSULTATION_BOOKED", "BOOKED", project.id(), actor.userId(), slot.mentorId());
        return require(slotId);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public SlotDTO cancelBooking(Actor actor, long slotId, CancelBookingRequest request) {
        guard.requireCurrent(actor);
        if (actor.role() != GlobalRole.STUDENT) throw ApiException.forbidden();
        SlotRow peek = peekSlot(slotId);
        if (peek.projectId() == null) throw ApiException.notFound();
        ProjectWriteGuard.LockedProject project = guard.lockProject(peek.projectId());
        guard.requireLeader(actor, project);
        guard.lockUsers(actor.userId());
        SlotRow slot = lockSlot(slotId);
        Instant now = clock.instant();
        if (slot.projectId() == null || slot.projectId() != project.id()) throw ApiException.conflict("slot.unavailable");
        if (slot.version() != request.expectedVersion()) throw ApiException.conflict("version.conflict");
        if (slot.status() != SlotStatus.BOOKED) throw ApiException.conflict("slot.unavailable");
        if (SlotRules.hasStarted(slot.startsAt(), now)) throw ApiException.conflict("slot.started");
        jdbc.update(
            "update cf_consultation_slot set status='OPEN',project_id=null,booked_by_user_id=null,booked_at=null," +
                "booking_note=null,version=version+1,updated_at=?,updated_by_user_id=? where id=?",
            Timestamp.from(now),
            actor.userId(),
            slotId
        );
        recordEvent(
            slotId,
            slot.version() + 1,
            "CONSULTATION_CANCELLED",
            "CANCELLED_BY_LEADER",
            project.id(),
            actor.userId(),
            slot.mentorId()
        );
        return require(slotId);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public SlotDTO cancelSlot(Actor actor, long slotId, CancelSlotRequest request) {
        guard.requireCurrent(actor);
        if (actor.role() != GlobalRole.MENTOR) throw ApiException.forbidden();
        String reason = request.reason().trim();
        if (reason.isEmpty()) throw new ApiException(HttpStatus.BAD_REQUEST, "request.validation");
        SlotRow peek = peekSlot(slotId);
        if (peek.mentorId() != actor.userId()) throw ApiException.notFound();
        boolean projectLocked = false;
        if (peek.projectId() != null) {
            try {
                guard.lockProject(peek.projectId());
                projectLocked = true;
            } catch (ApiException closed) {
                if (closed.status() != HttpStatus.NOT_FOUND) throw closed;
            }
        }
        guard.lockUsers(actor.userId());
        SlotRow slot = lockSlot(slotId);
        Instant now = clock.instant();
        if (slot.mentorId() != actor.userId()) throw ApiException.notFound();
        if (slot.version() != request.expectedVersion()) throw ApiException.conflict("version.conflict");
        if (slot.status() == SlotStatus.CANCELLED) throw ApiException.conflict("slot.unavailable");
        if (SlotRules.hasStarted(slot.startsAt(), now)) throw ApiException.conflict("slot.started");
        jdbc.update(
            "update cf_consultation_slot set status='CANCELLED',cancelled_at=?,cancelled_by_user_id=?,cancel_reason=?," +
                "version=version+1,updated_at=?,updated_by_user_id=? where id=?",
            Timestamp.from(now),
            actor.userId(),
            reason,
            Timestamp.from(now),
            actor.userId(),
            slotId
        );
        if (slot.status() == SlotStatus.BOOKED && slot.projectId() != null && projectLocked) {
            recordEvent(
                slotId,
                slot.version() + 1,
                "CONSULTATION_CANCELLED",
                "CANCELLED_BY_MENTOR",
                slot.projectId(),
                actor.userId(),
                slot.mentorId()
            );
        }
        return require(slotId);
    }

    private void recordEvent(long slotId, long version, String type, String detail, long projectId, long actorId, long mentorId) {
        events.record(
            BusinessEvent.create(
                "consultation-slot:" + slotId + ":v" + version + ":" + detail,
                type,
                slotId,
                projectId,
                new BusinessEvent.Payload(actorId, mentorId, detail),
                clock
            )
        );
    }

    private boolean isLeader(long teamId, long userId) {
        return Boolean.TRUE.equals(
            jdbc.queryForObject(
                "select exists(select 1 from cf_team_member where team_id=? and user_id=? and role='LEADER' and left_at is null)",
                Boolean.class,
                teamId,
                userId
            )
        );
    }

    private SlotRow peekSlot(long slotId) {
        return slotRow("select id,mentor_id,slot_type,starts_at,status,project_id,version from cf_consultation_slot where id=?", slotId);
    }

    private SlotRow lockSlot(long slotId) {
        return slotRow(
            "select id,mentor_id,slot_type,starts_at,status,project_id,version from cf_consultation_slot where id=? for update",
            slotId
        );
    }

    private SlotRow slotRow(String sql, long slotId) {
        List<SlotRow> rows = jdbc.query(
            sql,
            (rs, row) ->
                new SlotRow(
                    rs.getLong("id"),
                    rs.getLong("mentor_id"),
                    SlotType.valueOf(rs.getString("slot_type")),
                    rs.getTimestamp("starts_at").toInstant(),
                    SlotStatus.valueOf(rs.getString("status")),
                    rs.getObject("project_id", Long.class),
                    rs.getLong("version")
                ),
            slotId
        );
        if (rows.isEmpty()) throw ApiException.notFound();
        return rows.get(0);
    }

    private SlotDTO require(long slotId) {
        List<SlotDTO> rows = jdbc.query(SLOT_SELECT + "where s.id=?", this::map, slotId);
        if (rows.isEmpty()) throw ApiException.notFound();
        return rows.get(0);
    }

    private SlotDTO map(ResultSet rs, int row) throws SQLException {
        String bookerFirst = rs.getString("booker_first");
        return new SlotDTO(
            rs.getLong("id"),
            rs.getLong("mentor_id"),
            name(rs.getString("mentor_first"), rs.getString("mentor_last")),
            SlotType.valueOf(rs.getString("slot_type")),
            rs.getTimestamp("starts_at").toInstant(),
            rs.getTimestamp("ends_at").toInstant(),
            rs.getString("location"),
            SlotStatus.valueOf(rs.getString("status")),
            rs.getObject("project_id", Long.class),
            rs.getString("project_title"),
            rs.getString("team_name"),
            bookerFirst == null ? null : name(bookerFirst, rs.getString("booker_last")),
            rs.getString("booking_note"),
            rs.getString("cancel_reason"),
            rs.getLong("version")
        );
    }

    private static String name(String first, String last) {
        return ((first == null ? "" : first) + " " + (last == null ? "" : last)).trim();
    }

    private record SlotRow(long id, long mentorId, SlotType type, Instant startsAt, SlotStatus status, Long projectId, long version) {}
}
