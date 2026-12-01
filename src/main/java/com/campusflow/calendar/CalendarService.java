package com.campusflow.calendar;

import com.campusflow.access.Actor;
import com.campusflow.access.ProjectAccessPolicy;
import com.campusflow.calendar.CalendarDtos.CalendarEventDTO;
import com.campusflow.calendar.CalendarDtos.CalendarEventType;
import com.campusflow.calendar.CalendarDtos.CalendarEventsDTO;
import com.campusflow.domain.Project;
import com.campusflow.domain.enumeration.GlobalRole;
import com.campusflow.domain.enumeration.ProjectStatus;
import com.campusflow.project.ProjectWriteGuard;
import com.campusflow.repository.ProjectRepository;
import com.campusflow.shared.ApiException;
import com.campusflow.shared.DeadlinePolicy;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** Unified deadline calendar. Visibility is exactly {@link ProjectAccessPolicy#visibleProjects(Actor)}. */
@Service
public class CalendarService {

    static final int MAX_RANGE_DAYS = 366;
    static final int DEFAULT_ICS_PAST_DAYS = 30;

    private final JdbcTemplate jdbc;
    private final ProjectWriteGuard guard;
    private final ProjectAccessPolicy projectAccess;
    private final ProjectRepository projects;
    private final DeadlinePolicy deadlines;
    private final Clock clock;

    public CalendarService(
        JdbcTemplate jdbc,
        ProjectWriteGuard guard,
        ProjectAccessPolicy projectAccess,
        ProjectRepository projects,
        DeadlinePolicy deadlines,
        Clock clock
    ) {
        this.jdbc = jdbc;
        this.guard = guard;
        this.projectAccess = projectAccess;
        this.projects = projects;
        this.deadlines = deadlines;
        this.clock = clock;
    }

    public LocalDate today() {
        return LocalDate.ofInstant(clock.instant(), DeadlinePolicy.ALMATY);
    }

    public LocalDate defaultIcsFrom() {
        return today().minusDays(DEFAULT_ICS_PAST_DAYS);
    }

    public LocalDate defaultIcsTo() {
        return defaultIcsFrom().plusDays(MAX_RANGE_DAYS - 1L);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public CalendarEventsDTO events(Actor actor, LocalDate from, LocalDate to) {
        return new CalendarEventsDTO(from, to, collect(actor, from, to));
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public byte[] ics(Actor actor, LocalDate from, LocalDate to, String lang) {
        List<CalendarEventDTO> events = collect(actor, from, to);
        return IcsWriter.write(events, normalizeLang(lang), clock.instant());
    }

    static String normalizeLang(String lang) {
        if (lang == null) return "en";
        String value = lang.toLowerCase(java.util.Locale.ROOT);
        if (value.startsWith("ru")) return "ru";
        if (value.startsWith("kk")) return "kk";
        return "en";
    }

    static void requireRange(LocalDate from, LocalDate to) {
        if (from == null || to == null || to.isBefore(from) || ChronoUnit.DAYS.between(from, to) + 1 > MAX_RANGE_DAYS) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "request.validation");
        }
    }

    private List<CalendarEventDTO> collect(Actor actor, LocalDate from, LocalDate to) {
        guard.requireCurrent(actor);
        if (
            actor.role() != GlobalRole.STUDENT && actor.role() != GlobalRole.MENTOR && actor.role() != GlobalRole.HEAD
        ) throw ApiException.forbidden();
        requireRange(from, to);

        List<Project> visible = projects.findAll(projectAccess.visibleProjects(actor));
        if (visible.isEmpty()) return List.of();
        Map<Long, Project> byId = new HashMap<>();
        for (Project p : visible) byId.put(p.getId(), p);
        List<Long> ids = new ArrayList<>(byId.keySet());
        ids.sort(null);
        String in = String.join(",", Collections.nCopies(ids.size(), "?"));
        Instant now = clock.instant();

        List<CalendarEventDTO> events = new ArrayList<>();
        for (Project p : visible) {
            LocalDate deadline = p.getDeadline();
            if (deadline == null || deadline.isBefore(from) || deadline.isAfter(to)) continue;
            boolean done = p.getStatus() == ProjectStatus.COMPLETED;
            events.add(
                new CalendarEventDTO(
                    "project-" + p.getId(),
                    CalendarEventType.PROJECT_DEADLINE,
                    p.getTitle(),
                    deadline,
                    true,
                    null,
                    null,
                    p.getId(),
                    p.getTitle(),
                    p.getStatus().name(),
                    done,
                    !done && deadlines.isOverdue(deadline, now),
                    null
                )
            );
        }

        List<Object> milestoneArgs = new ArrayList<>(ids);
        milestoneArgs.add(from);
        milestoneArgs.add(to);
        jdbc.query(
            "select m.id,m.project_id,m.title,m.deadline,m.status from cf_milestone m where m.project_id in (" +
                in +
                ") and m.deleted_at is null and m.deadline>=? and m.deadline<=?",
            rs -> {
                LocalDate deadline = rs.getDate("deadline").toLocalDate();
                long projectId = rs.getLong("project_id");
                boolean done = "COMPLETED".equals(rs.getString("status"));
                events.add(
                    new CalendarEventDTO(
                        "milestone-" + rs.getLong("id"),
                        CalendarEventType.MILESTONE_DEADLINE,
                        rs.getString("title"),
                        deadline,
                        true,
                        null,
                        null,
                        projectId,
                        byId.get(projectId).getTitle(),
                        rs.getString("status"),
                        done,
                        !done && deadlines.isOverdue(deadline, now),
                        null
                    )
                );
            },
            milestoneArgs.toArray()
        );

        if (actor.role() == GlobalRole.STUDENT) {
            List<Object> taskArgs = new ArrayList<>();
            taskArgs.add(actor.userId());
            taskArgs.addAll(ids);
            taskArgs.add(from);
            taskArgs.add(to);
            jdbc.query(
                "select t.id,t.project_id,t.title,t.deadline,t.status from cf_task t where t.assignee_id=? " +
                    "and t.project_id in (" +
                    in +
                    ") and t.deleted_at is null and t.deadline>=? and t.deadline<=?",
                rs -> {
                    LocalDate deadline = rs.getDate("deadline").toLocalDate();
                    long projectId = rs.getLong("project_id");
                    boolean done = "DONE".equals(rs.getString("status"));
                    events.add(
                        new CalendarEventDTO(
                            "task-" + rs.getLong("id"),
                            CalendarEventType.TASK_DEADLINE,
                            rs.getString("title"),
                            deadline,
                            true,
                            null,
                            null,
                            projectId,
                            byId.get(projectId).getTitle(),
                            rs.getString("status"),
                            done,
                            !done && deadlines.isOverdue(deadline, now),
                            null
                        )
                    );
                },
                taskArgs.toArray()
            );
        }

        Instant fromInstant = from.atStartOfDay(DeadlinePolicy.ALMATY).toInstant();
        Instant toInstant = to.plusDays(1).atStartOfDay(DeadlinePolicy.ALMATY).toInstant();
        List<Object> slotArgs = new ArrayList<>();
        String slotScope;
        if (actor.role() == GlobalRole.MENTOR) {
            slotScope = "s.mentor_id=? and s.project_id in (" + in + ")";
            slotArgs.add(actor.userId());
        } else {
            slotScope = "s.project_id in (" + in + ")";
        }
        slotArgs.addAll(ids);
        slotArgs.add(Timestamp.from(fromInstant));
        slotArgs.add(Timestamp.from(toInstant));
        jdbc.query(
            "select s.id,s.project_id,s.slot_type,s.starts_at,s.ends_at,s.location from cf_consultation_slot s " +
                "where s.status='BOOKED' and " +
                slotScope +
                " and s.starts_at>=? and s.starts_at<?",
            rs -> {
                long projectId = rs.getLong("project_id");
                Instant start = rs.getTimestamp("starts_at").toInstant();
                CalendarEventType type = "PREDEFENSE".equals(rs.getString("slot_type"))
                    ? CalendarEventType.PREDEFENSE
                    : CalendarEventType.CONSULTATION;
                String title = byId.get(projectId).getTitle();
                events.add(
                    new CalendarEventDTO(
                        "slot-" + rs.getLong("id"),
                        type,
                        title,
                        LocalDate.ofInstant(start, DeadlinePolicy.ALMATY),
                        false,
                        start,
                        rs.getTimestamp("ends_at").toInstant(),
                        projectId,
                        title,
                        "BOOKED",
                        false,
                        false,
                        rs.getString("location")
                    )
                );
            },
            slotArgs.toArray()
        );

        events.sort(
            Comparator.comparing(CalendarEventDTO::date)
                .thenComparing(e -> e.startsAt() == null ? Instant.MIN : e.startsAt())
                .thenComparing(e -> e.type().ordinal())
                .thenComparing(CalendarEventDTO::id)
        );
        return events;
    }
}
