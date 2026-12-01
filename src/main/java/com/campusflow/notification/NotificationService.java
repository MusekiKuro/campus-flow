package com.campusflow.notification;

import com.campusflow.access.Actor;
import com.campusflow.access.GlobalRoleResolver;
import com.campusflow.access.ProjectAccessPolicy;
import com.campusflow.domain.Project;
import com.campusflow.domain.enumeration.GlobalRole;
import com.campusflow.repository.ProjectRepository;
import com.campusflow.repository.UserRepository;
import com.campusflow.shared.ApiException;
import com.campusflow.shared.DeadlinePolicy;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class NotificationService {

    private static final String TARGET_CURRENT = """
    exists (
      select 1 from cf_outbox_event e
      where e.id=n.outbox_event_id and e.event_key=n.event_key and e.project_id=n.project_id and e.object_id=n.object_id
        and (
          (n.template_key='MENTOR_ASSIGNED' and e.event_type='MENTOR_ASSIGNED'
            and e.payload_json->>'detailCode'='mentor.assigned'
            and e.payload_json->>'subjectUserId'=p.mentor_id::text
            and exists (select 1 from cf_project_history h where h.id=n.object_id
              and h.project_id=n.project_id and h.event_type='MENTOR_ASSIGNED'))
          or (n.template_key='TASK_ASSIGNED' and e.event_type='TASK_ASSIGNED'
            and exists (select 1 from cf_task_history th join cf_task t on t.id=th.task_id
              where th.id=n.object_id and th.event_type='ASSIGNED' and th.new_assignee_id=t.assignee_id
                and e.payload_json->>'subjectUserId'=th.new_assignee_id::text
                and t.project_id=n.project_id and t.deleted_at is null))
          or (n.template_key='PROJECT_APPROVED' and e.event_type='PROJECT_APPROVED'
            and exists (select 1 from cf_project_history h where h.id=n.object_id
              and h.project_id=n.project_id and h.event_type='APPROVED'))
          or (n.template_key='PROJECT_REJECTED' and e.event_type='PROJECT_REJECTED'
            and exists (select 1 from cf_project_history h where h.id=n.object_id
              and h.project_id=n.project_id and h.event_type='REJECTED'))
          or (n.template_key='NEW_FEEDBACK' and e.event_type='NEW_FEEDBACK'
            and exists (select 1 from cf_mentor_feedback f where f.id=n.object_id and f.project_id=n.project_id))
          or (n.template_key='EVALUATION_RECEIVED' and e.event_type='EVALUATION_RECEIVED'
            and exists (select 1 from cf_evaluation v where v.id=n.object_id and v.project_id=n.project_id))
          or (n.template_key in ('CONSULTATION_BOOKED','CONSULTATION_CANCELLED') and e.event_type=n.template_key
            and e.event_key like ('consultation-slot:'||n.object_id||':v%')
            and e.payload_json->>'detailCode' in ('BOOKED','CANCELLED_BY_LEADER','CANCELLED_BY_MENTOR')
            and exists (select 1 from cf_consultation_slot s where s.id=n.object_id and s.mentor_id=p.mentor_id))
          or (n.template_key='DEADLINE_APPROACHING' and exists (
            select 1 from cf_outbox_event e join cf_team t on t.id=p.team_id
            where e.id=n.outbox_event_id and e.event_type='DEADLINE_APPROACHING' and e.event_key=n.event_key
              and e.object_id=n.object_id and e.project_id=n.project_id and p.id=n.project_id
              and p.deleted_at is null and t.deleted_at is null and t.closed_at is null
              and e.payload_json->>'source'='REMINDER_SCHEDULER' and e.payload_json->>'targetType'='PROJECT'
              and p.id=e.object_id and p.status<>'COMPLETED' and p.deadline::text=e.payload_json->>'deadline'
              and e.event_key=('deadline:PROJECT:'||p.id::text||':'||p.deadline::text)
              and ((n.recipient_id=p.mentor_id and cf_is_mentor(n.recipient_id)) or exists (
                select 1 from cf_team_member tm join jhi_user u on u.id=tm.user_id
                left join cf_project_member pm on pm.project_id=p.id and pm.user_id=tm.user_id and pm.left_at is null
                where tm.team_id=t.id and tm.user_id=n.recipient_id and tm.left_at is null
                  and u.activated=true and u.deleted_at is null and cf_is_student(u.id)
                  and (tm.role='LEADER' or pm.id is not null)
              ))
          ))
          or (n.template_key='DEADLINE_APPROACHING' and exists (
            select 1 from cf_outbox_event e join cf_task task on task.id=e.object_id
            join cf_team t on t.id=p.team_id
            where e.id=n.outbox_event_id and e.event_type='DEADLINE_APPROACHING' and e.event_key=n.event_key
              and e.object_id=n.object_id and e.project_id=n.project_id and p.id=n.project_id
              and task.id=n.object_id and task.project_id=p.id and task.assignee_id=n.recipient_id
              and task.deleted_at is null and task.status<>'DONE' and task.deadline::text=e.payload_json->>'deadline'
              and p.deleted_at is null and t.deleted_at is null and t.closed_at is null
              and e.payload_json->>'source'='REMINDER_SCHEDULER' and e.payload_json->>'targetType'='TASK'
              and e.event_key=('deadline:TASK:'||task.id::text||':'||task.deadline::text)
          ))
          or (n.template_key='DEADLINE_APPROACHING' and exists (
            select 1 from cf_outbox_event e join cf_milestone milestone on milestone.id=e.object_id
            join cf_team t on t.id=p.team_id
            join cf_team_member tm on tm.team_id=t.id and tm.role='LEADER' and tm.left_at is null
            where e.id=n.outbox_event_id and e.event_type='DEADLINE_APPROACHING' and e.event_key=n.event_key
              and e.object_id=n.object_id and e.project_id=n.project_id and p.id=n.project_id
              and milestone.id=n.object_id and milestone.project_id=p.id and tm.user_id=n.recipient_id
              and cf_is_student(n.recipient_id)
              and milestone.deleted_at is null and milestone.status<>'COMPLETED'
              and milestone.deadline::text=e.payload_json->>'deadline'
              and p.deleted_at is null and t.deleted_at is null and t.closed_at is null
              and e.payload_json->>'source'='REMINDER_SCHEDULER' and e.payload_json->>'targetType'='MILESTONE'
              and e.event_key=('deadline:MILESTONE:'||milestone.id::text||':'||milestone.deadline::text)
          ))
        )
    )
    """;

    private static final String ENDED_ASSIGNMENT_CURRENT = """
    n.template_key='MENTOR_ASSIGNMENT_ENDED' and exists (
      select 1 from cf_outbox_event e
      join cf_project_history h on h.id=e.object_id and h.project_id=e.project_id and h.event_type='MENTOR_ASSIGNED'
      where e.id=n.outbox_event_id and e.event_type='MENTOR_ASSIGNED' and e.event_key=n.event_key
        and e.object_id=n.object_id and e.project_id=n.project_id
        and e.payload_json->>'detailCode'='mentor.assignmentEnded'
        and e.payload_json->>'subjectUserId'=n.recipient_id::text
    )
    """;

    private static final String MEMBERSHIP_CURRENT = """
    n.project_id is null and n.template_key in ('JOIN_REQUEST','INVITATION','MEMBERSHIP_DECIDED') and exists (
      select 1 from cf_outbox_event e
      join cf_team_membership_request r on r.id=e.object_id
      join cf_team t on t.id=r.team_id
      where e.id=n.outbox_event_id and e.event_key=n.event_key and e.object_id=n.object_id and e.project_id is null
        and e.event_type=n.template_key and r.id=n.object_id and t.deleted_at is null and t.closed_at is null
        and e.payload_json->>'subjectUserId'=r.user_id::text and cf_is_student(n.recipient_id)
        and (
          (n.template_key='JOIN_REQUEST' and r.kind='JOIN_REQUEST' and r.status='PENDING' and r.version=0
            and e.payload_json->>'detailCode'='JOIN_REQUEST'
            and e.event_key=('membership-request:'||r.id||':v0:JOIN_REQUEST')
            and exists (select 1 from cf_team_member m where m.team_id=r.team_id and m.user_id=n.recipient_id
              and m.role='LEADER' and m.left_at is null))
          or (n.template_key='INVITATION' and r.kind='INVITATION' and r.status='PENDING' and r.version=0
            and e.payload_json->>'detailCode'='INVITATION'
            and e.event_key=('membership-request:'||r.id||':v0:INVITATION')
            and r.user_id=n.recipient_id)
          or (n.template_key='MEMBERSHIP_DECIDED' and r.status in ('ACCEPTED','REJECTED') and r.version>0
            and e.payload_json->>'detailCode'=r.status
            and e.event_key=('membership-request:'||r.id||':v'||r.version||':'||r.status)
            and n.recipient_id in (r.user_id,r.initiated_by_user_id))
        )
    )
    """;

    private final JdbcTemplate jdbc;
    private final ProjectAccessPolicy projectAccess;
    private final ProjectRepository projects;
    private final GlobalRoleResolver roles;
    private final UserRepository users;
    private final Clock clock;
    private final DeadlinePolicy deadlines;

    public NotificationService(
        JdbcTemplate jdbc,
        ProjectAccessPolicy projectAccess,
        ProjectRepository projects,
        GlobalRoleResolver roles,
        UserRepository users,
        Clock clock,
        DeadlinePolicy deadlines
    ) {
        this.jdbc = jdbc;
        this.projectAccess = projectAccess;
        this.projects = projects;
        this.roles = roles;
        this.users = users;
        this.clock = clock;
        this.deadlines = deadlines;
    }

    /** Rechecks the same live access scope used by notification listing before a queued email is sent. */
    @Transactional(readOnly = true, propagation = Propagation.REQUIRES_NEW, isolation = Isolation.READ_COMMITTED)
    public boolean isCurrentlyVisible(long notificationId, long recipientId) {
        var recipient = users.findOneWithAuthoritiesById(recipientId).orElse(null);
        if (recipient == null || !recipient.isActivated() || recipient.getDeletedAt() != null) return false;

        GlobalRole role;
        try {
            role = roles.fromAuthorities(recipient.getAuthorities());
        } catch (ApiException invalidRole) {
            return false;
        }
        Actor actor = new Actor(recipientId, role, java.util.UUID.randomUUID());
        Set<Long> visibleProjectIds = visibleProjectIds(actor);
        Scope scope = scope(actor, visibleProjectIds);
        String sql =
            "select n.template_key,(select e.payload_json->>'deadline' from cf_outbox_event e " +
            "where e.id=n.outbox_event_id) as reminder_deadline " +
            "from cf_notification n left join cf_project p on p.id=n.project_id " +
            "where n.id=? and n.recipient_id=? and " +
            scope.sql() +
            " and exists (select 1 from cf_notification_delivery d " +
            "where d.notification_id=n.id and d.channel='IN_APP' and d.status='CONFIRMED')";
        List<Object> arguments = new ArrayList<>();
        arguments.add(notificationId);
        arguments.add(recipientId);
        arguments.addAll(scope.arguments());
        List<Boolean> eligible = jdbc.query(
            sql,
            (rs, row) -> withinReminderDeadline(rs.getString("template_key"), rs.getString("reminder_deadline")),
            arguments.toArray()
        );
        return !eligible.isEmpty() && eligible.get(0);
    }

    private boolean withinReminderDeadline(String templateKey, String snapshotDeadline) {
        if (!NotificationType.DEADLINE_APPROACHING.name().equals(templateKey)) return true;
        try {
            // Check application time after the live-state query, never the outbox creation/claim time.
            return !deadlines.isOverdue(LocalDate.parse(snapshotDeadline), clock.instant());
        } catch (DateTimeParseException | NullPointerException invalidDeadline) {
            return false;
        }
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public PageNotificationDTO list(Actor actor, int page, int size, boolean unreadOnly) {
        roles.requireCurrent(actor);
        Set<Long> visibleProjectIds = visibleProjectIds(actor);
        Scope scope = scope(actor, visibleProjectIds);
        String where =
            "n.recipient_id=? and " +
            scope.sql() +
            " and exists (select 1 from cf_notification_delivery d " +
            "where d.notification_id=n.id and d.channel='IN_APP' and d.status='CONFIRMED')" +
            (unreadOnly ? " and n.read_at is null" : "");
        List<Object> arguments = new ArrayList<>();
        arguments.add(actor.userId());
        arguments.addAll(scope.arguments());
        Long total = jdbc.queryForObject(
            "select count(*) from cf_notification n left join cf_project p on p.id=n.project_id where " + where,
            Long.class,
            arguments.toArray()
        );
        long count = total == null ? 0 : total;
        String select =
            "select n.id,n.template_key,n.project_id,n.object_id,n.created_at,n.read_at,n.version,u.lang_key," +
            "case when n.template_key='TASK_ASSIGNED' then th.task_id " +
            "when n.template_key in ('JOIN_REQUEST','INVITATION','MEMBERSHIP_DECIDED','DEADLINE_APPROACHING') then n.object_id " +
            "else n.project_id end as target_id," +
            "case when n.template_key='TASK_ASSIGNED' then 'TASK' " +
            "when n.template_key in ('JOIN_REQUEST','INVITATION','MEMBERSHIP_DECIDED') then 'MEMBERSHIP_REQUEST' " +
            "when n.template_key='DEADLINE_APPROACHING' then " +
            "(select e.payload_json->>'targetType' from cf_outbox_event e where e.id=n.outbox_event_id) " +
            "else 'PROJECT' end as target_type," +
            "case when n.template_key='MEMBERSHIP_DECIDED' then " +
            "(select e.payload_json->>'detailCode' from cf_outbox_event e where e.id=n.outbox_event_id) " +
            "else ph.reason end as notification_reason " +
            "from cf_notification n left join cf_project p on p.id=n.project_id " +
            "join jhi_user u on u.id=n.recipient_id and u.activated=true and u.deleted_at is null " +
            "left join cf_task_history th on n.template_key='TASK_ASSIGNED' and th.id=n.object_id " +
            "left join cf_project_history ph on n.template_key='PROJECT_REJECTED' and ph.id=n.object_id and ph.project_id=n.project_id " +
            "where " +
            where +
            " order by n.created_at desc,n.id desc limit ? offset ?";
        List<Object> pageArguments = new ArrayList<>(arguments);
        pageArguments.add(size);
        pageArguments.add((long) page * size);
        List<NotificationDTO> content = jdbc.query(
            select,
            (rs, row) ->
                toDto(
                    rs.getLong("id"),
                    rs.getString("template_key"),
                    rs.getLong("target_id"),
                    rs.getString("target_type"),
                    rs.getTimestamp("created_at").toInstant(),
                    timestamp(rs.getTimestamp("read_at")),
                    rs.getLong("version"),
                    rs.getString("lang_key"),
                    rs.getString("notification_reason")
                ),
            pageArguments.toArray()
        );
        int totalPages = count == 0 ? 0 : Math.toIntExact((count + size - 1) / size);
        return new PageNotificationDTO(content, page, size, count, totalPages);
    }

    @Transactional(isolation = Isolation.REPEATABLE_READ)
    public NotificationDTO markRead(Actor actor, long notificationId, long expectedVersion) {
        roles.requireCurrent(actor);
        Set<Long> visibleProjectIds = visibleProjectIds(actor);
        Scope scope = scope(actor, visibleProjectIds);
        String where =
            "n.id=? and n.recipient_id=? and " +
            scope.sql() +
            " and exists (select 1 from cf_notification_delivery d " +
            "where d.notification_id=n.id and d.channel='IN_APP' and d.status='CONFIRMED')";
        List<Object> arguments = new ArrayList<>();
        arguments.add(notificationId);
        arguments.add(actor.userId());
        arguments.addAll(scope.arguments());
        List<NotificationRow> rows = jdbc.query(
            "select n.id,n.template_key,n.project_id,n.object_id,n.created_at,n.read_at,n.version,u.lang_key," +
                "case when n.template_key='TASK_ASSIGNED' then th.task_id " +
                "when n.template_key in ('JOIN_REQUEST','INVITATION','MEMBERSHIP_DECIDED','DEADLINE_APPROACHING') then n.object_id " +
                "else n.project_id end as target_id," +
                "case when n.template_key='TASK_ASSIGNED' then 'TASK' " +
                "when n.template_key in ('JOIN_REQUEST','INVITATION','MEMBERSHIP_DECIDED') then 'MEMBERSHIP_REQUEST' " +
                "when n.template_key='DEADLINE_APPROACHING' then " +
                "(select e.payload_json->>'targetType' from cf_outbox_event e where e.id=n.outbox_event_id) " +
                "else 'PROJECT' end as target_type," +
                "case when n.template_key='MEMBERSHIP_DECIDED' then " +
                "(select e.payload_json->>'detailCode' from cf_outbox_event e where e.id=n.outbox_event_id) " +
                "else ph.reason end as notification_reason " +
                "from cf_notification n left join cf_project p on p.id=n.project_id " +
                "join jhi_user u on u.id=n.recipient_id and u.activated=true and u.deleted_at is null " +
                "left join cf_task_history th on n.template_key='TASK_ASSIGNED' and th.id=n.object_id " +
                "left join cf_project_history ph on n.template_key='PROJECT_REJECTED' and ph.id=n.object_id and ph.project_id=n.project_id " +
                "where " +
                where +
                " for update of n",
            (rs, row) ->
                new NotificationRow(
                    rs.getLong("id"),
                    rs.getString("template_key"),
                    rs.getLong("target_id"),
                    rs.getString("target_type"),
                    rs.getTimestamp("created_at").toInstant(),
                    timestamp(rs.getTimestamp("read_at")),
                    rs.getLong("version"),
                    rs.getString("lang_key"),
                    rs.getString("notification_reason")
                ),
            arguments.toArray()
        );
        if (rows.isEmpty()) throw ApiException.notFound();
        NotificationRow notification = rows.get(0);
        if (notification.version() != expectedVersion) throw ApiException.conflict("state.conflict");
        if (notification.readAt() == null) {
            List<ReadUpdate> updates = jdbc.query(
                "update cf_notification set read_at=now(),version=version+1,updated_at=now()," +
                    "updated_by_user_id=? where id=? and recipient_id=? and version=? returning read_at,version",
                (rs, row) -> new ReadUpdate(rs.getTimestamp("read_at").toInstant(), rs.getLong("version")),
                actor.userId(),
                notificationId,
                actor.userId(),
                expectedVersion
            );
            if (updates.isEmpty()) throw ApiException.conflict("state.conflict");
            ReadUpdate update = updates.get(0);
            notification = notification.withRead(update.readAt(), update.version());
        }
        return toDto(
            notification.id(),
            notification.type(),
            notification.targetId(),
            notification.targetType(),
            notification.createdAt(),
            notification.readAt(),
            notification.version(),
            notification.locale(),
            notification.reason()
        );
    }

    private Set<Long> visibleProjectIds(Actor actor) {
        return projects.findAll(projectAccess.visibleProjects(actor)).stream().map(Project::getId).collect(Collectors.toUnmodifiableSet());
    }

    private Scope scope(Actor actor, Set<Long> visibleProjectIds) {
        List<Object> arguments = new ArrayList<>();
        String projectScope;
        if (visibleProjectIds.isEmpty()) {
            projectScope = "false";
        } else {
            projectScope = "n.project_id in (" + String.join(",", java.util.Collections.nCopies(visibleProjectIds.size(), "?")) + ")";
            arguments.addAll(visibleProjectIds);
        }
        String ended = actor.role() == GlobalRole.MENTOR ? ENDED_ASSIGNMENT_CURRENT : "false";
        String membership = actor.role() == GlobalRole.STUDENT ? MEMBERSHIP_CURRENT : "false";
        return new Scope(
            "((n.template_key<>'MENTOR_ASSIGNMENT_ENDED' and " +
                projectScope +
                " and (" +
                TARGET_CURRENT +
                ")) " +
                "or (" +
                ended +
                ") or (" +
                membership +
                "))",
            arguments
        );
    }

    private static NotificationDTO toDto(
        long id,
        String typeName,
        long targetId,
        String targetType,
        Instant createdAt,
        Instant readAt,
        long version,
        String locale,
        String reason
    ) {
        NotificationType type = NotificationType.valueOf(typeName);
        String currentLocale = NotificationText.locale(locale);
        return new NotificationDTO(
            id,
            type,
            NotificationText.title(type, currentLocale),
            NotificationText.body(type, currentLocale, reason),
            targetType,
            targetId,
            createdAt,
            readAt,
            version
        );
    }

    private static Instant timestamp(Timestamp value) {
        return value == null ? null : value.toInstant();
    }

    private record Scope(String sql, List<Object> arguments) {}

    private record ReadUpdate(Instant readAt, long version) {}

    private record NotificationRow(
        long id,
        String type,
        long targetId,
        String targetType,
        Instant createdAt,
        Instant readAt,
        long version,
        String locale,
        String reason
    ) {
        NotificationRow withRead(Instant value, long newVersion) {
            return new NotificationRow(id, type, targetId, targetType, createdAt, value, newVersion, locale, reason);
        }
    }
}
