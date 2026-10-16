package com.campusflow.notification;

import static org.assertj.core.api.Assertions.assertThat;

import com.campusflow.shared.DeadlinePolicy;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.JsonNode;

class NotificationDeadlineIT extends NotificationTestSupport {

    private static final String EVENT_TYPE = "DEADLINE_APPROACHING";
    private static final LocalDate REMINDER_DATE = LocalDate.now(DeadlinePolicy.ALMATY);

    @Autowired NotificationService notifications;

    @Test
    void committedSystemDeadlineEventsUseTypedCurrentRecipientsAndBothDeliveryChannels() throws Exception {
        Fixture f = fixture("IN_PROGRESS");
        LocalDate deadline = REMINDER_DATE;
        tx.executeWithoutResult(s -> jdbc.update("update cf_project set deadline=?,version=version+1 where id=?",
            deadline, f.projectId()));
        long taskId = insertTask(f, f.member(), deadline, "TODO", false);
        long milestoneId = insertMilestone(f, deadline, "NOT_STARTED", false);
        setLocale(f.leader().id(), "kk");
        setLocale(f.member().id(), "ru");
        setLocale(f.mentor().id(), "en");

        EventRef project = insertReminder("PROJECT", f.projectId(), f.projectId(), deadline);
        EventRef task = insertReminder("TASK", taskId, f.projectId(), deadline);
        EventRef milestone = insertReminder("MILESTONE", milestoneId, f.projectId(), deadline);

        pollWorker();

        for (EventRef event : List.of(project, task, milestone)) {
            assertThat(jdbc.queryForObject("select published_at is not null from cf_outbox_event where id=?",
                Boolean.class, event.outboxId())).as("committed deadline event %s is consumed", event.key()).isTrue();
            assertThat(jdbc.queryForObject("select created_by_user_id is null and updated_by_user_id is null " +
                "from cf_outbox_event where id=?", Boolean.class, event.outboxId()))
                .as("system reminders do not invent an actor").isTrue();
        }

        List<ExpectedRecipient> expected = List.of(
            new ExpectedRecipient(project, f.leader(), "PROJECT", f.projectId(), "kk"),
            new ExpectedRecipient(project, f.member(), "PROJECT", f.projectId(), "ru"),
            new ExpectedRecipient(project, f.mentor(), "PROJECT", f.projectId(), "en"),
            new ExpectedRecipient(task, f.member(), "TASK", taskId, "ru"),
            new ExpectedRecipient(milestone, f.leader(), "MILESTONE", milestoneId, "kk")
        );
        assertThat(jdbc.queryForObject("select count(*) from cf_notification where template_key=? and event_key in (?,?,?)",
            Integer.class, EVENT_TYPE, project.key(), task.key(), milestone.key())).isEqualTo(expected.size());

        for (ExpectedRecipient recipient : expected) {
            long notificationId = notificationId(recipient.event().key(), recipient.recipient().id());
            assertThat(jdbc.queryForObject("select object_id from cf_notification where id=?", Long.class, notificationId))
                .isEqualTo(recipient.event().targetId());
            assertThat(jdbc.queryForObject("select string_agg(d.channel||':'||d.status,',' order by d.channel) " +
                "from cf_notification_delivery d where d.notification_id=?", String.class, notificationId))
                .isEqualTo("EMAIL:PENDING,IN_APP:CONFIRMED");
            assertThat(notifications.isCurrentlyVisible(notificationId, recipient.recipient().id())).isTrue();

            JsonNode notice = noticeInList(recipient.recipient(), notificationId);
            assertThat(notice.path("type").asText()).isEqualTo(EVENT_TYPE);
            assertThat(notice.path("targetType").asText()).isEqualTo(recipient.targetType());
            assertThat(notice.path("targetId").asLong()).isEqualTo(recipient.targetId());
            assertThat(notice.path("body").asText().toLowerCase(Locale.ROOT))
                .contains(localeDeadlineWord(recipient.locale()))
                .doesNotContain("cf12 project", "confidential task", "private task description",
                    "confidential milestone", "private project description", recipient.event().key());

            JsonNode envelope = emailEnvelope(notificationId);
            assertThat(envelope.path("locale").asText()).isEqualTo(recipient.locale());
            assertThat(envelope.toString()).doesNotContain("CF12 project", "Confidential task", "Private task description",
                "Confidential milestone", "Private project description", recipient.event().key());
            var read = read(recipient.recipient(), notificationId, notice.path("version").asLong());
            assertThat(read.getResponse().getStatus()).isEqualTo(200);
            assertThat(body(read).path("targetType").asText()).isEqualTo(recipient.targetType());
            assertThat(body(read).path("targetId").asLong()).isEqualTo(recipient.targetId());
        }

        assertNoNotice(project, f.unselected());
        assertNoNotice(project, f.outsider());
        assertNoNotice(task, f.leader());
        assertNoNotice(task, f.mentor());
        assertNoNotice(milestone, f.member());
        assertNoNotice(milestone, f.mentor());

        long memberProjectNotice = notificationId(project.key(), f.member().id());
        long memberTaskNotice = notificationId(task.key(), f.member().id());
        long oldLeaderProjectNotice = notificationId(project.key(), f.leader().id());
        long oldLeaderMilestoneNotice = notificationId(milestone.key(), f.leader().id());
        long taskVersion = jdbc.queryForObject("select version from cf_task where id=?", Long.class, taskId);
        var reassignment = mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                .put("/api/tasks/{taskId}/assignee", taskId)
            .header("Authorization", f.leader().bearer()).contentType(org.springframework.http.MediaType.APPLICATION_JSON)
            .content(json.writeValueAsBytes(Map.of("assigneeId", f.leader().id(), "expectedVersion", taskVersion))))
            .andReturn().getResponse();
        assertThat(reassignment.getStatus()).isEqualTo(200);
        assertThat(notifications.isCurrentlyVisible(memberTaskNotice, f.member().id())).isFalse();
        assertThat(isListed(f.member(), memberTaskNotice)).isFalse();
        assertThat(read(f.member(), memberTaskNotice, 0).getResponse().getStatus()).isEqualTo(404);
        assertThat(notifications.isCurrentlyVisible(memberProjectNotice, f.member().id())).isTrue();

        tx.executeWithoutResult(s -> jdbc.update("update cf_task set status='DONE',version=version+1 where id=?", taskId));
        var leaveMember = mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                .delete("/api/projects/{projectId}/members/{userId}", f.projectId(), f.member().id())
            .param("expectedVersion", Long.toString(version(f.projectId())))
            .header("Authorization", f.member().bearer())).andReturn().getResponse();
        assertThat(leaveMember.getStatus()).isEqualTo(204);
        assertThat(notifications.isCurrentlyVisible(memberProjectNotice, f.member().id())).isFalse();
        assertThat(isListed(f.member(), memberProjectNotice)).isFalse();
        assertThat(read(f.member(), memberProjectNotice, 0).getResponse().getStatus()).isEqualTo(404);

        var retainOldLeaderProjectAccess = mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                .post("/api/projects/{projectId}/members", f.projectId())
            .header("Authorization", f.leader().bearer()).contentType(org.springframework.http.MediaType.APPLICATION_JSON)
            .content(json.writeValueAsBytes(Map.of("userId", f.leader().id(), "expectedVersion", version(f.projectId())))))
            .andReturn().getResponse();
        assertThat(retainOldLeaderProjectAccess.getStatus()).isEqualTo(201);

        long teamVersion = jdbc.queryForObject("select version from cf_team where id=?", Long.class, f.teamId());
        var transfer = mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                .post("/api/teams/{teamId}/transfer-leadership", f.teamId())
            .header("Authorization", f.leader().bearer()).contentType(org.springframework.http.MediaType.APPLICATION_JSON)
            .content(json.writeValueAsBytes(Map.of("successorId", f.member().id(), "expectedVersion", teamVersion))))
            .andReturn().getResponse();
        assertThat(transfer.getStatus()).isEqualTo(200);
        assertThat(notifications.isCurrentlyVisible(oldLeaderProjectNotice, f.leader().id())).isTrue();
        assertThat(isListed(f.leader(), oldLeaderProjectNotice)).isTrue();
        long retainedProjectVersion = jdbc.queryForObject("select version from cf_notification where id=?",
            Long.class, oldLeaderProjectNotice);
        var retainedProjectRead = read(f.leader(), oldLeaderProjectNotice, retainedProjectVersion);
        assertThat(retainedProjectRead.getResponse().getStatus()).isEqualTo(200);
        assertThat(body(retainedProjectRead).path("targetType").asText()).isEqualTo("PROJECT");
        assertThat(notifications.isCurrentlyVisible(oldLeaderMilestoneNotice, f.leader().id())).isFalse();
        assertThat(isListed(f.leader(), oldLeaderMilestoneNotice)).isFalse();
        assertThat(read(f.leader(), oldLeaderMilestoneNotice, 0).getResponse().getStatus()).isEqualTo(404);
    }

    @Test
    void staleDeadlineCompletedDeletedAndReassignedTargetsDoNotNotifyObsoleteRecipients() throws Exception {
        Fixture f = fixture("IN_PROGRESS");
        LocalDate snapshot = REMINDER_DATE;
        tx.executeWithoutResult(s -> jdbc.update("update cf_project set deadline=?,version=version+1 where id=?",
            snapshot, f.projectId()));

        long reassignedTask = insertTask(f, f.member(), snapshot, "TODO", false);
        long completedTask = insertTask(f, f.member(), snapshot, "TODO", false);
        long deletedTask = insertTask(f, f.member(), snapshot, "TODO", false);
        long completedMilestone = insertMilestone(f, snapshot, "NOT_STARTED", false);
        long deletedMilestone = insertMilestone(f, snapshot, "NOT_STARTED", false);

        EventRef staleProject = insertReminder("PROJECT", f.projectId(), f.projectId(), snapshot);
        EventRef reassigned = insertReminder("TASK", reassignedTask, f.projectId(), snapshot);
        EventRef completed = insertReminder("TASK", completedTask, f.projectId(), snapshot);
        EventRef deleted = insertReminder("TASK", deletedTask, f.projectId(), snapshot);
        EventRef completedMilestoneEvent = insertReminder("MILESTONE", completedMilestone, f.projectId(), snapshot);
        EventRef deletedMilestoneEvent = insertReminder("MILESTONE", deletedMilestone, f.projectId(), snapshot);

        tx.executeWithoutResult(s -> {
            jdbc.update("update cf_project set deadline=?,version=version+1 where id=?", snapshot.plusDays(1), f.projectId());
            jdbc.update("update cf_task set assignee_id=?,version=version+1 where id=?", f.leader().id(), reassignedTask);
            jdbc.update("update cf_task set status='DONE',version=version+1 where id=?", completedTask);
            jdbc.update("update cf_task set deleted_at=now(),deleted_by_user_id=?,version=version+1 where id=?",
                f.leader().id(), deletedTask);
            jdbc.update("update cf_milestone set status='COMPLETED',completed_at=now(),completed_by_user_id=?,version=version+1 " +
                "where id=?", f.leader().id(), completedMilestone);
            jdbc.update("update cf_milestone set deleted_at=now(),deleted_by_user_id=?,version=version+1 where id=?",
                f.leader().id(), deletedMilestone);
        });

        pollWorker();

        for (EventRef event : List.of(staleProject, reassigned, completed, deleted, completedMilestoneEvent, deletedMilestoneEvent)) {
            assertThat(jdbc.queryForObject("select published_at is not null from cf_outbox_event where id=?",
                Boolean.class, event.outboxId())).as("event %s is consumed", event.key()).isTrue();
        }
        assertNoNotice(staleProject, f.leader());
        assertNoNotice(staleProject, f.member());
        assertNoNotice(completed, f.member());
        assertNoNotice(deleted, f.member());
        assertNoNotice(completedMilestoneEvent, f.leader());
        assertNoNotice(deletedMilestoneEvent, f.leader());
        assertThat(notificationCount(reassigned.key(), f.member().id())).isZero();
        assertThat(notificationCount(reassigned.key(), f.leader().id())).isEqualTo(1);
        assertThat(jdbc.queryForObject("select string_agg(d.channel||':'||d.status,',' order by d.channel) " +
            "from cf_notification_delivery d join cf_notification n on n.id=d.notification_id where n.event_key=? " +
            "and n.recipient_id=?", String.class, reassigned.key(), f.leader().id()))
            .isEqualTo("EMAIL:PENDING,IN_APP:CONFIRMED");
    }

    private long insertTask(Fixture f, Session assignee, LocalDate deadline, String status, boolean deleted) {
        return tx.execute(s -> jdbc.queryForObject("insert into cf_task(project_id,title,description,assignee_id,status,priority," +
                "deadline,deleted_at,deleted_by_user_id,created_by_user_id,updated_by_user_id) " +
                "values (?,?,?,?,?,'HIGH',?,case when ? then now() else null end,case when ? then ? else null end,?,?) returning id",
            Long.class, f.projectId(), "Confidential task " + UUID.randomUUID(), "Private task description", assignee.id(), status,
            deadline, deleted, deleted, f.leader().id(), f.leader().id(), f.leader().id()));
    }

    private long insertMilestone(Fixture f, LocalDate deadline, String status, boolean deleted) {
        return tx.execute(s -> jdbc.queryForObject("insert into cf_milestone(project_id,title,description,deadline,status," +
                "deleted_at,deleted_by_user_id,created_by_user_id,updated_by_user_id) " +
                "values (?,?,?, ?,?,case when ? then now() else null end,case when ? then ? else null end,?,?) returning id",
            Long.class, f.projectId(), "Confidential milestone " + UUID.randomUUID(), "Private milestone description", deadline,
            status, deleted, deleted, f.leader().id(), f.leader().id(), f.leader().id()));
    }

    private EventRef insertReminder(String targetType, long targetId, long projectId, LocalDate deadline) throws Exception {
        String eventKey = "deadline:" + targetType + ":" + targetId + ":" + deadline;
        String payload = json.writeValueAsString(Map.of(
            "source", "REMINDER_SCHEDULER",
            "targetType", targetType,
            "deadline", deadline.toString()
        ));
        long outboxId = tx.execute(s -> jdbc.queryForObject("insert into cf_outbox_event(event_id,event_key,event_type,object_id," +
                "project_id,occurred_at,payload_json,published_at,retry_count,available_at) " +
                "values (?,?,?, ?,?,now(),?::jsonb,null,0,?) returning id", Long.class, UUID.randomUUID(), eventKey, EVENT_TYPE,
            targetId, projectId, payload, Timestamp.from(new DeadlinePolicy().reminderAt(deadline))));
        return new EventRef(targetType, targetId, projectId, deadline, eventKey, outboxId);
    }

    private long notificationId(String eventKey, long recipientId) {
        return jdbc.queryForObject("select id from cf_notification where event_key=? and recipient_id=? and template_key=?",
            Long.class, eventKey, recipientId, EVENT_TYPE);
    }

    private int notificationCount(String eventKey, long recipientId) {
        return jdbc.queryForObject("select count(*) from cf_notification where event_key=? and recipient_id=? and template_key=?",
            Integer.class, eventKey, recipientId, EVENT_TYPE);
    }

    private void assertNoNotice(EventRef event, Session recipient) {
        assertThat(notificationCount(event.key(), recipient.id())).isZero();
        assertThat(jdbc.queryForObject("select count(*) from cf_notification_delivery d join cf_notification n " +
            "on n.id=d.notification_id where n.event_key=? and n.recipient_id=?", Integer.class, event.key(), recipient.id()))
            .isZero();
    }

    private JsonNode noticeInList(Session recipient, long notificationId) throws Exception {
        JsonNode content = body(list(recipient, 0, 100, false)).path("content");
        for (JsonNode notice : content) {
            if (notice.path("id").asLong() == notificationId) return notice;
        }
        return json.createObjectNode();
    }

    private boolean isListed(Session recipient, long notificationId) throws Exception {
        JsonNode content = body(list(recipient, 0, 100, false)).path("content");
        for (JsonNode notice : content) {
            if (notice.path("id").asLong() == notificationId) return true;
        }
        return false;
    }

    private JsonNode emailEnvelope(long notificationId) throws Exception {
        String serialized = jdbc.queryForObject("select email_message_json::text from cf_notification_delivery " +
            "where notification_id=? and channel='EMAIL'", String.class, notificationId);
        return json.readTree(serialized);
    }

    private void setLocale(long userId, String locale) {
        tx.executeWithoutResult(s -> jdbc.update("update jhi_user set lang_key=? where id=?", locale, userId));
    }

    private static String localeDeadlineWord(String locale) {
        return switch (locale) {
            case "kk" -> "мерз";
            case "ru" -> "срок";
            default -> "deadline";
        };
    }

    private record EventRef(String targetType, long targetId, long projectId, LocalDate deadline, String key, long outboxId) {}

    private record ExpectedRecipient(EventRef event, Session recipient, String targetType, long targetId, String locale) {}
}
