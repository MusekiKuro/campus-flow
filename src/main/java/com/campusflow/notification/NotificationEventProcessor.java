package com.campusflow.notification;

import com.campusflow.access.Actor;
import com.campusflow.access.GlobalRoleResolver;
import com.campusflow.access.ProjectAccessPolicy;
import com.campusflow.domain.User;
import com.campusflow.domain.enumeration.DeliveryStatus;
import com.campusflow.domain.enumeration.GlobalRole;
import com.campusflow.domain.enumeration.NotificationChannel;
import com.campusflow.repository.UserRepository;
import com.campusflow.shared.ApiException;
import com.campusflow.shared.DeadlinePolicy;
import java.sql.Date;
import java.time.Clock;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class NotificationEventProcessor {

    private final JdbcTemplate jdbc;
    private final ProjectAccessPolicy projectAccess;
    private final GlobalRoleResolver roles;
    private final UserRepository users;
    private final NotificationFactory notificationFactory;
    private final Clock clock;
    private final DeadlinePolicy deadlines;

    public NotificationEventProcessor(
        JdbcTemplate jdbc,
        ProjectAccessPolicy projectAccess,
        GlobalRoleResolver roles,
        UserRepository users,
        NotificationFactory notificationFactory,
        Clock clock,
        DeadlinePolicy deadlines
    ) {
        this.jdbc = jdbc;
        this.projectAccess = projectAccess;
        this.roles = roles;
        this.users = users;
        this.notificationFactory = notificationFactory;
        this.clock = clock;
        this.deadlines = deadlines;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean processOne(long outboxId) {
        List<OutboxRow> rows = jdbc.query(
            "select id,event_id::text,event_key,event_type,object_id,project_id, " +
                "payload_json->>'subjectUserId' as subject_user_id,payload_json->>'detailCode' as detail_code, " +
                "payload_json->>'source' as event_source,payload_json->>'targetType' as target_type," +
                "payload_json->>'deadline' as deadline," +
                "(payload_json-ARRAY['source','targetType','deadline']::text[])='{}'::jsonb as exact_deadline_payload, " +
                "created_by_user_id,updated_by_user_id " +
                "from cf_outbox_event where id=? and published_at is null and available_at<=now() for update skip locked",
            (rs, row) ->
                new OutboxRow(
                    rs.getLong("id"),
                    rs.getString("event_id"),
                    rs.getString("event_key"),
                    rs.getString("event_type"),
                    rs.getLong("object_id"),
                    rs.getObject("project_id", Long.class),
                    parseId(rs.getString("subject_user_id")),
                    rs.getString("detail_code"),
                    rs.getString("event_source"),
                    rs.getString("target_type"),
                    rs.getString("deadline"),
                    rs.getBoolean("exact_deadline_payload"),
                    rs.getObject("created_by_user_id", Long.class),
                    rs.getObject("updated_by_user_id", Long.class)
                ),
            outboxId
        );
        if (rows.isEmpty()) return false;

        OutboxRow event = rows.get(0);
        NotificationType type = notificationType(event);
        if (isMembershipType(type)) {
            processMembershipEvent(event, type);
            markPublished(outboxId);
            return true;
        }
        long projectId = requireProject(event);
        lockNotificationParents(projectId);
        DeadlineSnapshot reminder = type == NotificationType.DEADLINE_APPROACHING ? deadlineSnapshot(event, projectId) : null;
        if (reminder != null && deadlines.isOverdue(reminder.deadline(), clock.instant())) {
            markPublished(outboxId);
            return true;
        }
        Set<Long> recipients = recipients(event, type, projectId);
        boolean endedAssignment = type == NotificationType.MENTOR_ASSIGNMENT_ENDED;
        for (Long recipientId : recipients) {
            User recipient = activeUser(recipientId);
            if (recipient == null) continue;
            if (endedAssignment) {
                if (currentRole(recipient) != GlobalRole.MENTOR) continue;
            } else if (!canReadProject(recipient, projectId)) {
                continue;
            }
            // The clock can cross midnight while recipients or their access are being resolved.
            if (reminder != null && deadlines.isOverdue(reminder.deadline(), clock.instant())) break;
            insertNotification(event, type, projectId, recipient, locale(recipient.getLangKey()));
        }
        markPublished(outboxId);
        return true;
    }

    /** Parent FK rows must precede user reads/inserts, matching the project writer order Team → Project → Users. */
    private void lockNotificationParents(long projectId) {
        Long teamId = jdbc.query("select team_id from cf_project where id=?", rs -> rs.next() ? rs.getLong(1) : null, projectId);
        if (teamId == null) throw new IllegalStateException("Notification project no longer exists");

        // Keep this as two statements to make the lock order explicit. Do not filter closed/deleted parents here:
        // event-specific checks below decide eligibility, including archived MENTOR_ASSIGNMENT_ENDED events.
        Integer teamFound = jdbc.query("select id from cf_team where id=? for key share", rs -> rs.next() ? 1 : 0, teamId);
        if (teamFound == 0) throw new IllegalStateException("Notification project team no longer exists");

        Integer projectFound = jdbc.query(
            "select id from cf_project where id=? and team_id=? for key share",
            rs -> rs.next() ? 1 : 0,
            projectId,
            teamId
        );
        if (projectFound == 0) throw new IllegalStateException("Notification project changed teams while locking parents");
    }

    private void processMembershipEvent(OutboxRow event, NotificationType type) {
        if (event.projectId() != null) throw new IllegalStateException("Membership event unexpectedly references a project");
        MembershipRequest request = membershipRequest(event, type);
        if (request == null) return;
        for (Long recipientId : membershipRecipients(type, request)) {
            User recipient = activeUser(recipientId);
            if (recipient == null || !isCurrentStudent(recipient)) continue;
            insertNotification(event, type, null, recipient, locale(recipient.getLangKey()));
        }
    }

    private MembershipRequest membershipRequest(OutboxRow event, NotificationType type) {
        List<MembershipRequest> rows = jdbc.query(
            "select r.team_id,r.user_id,r.initiated_by_user_id,r.kind,r.status,r.version " +
                "from cf_team_membership_request r join cf_team t on t.id=r.team_id " +
                "where r.id=? and t.deleted_at is null and t.closed_at is null for share of t",
            (rs, row) ->
                new MembershipRequest(
                    rs.getLong("team_id"),
                    rs.getLong("user_id"),
                    rs.getLong("initiated_by_user_id"),
                    rs.getString("kind"),
                    rs.getString("status"),
                    rs.getLong("version")
                ),
            event.objectId()
        );
        if (rows.isEmpty()) return null;
        MembershipRequest request = rows.get(0);
        boolean validIdentity = switch (type) {
            case JOIN_REQUEST -> "JOIN_REQUEST".equals(event.eventType()) &&
                "JOIN_REQUEST".equals(request.kind()) &&
                "JOIN_REQUEST".equals(event.detailCode());
            case INVITATION -> "INVITATION".equals(event.eventType()) &&
                "INVITATION".equals(request.kind()) &&
                "INVITATION".equals(event.detailCode());
            case MEMBERSHIP_DECIDED -> "MEMBERSHIP_DECIDED".equals(event.eventType()) &&
                ("ACCEPTED".equals(event.detailCode()) || "REJECTED".equals(event.detailCode()));
            default -> false;
        };
        String expectedKey =
            "membership-request:" +
            event.objectId() +
            ":v" +
            (type == NotificationType.MEMBERSHIP_DECIDED ? request.version() + ":" + event.detailCode() : "0:" + request.kind());
        if (!validIdentity || !request.userIdEquals(event.subjectUserId()) || !expectedKey.equals(event.eventKey())) {
            throw new IllegalStateException("Membership notification event does not match its committed request transition");
        }
        if (type != NotificationType.MEMBERSHIP_DECIDED && (!"PENDING".equals(request.status()) || request.version() != 0)) return null;
        if (
            type == NotificationType.MEMBERSHIP_DECIDED && (request.version() <= 0 || !request.status().equals(event.detailCode()))
        ) return null;
        return request;
    }

    private Set<Long> membershipRecipients(NotificationType type, MembershipRequest request) {
        Set<Long> recipients = new TreeSet<>();
        switch (type) {
            case JOIN_REQUEST -> {
                List<Long> leaders = jdbc.queryForList(
                    "select user_id from cf_team_member where team_id=? " + "and role='LEADER' and left_at is null",
                    Long.class,
                    request.teamId()
                );
                recipients.addAll(leaders);
            }
            case INVITATION -> recipients.add(request.userId());
            case MEMBERSHIP_DECIDED -> {
                recipients.add(request.initiatorId());
                recipients.add(request.userId());
            }
            default -> throw new IllegalArgumentException("Not a membership notification type");
        }
        return new LinkedHashSet<>(recipients);
    }

    private boolean isCurrentStudent(User recipient) {
        return currentRole(recipient) == GlobalRole.STUDENT && exists("select cf_is_student(?)", recipient.getId());
    }

    private static boolean isMembershipType(NotificationType type) {
        return type == NotificationType.JOIN_REQUEST || type == NotificationType.INVITATION || type == NotificationType.MEMBERSHIP_DECIDED;
    }

    private void markPublished(long outboxId) {
        jdbc.update("update cf_outbox_event set published_at=now(),updated_at=now() where id=? and published_at is null", outboxId);
    }

    private Set<Long> recipients(OutboxRow event, NotificationType type, long projectId) {
        Set<Long> recipients = new TreeSet<>();
        switch (type) {
            case MENTOR_ASSIGNMENT_ENDED -> {
                if (!hasProjectHistory(event, "MENTOR_ASSIGNED")) return Set.of();
                recipients.add(event.subjectUserId());
            }
            case MENTOR_ASSIGNED -> {
                if (!hasProjectHistory(event, "MENTOR_ASSIGNED")) return Set.of();
                List<Long> currentMentors = jdbc.query(
                    "select mentor_id from cf_project where id=? and deleted_at is null",
                    (rs, row) -> rs.getObject(1, Long.class),
                    projectId
                );
                Long currentMentor = currentMentors.isEmpty() ? null : currentMentors.get(0);
                if (currentMentor != null && currentMentor.equals(event.subjectUserId())) {
                    recipients.add(currentMentor);
                    recipients.addAll(projectAccess.effectiveParticipantIds(projectId));
                }
            }
            case TASK_ASSIGNED -> {
                List<Long> assignees = jdbc.query(
                    "select h.new_assignee_id from cf_task_history h " +
                        "join cf_task t on t.id=h.task_id where h.id=? and h.event_type='ASSIGNED' and h.new_assignee_id=? " +
                        "and t.project_id=? and t.deleted_at is null and t.assignee_id=h.new_assignee_id",
                    (rs, row) -> rs.getLong(1),
                    event.objectId(),
                    event.subjectUserId(),
                    projectId
                );
                recipients.addAll(assignees);
            }
            case PROJECT_APPROVED, PROJECT_REJECTED -> {
                if (!hasProjectHistory(event, type == NotificationType.PROJECT_APPROVED ? "APPROVED" : "REJECTED")) return Set.of();
                recipients.addAll(projectAccess.effectiveParticipantIds(projectId));
            }
            case NEW_FEEDBACK -> {
                if (!exists("select exists(select 1 from cf_mentor_feedback where id=? and project_id=?)", event.objectId(), projectId)) {
                    return Set.of();
                }
                recipients.addAll(projectAccess.effectiveParticipantIds(projectId));
            }
            case EVALUATION_RECEIVED -> {
                if (!exists("select exists(select 1 from cf_evaluation where id=? and project_id=?)", event.objectId(), projectId)) {
                    return Set.of();
                }
                recipients.addAll(projectAccess.effectiveParticipantIds(projectId));
            }
            case DEADLINE_APPROACHING -> recipients.addAll(deadlineRecipients(event, projectId));
            case CONSULTATION_BOOKED, CONSULTATION_CANCELLED -> recipients.addAll(consultationRecipients(event, type, projectId));
            default -> throw new IllegalStateException("Unsupported notification type for project recipients");
        }
        return new LinkedHashSet<>(recipients);
    }

    /**
     * Slot events: a booking or a leader's cancellation notifies the project's mentor; a mentor's cancellation of a
     * booked slot notifies the project's current participants. The slot must belong to the project's current mentor.
     */
    private Set<Long> consultationRecipients(OutboxRow event, NotificationType type, long projectId) {
        String detail = event.detailCode();
        boolean valid =
            type == NotificationType.CONSULTATION_BOOKED
                ? "BOOKED".equals(detail)
                : "CANCELLED_BY_LEADER".equals(detail) || "CANCELLED_BY_MENTOR".equals(detail);
        if (
            !valid ||
            !event.eventKey().startsWith("consultation-slot:" + event.objectId() + ":v") ||
            !event.eventKey().endsWith(":" + detail)
        ) {
            throw new IllegalStateException("Consultation notification event does not match its committed slot transition");
        }
        List<Long> mentors = jdbc.query(
            "select p.mentor_id from cf_project p join cf_consultation_slot s on s.mentor_id=p.mentor_id " +
                "where p.id=? and s.id=? and p.deleted_at is null and p.mentor_id is not null",
            (rs, row) -> rs.getLong(1),
            projectId,
            event.objectId()
        );
        if (mentors.isEmpty()) return Set.of();
        Set<Long> recipients = new TreeSet<>();
        if ("CANCELLED_BY_MENTOR".equals(detail)) {
            recipients.addAll(projectAccess.effectiveParticipantIds(projectId));
        } else {
            recipients.add(mentors.get(0));
        }
        return recipients;
    }

    private Set<Long> deadlineRecipients(OutboxRow event, long projectId) {
        DeadlineSnapshot snapshot = deadlineSnapshot(event, projectId);
        Date deadline = Date.valueOf(snapshot.deadline());
        return switch (snapshot.targetType()) {
            case "PROJECT" -> {
                if (
                    !exists(
                        "select exists(select 1 from cf_project p join cf_team t on t.id=p.team_id " +
                            "where p.id=? and p.deleted_at is null and p.status<>'COMPLETED' and p.deadline=? " +
                            "and t.deleted_at is null and t.closed_at is null)",
                        projectId,
                        deadline
                    )
                ) {
                    yield Set.of();
                }
                Set<Long> projectRecipients = new TreeSet<>(projectAccess.effectiveParticipantIds(projectId));
                List<Long> mentors = jdbc.query(
                    "select p.mentor_id from cf_project p join cf_team t on t.id=p.team_id " +
                        "where p.id=? and p.deleted_at is null and p.deadline=? and t.deleted_at is null and t.closed_at is null " +
                        "and p.mentor_id is not null",
                    (rs, row) -> rs.getLong(1),
                    projectId,
                    deadline
                );
                projectRecipients.addAll(mentors);
                yield projectRecipients;
            }
            case "TASK" -> new TreeSet<>(
                jdbc.query(
                    "select task.assignee_id from cf_task task " +
                        "join cf_project p on p.id=task.project_id join cf_team t on t.id=p.team_id " +
                        "where task.id=? and task.project_id=? and task.deleted_at is null and task.status<>'DONE' " +
                        "and task.deadline=? and p.deleted_at is null and t.deleted_at is null and t.closed_at is null",
                    (rs, row) -> rs.getLong(1),
                    event.objectId(),
                    projectId,
                    deadline
                )
            );
            case "MILESTONE" -> new TreeSet<>(
                jdbc.query(
                    "select tm.user_id from cf_milestone milestone " +
                        "join cf_project p on p.id=milestone.project_id join cf_team t on t.id=p.team_id " +
                        "join cf_team_member tm on tm.team_id=t.id and tm.role='LEADER' and tm.left_at is null " +
                        "where milestone.id=? and milestone.project_id=? and milestone.deleted_at is null " +
                        "and milestone.status<>'COMPLETED' and milestone.deadline=? and p.deleted_at is null " +
                        "and t.deleted_at is null and t.closed_at is null and cf_is_student(tm.user_id)",
                    (rs, row) -> rs.getLong(1),
                    event.objectId(),
                    projectId,
                    deadline
                )
            );
            default -> throw new IllegalStateException("Unsupported deadline target type");
        };
    }

    private static DeadlineSnapshot deadlineSnapshot(OutboxRow event, long projectId) {
        if (!"REMINDER_SCHEDULER".equals(event.eventSource())) {
            throw new IllegalStateException("Deadline notification is not from the reminder scheduler");
        }
        if (
            event.subjectUserId() != null ||
            event.detailCode() != null ||
            !event.exactDeadlinePayload() ||
            event.createdByUserId() != null ||
            event.updatedByUserId() != null
        ) {
            throw new IllegalStateException("System deadline notification must not contain actor data");
        }
        String targetType = event.targetType();
        if (!"PROJECT".equals(targetType) && !"TASK".equals(targetType) && !"MILESTONE".equals(targetType)) {
            throw new IllegalStateException("Unsupported deadline notification target");
        }
        LocalDate deadline;
        try {
            deadline = LocalDate.parse(event.deadline());
        } catch (DateTimeParseException | NullPointerException invalidDate) {
            throw new IllegalStateException("Deadline notification has an invalid date snapshot", invalidDate);
        }
        String expectedKey = "deadline:" + targetType + ":" + event.objectId() + ":" + deadline;
        if (!expectedKey.equals(event.eventKey()) || ("PROJECT".equals(targetType) && event.objectId() != projectId)) {
            throw new IllegalStateException("Deadline notification key and payload do not match");
        }
        return new DeadlineSnapshot(targetType, deadline);
    }

    private void insertNotification(OutboxRow event, NotificationType type, Long projectId, User recipient, String locale) {
        DeliveryRequest request = new DeliveryRequest(
            event.id(),
            event.eventId(),
            event.eventKey(),
            type.name(),
            projectId,
            event.objectId(),
            recipient.getId(),
            locale
        );
        DeliveryResult result = notificationFactory.forChannel(NotificationChannel.IN_APP).deliver(request);
        if (result.channel() != NotificationChannel.IN_APP || result.status() != DeliveryStatus.CONFIRMED) {
            throw new IllegalStateException("In-app strategy did not confirm notification delivery");
        }
        DeliveryResult email = notificationFactory.forChannel(NotificationChannel.EMAIL).deliver(request);
        if (email.channel() != NotificationChannel.EMAIL) {
            throw new IllegalStateException("Email strategy did not queue an email delivery");
        }
    }

    private boolean canReadProject(User recipient, long projectId) {
        try {
            GlobalRole role = currentRole(recipient);
            if (role == null) return false;
            projectAccess.requireRead(new Actor(recipient.getId(), role, UUID.randomUUID()), projectId);
            return true;
        } catch (ApiException hidden) {
            return false;
        }
    }

    private GlobalRole currentRole(User recipient) {
        try {
            return roles.fromAuthorities(recipient.getAuthorities());
        } catch (ApiException invalid) {
            return null;
        }
    }

    private User activeUser(long userId) {
        return users
            .findOneWithAuthoritiesById(userId)
            .filter(user -> user.isActivated() && user.getDeletedAt() == null)
            .orElse(null);
    }

    private boolean hasProjectHistory(OutboxRow event, String historyType) {
        return exists(
            "select exists(select 1 from cf_project_history where id=? and project_id=? and event_type=?)",
            event.objectId(),
            event.projectId(),
            historyType
        );
    }

    private boolean exists(String sql, Object... arguments) {
        return Boolean.TRUE.equals(jdbc.queryForObject(sql, Boolean.class, arguments));
    }

    private static NotificationType notificationType(OutboxRow event) {
        if ("MENTOR_ASSIGNED".equals(event.eventType()) && "mentor.assignmentEnded".equals(event.detailCode())) {
            if (event.subjectUserId() == null) throw new IllegalStateException("Ended mentor event has no subject");
            return NotificationType.MENTOR_ASSIGNMENT_ENDED;
        }
        if ("MENTOR_ASSIGNED".equals(event.eventType()) && "mentor.assigned".equals(event.detailCode())) {
            if (event.subjectUserId() == null) throw new IllegalStateException("Mentor assignment event has no subject");
            return NotificationType.MENTOR_ASSIGNED;
        }
        if ("MENTOR_ASSIGNED".equals(event.eventType())) throw new IllegalStateException("Unknown mentor assignment detail");
        try {
            return NotificationType.valueOf(event.eventType());
        } catch (IllegalArgumentException exception) {
            throw new IllegalStateException("Unsupported committed notification event type", exception);
        }
    }

    private static long requireProject(OutboxRow event) {
        if (event.projectId() == null || event.projectId() <= 0) throw new IllegalStateException("Notification event has no project");
        return event.projectId();
    }

    private static Long parseId(String value) {
        return value == null ? null : Long.valueOf(value);
    }

    private static String locale(String value) {
        return NotificationText.locale(value);
    }

    private record OutboxRow(
        long id,
        String eventId,
        String eventKey,
        String eventType,
        long objectId,
        Long projectId,
        Long subjectUserId,
        String detailCode,
        String eventSource,
        String targetType,
        String deadline,
        boolean exactDeadlinePayload,
        Long createdByUserId,
        Long updatedByUserId
    ) {}

    private record DeadlineSnapshot(String targetType, LocalDate deadline) {}

    private record MembershipRequest(long teamId, long userId, long initiatorId, String kind, String status, long version) {
        boolean userIdEquals(Long value) {
            return value != null && value == userId;
        }
    }
}
