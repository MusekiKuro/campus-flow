package com.campusflow.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import java.time.Instant;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

class NotificationIT extends NotificationTestSupport {

    @Test
    void notificationListAndVersionedReadHaveCanonicalHttpResponses() throws Exception {
        Fixture f = fixture("IN_PROGRESS");
        feedback(f, "Private feedback must not be copied into the notice");
        long feedbackId = jdbc.queryForObject("select id from cf_mentor_feedback where project_id=?", Long.class, f.projectId());
        long outboxId = jdbc.queryForObject("select id from cf_outbox_event where event_type='NEW_FEEDBACK' and project_id=?",
            Long.class, f.projectId());
        long notificationId = tx.execute(s -> jdbc.queryForObject(
            "insert into cf_notification(recipient_id,outbox_event_id,event_key,template_key,payload_json,project_id,object_id) " +
                "select ?,id,event_key,'NEW_FEEDBACK',jsonb_build_object('targetType','PROJECT','targetId',?),project_id,object_id " +
                "from cf_outbox_event where id=? returning id", Long.class, f.member().id(), f.projectId(), outboxId));
        tx.executeWithoutResult(s -> jdbc.update(
            "insert into cf_notification_delivery(notification_id,channel,status,locale,delivery_key,attempt_count) " +
                "values (?,'IN_APP','CONFIRMED','en',?,1)", notificationId, "cf12-manual-" + notificationId));

        var page = list(f.member(), 0, 20, false);
        assertThat(page.getResponse().getStatus()).isEqualTo(200);
        var notice = body(page).path("content").get(0);
        assertThat(notice.path("type").asText()).isEqualTo("NEW_FEEDBACK");
        assertThat(notice.path("targetId").asLong()).isEqualTo(f.projectId());
        assertThat(notice.has("readAt")).isFalse();
        assertThat(notice.path("body").asText())
            .doesNotContain("Private feedback", "eventKey");

        var read = read(f.member(), notificationId, 0);
        assertThat(read.getResponse().getStatus()).isEqualTo(200);
        assertThat(body(read).path("version").asLong()).isEqualTo(1);
        assertThat(Instant.parse(body(read).path("readAt").asText())).isNotNull();
        assertThat(jdbc.queryForObject("select object_id from cf_notification where id=?", Long.class, notificationId))
            .isEqualTo(feedbackId);
    }

    @Test
    void concurrentPollersDeliverEachCommittedRecipientOnce() throws Exception {
        Fixture f = fixture("IN_PROGRESS");
        feedback(f, "Private feedback");

        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> concurrentPoll(ready, start));
            var second = executor.submit(() -> concurrentPoll(ready, start));
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            assertThat(first.get() + second.get()).isEqualTo(1);
        }

        assertThat(jdbc.queryForObject("select count(*) from cf_notification where project_id=? and template_key='NEW_FEEDBACK'",
            Integer.class, f.projectId())).isEqualTo(2);
        assertThat(jdbc.queryForObject("select count(*) from cf_notification_delivery d join cf_notification n " +
            "on n.id=d.notification_id where n.project_id=? and d.channel='IN_APP'", Integer.class, f.projectId())).isEqualTo(2);
        assertThat(jdbc.queryForObject("select count(*)-count(distinct recipient_id) from cf_notification " +
            "where project_id=? and template_key='NEW_FEEDBACK'", Integer.class, f.projectId())).isZero();
        assertThat(jdbc.queryForObject("select published_at is not null from cf_outbox_event " +
            "where event_type='NEW_FEEDBACK' and project_id=?", Boolean.class, f.projectId())).isTrue();
    }

    @Test
    void feedbackCommittedBeforeMemberRevocationDoesNotReachFormerMember() throws Exception {
        Fixture f = fixture("IN_PROGRESS");
        feedback(f, "Private feedback");
        long eventId = jdbc.queryForObject("select id from cf_outbox_event where event_type='NEW_FEEDBACK' and project_id=?",
            Long.class, f.projectId());

        tx.executeWithoutResult(s -> jdbc.update("update cf_project_member set left_at=now(),left_by_user_id=?,version=version+1 " +
            "where project_id=? and user_id=? and left_at is null", f.leader().id(), f.projectId(), f.member().id()));

        pollWorker();

        assertThat(jdbc.queryForObject("select published_at is not null from cf_outbox_event where id=?", Boolean.class, eventId))
            .isTrue();
        assertThat(jdbc.queryForObject("select count(*) from cf_notification where outbox_event_id=? and recipient_id=?",
            Integer.class, eventId, f.member().id())).isZero();
        assertThat(jdbc.queryForObject("select count(*) from cf_notification_delivery d join cf_notification n " +
            "on n.id=d.notification_id where n.outbox_event_id=? and n.recipient_id=?", Integer.class, eventId, f.member().id()))
            .isZero();
        assertThat(jdbc.queryForObject("select count(*) from cf_notification where outbox_event_id=? and recipient_id=? " +
            "and template_key='NEW_FEEDBACK'", Integer.class, eventId, f.leader().id())).isEqualTo(1);
        assertThat(jdbc.queryForObject("select string_agg(d.channel||':'||d.status,',' order by d.channel) " +
            "from cf_notification_delivery d join cf_notification n on n.id=d.notification_id " +
            "where n.outbox_event_id=? and n.recipient_id=?", String.class, eventId, f.leader().id()))
            .isEqualTo("EMAIL:PENDING,IN_APP:CONFIRMED");
    }

    @Test
    void assigningTaskToItsCurrentAssigneeDoesNotCreateAnotherAssignmentEvent() throws Exception {
        Fixture f = fixture("IN_PROGRESS");
        long taskId = createTask(f, f.member());
        long initialEventId = jdbc.queryForObject("select id from cf_outbox_event where event_type='TASK_ASSIGNED' " +
            "and project_id=?", Long.class, f.projectId());
        long taskVersion = jdbc.queryForObject("select version from cf_task where id=?", Long.class, taskId);

        var response = mvc.perform(put("/api/tasks/{taskId}/assignee", taskId)
            .header("Authorization", f.leader().bearer()).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsBytes(Map.of("assigneeId", f.member().id(), "expectedVersion", taskVersion))))
            .andReturn().getResponse();

        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(jdbc.queryForObject("select count(*) from cf_outbox_event where event_type='TASK_ASSIGNED' and project_id=?",
            Integer.class, f.projectId())).isEqualTo(1);
        pollWorker();
        assertThat(jdbc.queryForObject("select count(*) from cf_notification where outbox_event_id=? and recipient_id=? " +
            "and template_key='TASK_ASSIGNED'", Integer.class, initialEventId, f.member().id())).isEqualTo(1);
    }

    @Test
    void committedTaskAssignmentIsDeliveredWithTaskTargetNotHistoryId() throws Exception {
        Fixture f = fixture("IN_PROGRESS");
        long taskId = createTask(f, f.member());
        long historyId = jdbc.queryForObject("select id from cf_task_history where task_id=? and event_type='ASSIGNED' " +
            "order by id desc limit 1", Long.class, taskId);
        assertThat(jdbc.queryForObject("select object_id from cf_outbox_event where event_type='TASK_ASSIGNED' " +
            "and project_id=?", Long.class, f.projectId())).isEqualTo(historyId);

        pollWorker();

        var response = list(f.member(), 0, 20, false);
        assertThat(response.getResponse().getStatus()).isEqualTo(200);
        var page = body(response);
        assertThat(page.path("totalElements").asLong()).isEqualTo(1);
        var notice = page.path("content").get(0);
        assertThat(notice.path("type").asText()).isEqualTo("TASK_ASSIGNED");
        assertThat(notice.path("targetType").asText()).isEqualTo("TASK");
        assertThat(notice.path("targetId").asLong()).isEqualTo(taskId);
        assertThat(notice.path("body").asText()).doesNotContain("Private task description", "eventKey");
        assertThat(notice.has("eventKey")).isFalse();
        assertThat(jdbc.queryForObject("select object_id from cf_notification where id=?", Long.class,
            notice.path("id").asLong())).isEqualTo(historyId);
        assertThat(jdbc.queryForObject("select channel from cf_notification_delivery d join cf_notification n " +
            "on n.id=d.notification_id where n.id=? and d.channel='IN_APP'", String.class, notice.path("id").asLong()))
            .isEqualTo("IN_APP");
    }

    @Test
    void mentorReplacementNotifiesCurrentRecipientsAndFormerMentorOnlyGenerically() throws Exception {
        Fixture f = fixture("IN_PROGRESS");
        assignMentor(f, f.replacement());
        long historyId = jdbc.queryForObject("select id from cf_project_history where project_id=? " +
            "and event_type='MENTOR_ASSIGNED' order by id desc limit 1", Long.class, f.projectId());
        assertThat(jdbc.queryForList("select object_id from cf_outbox_event where project_id=? and event_type='MENTOR_ASSIGNED' " +
            "order by id", Long.class, f.projectId())).containsExactly(historyId, historyId);

        pollWorker();

        setLocale(f.mentor().id(), "ru");
        var former = body(list(f.mentor(), 0, 20, false));
        assertThat(former.path("totalElements").asLong()).isEqualTo(1);
        var ended = former.path("content").get(0);
        assertThat(ended.path("type").asText()).isEqualTo("MENTOR_ASSIGNMENT_ENDED");
        assertThat(ended.path("targetType").asText()).isEqualTo("PROJECT");
        assertThat(ended.path("targetId").asLong()).isEqualTo(f.projectId());
        assertThat(ended.path("title").asText()).contains("заверш");
        assertThat(ended.path("body").asText()).doesNotContain("Private project description", "CF12 project");
        assertThat(body(list(f.replacement(), 0, 20, false)).path("content").get(0).path("type").asText())
            .isEqualTo("MENTOR_ASSIGNED");
        assertThat(body(list(f.leader(), 0, 20, false)).path("totalElements").asLong()).isEqualTo(1);
        assertThat(body(list(f.member(), 0, 20, false)).path("totalElements").asLong()).isEqualTo(1);
        assertThat(body(list(f.unselected(), 0, 20, false)).path("totalElements").asLong()).isZero();
        assertThat(body(list(f.outsider(), 0, 20, false)).path("totalElements").asLong()).isZero();
        assertThat(jdbc.queryForObject("select count(*) from cf_notification where recipient_id=? and project_id=? " +
            "and template_key='MENTOR_ASSIGNMENT_ENDED'", Integer.class, f.mentor().id(), f.projectId())).isEqualTo(1);
    }

    @Test
    void rejectionUsesImmutableHistoryReasonAndReadTimeLocaleWithVersionedRead() throws Exception {
        Fixture f = fixture("DRAFT");
        submit(f);
        String reason = "Budget plan needs a citation";
        reject(f, reason);
        long historyId = jdbc.queryForObject("select id from cf_project_history where project_id=? and event_type='REJECTED'",
            Long.class, f.projectId());
        assertThat(jdbc.queryForObject("select object_id from cf_outbox_event where project_id=? and event_type='PROJECT_REJECTED'",
            Long.class, f.projectId())).isEqualTo(historyId);

        pollWorker();

        var page = body(list(f.member(), 0, 20, false));
        assertThat(page.path("totalElements").asLong()).isEqualTo(1);
        var notice = page.path("content").get(0);
        long id = notice.path("id").asLong();
        assertThat(notice.path("type").asText()).isEqualTo("PROJECT_REJECTED");
        assertThat(notice.path("targetType").asText()).isEqualTo("PROJECT");
        assertThat(notice.path("targetId").asLong()).isEqualTo(f.projectId());
        assertThat(notice.path("body").asText()).contains(reason);
        assertThat(notice.path("body").asText()).doesNotContain("Private project description", "project:", ":decision");
        assertThat(body(list(f.unselected(), 0, 20, false)).path("totalElements").asLong()).isZero();

        setLocale(f.member().id(), "ru");
        assertThat(body(list(f.member(), 0, 20, false)).path("content").get(0).path("title").asText()).contains("отклон");
        setLocale(f.member().id(), "kk");
        assertThat(body(list(f.member(), 0, 20, false)).path("content").get(0).path("title").asText()).contains("Қабылданба");
        setLocale(f.member().id(), "en");
        assertThat(body(list(f.member(), 0, 20, false)).path("content").get(0).path("title").asText()).contains("rejected");

        assertThat(read(f.outsider(), id, 0).getResponse().getStatus()).isEqualTo(404);
        var read = read(f.member(), id, 0);
        assertThat(read.getResponse().getStatus()).isEqualTo(200);
        assertThat(body(read).path("readAt").isMissingNode()).isFalse();
        assertThat(body(read).path("version").asLong()).isEqualTo(1);
        assertThat(read(f.member(), id, 0).getResponse().getStatus()).isEqualTo(409);
        assertThat(body(list(f.member(), 0, 20, true)).path("totalElements").asLong()).isZero();
        assertThat(body(list(f.member(), 0, 20, false)).path("totalElements").asLong()).isEqualTo(1);
    }

    @Test
    void accessIsFilteredBeforePaginationAndCountAndForeignReadIsHidden() throws Exception {
        Fixture hiddenProject = fixture("DRAFT");
        Fixture visibleProject = secondProject(hiddenProject, "DRAFT");
        submit(visibleProject);
        approve(visibleProject);
        submit(hiddenProject);
        approve(hiddenProject);

        pollWorker();

        var stored = jdbc.query("select id,project_id from cf_notification where recipient_id=? and template_key='PROJECT_APPROVED' " +
            "order by created_at desc,id desc", (rs, row) -> Map.entry(rs.getLong("project_id"), rs.getLong("id")),
            hiddenProject.member().id());
        assertThat(stored).hasSize(2);
        assertThat(stored.get(0).getKey()).isEqualTo(hiddenProject.projectId());
        long hiddenId = stored.get(0).getKey() == hiddenProject.projectId() ? stored.get(0).getValue() : stored.get(1).getValue();
        long visibleId = stored.get(0).getKey() == visibleProject.projectId() ? stored.get(0).getValue() : stored.get(1).getValue();
        tx.executeWithoutResult(s -> jdbc.update("update cf_project_member set left_at=now(),left_by_user_id=?,version=version+1 " +
            "where project_id=? and user_id=? and left_at is null", hiddenProject.leader().id(), hiddenProject.projectId(), hiddenProject.member().id()));

        var firstPage = body(list(hiddenProject.member(), 0, 1, false));
        assertThat(firstPage.path("totalElements").asLong()).isEqualTo(1);
        assertThat(firstPage.path("totalPages").asInt()).isEqualTo(1);
        assertThat(firstPage.path("content").size()).isEqualTo(1);
        assertThat(firstPage.path("content").get(0).path("targetId").asLong()).isEqualTo(visibleProject.projectId());
        var secondPage = body(list(hiddenProject.member(), 1, 1, false));
        assertThat(secondPage.path("totalElements").asLong()).isEqualTo(1);
        assertThat(secondPage.path("content").size()).isZero();
        assertThat(read(hiddenProject.member(), hiddenId, 0).getResponse().getStatus()).isEqualTo(404);
        assertThat(read(hiddenProject.outsider(), visibleId, 0).getResponse().getStatus()).isEqualTo(404);
    }

    @Test
    void outboxPollCannotSeeUncommittedEventAndDomainRollbackLeavesNoDelivery() throws Exception {
        Fixture f = fixture("DRAFT");
        assertThatThrownBy(() -> tx.executeWithoutResult(s -> {
            try {
                submit(f);
                approve(f);
            } catch (Exception exception) {
                throw new IllegalStateException(exception);
            }
            assertThat(jdbc.queryForObject("select count(*) from cf_outbox_event where project_id=? and event_type='PROJECT_APPROVED'",
                Integer.class, f.projectId())).isEqualTo(1);
            assertThat(pollWorker()).isZero();
            throw new AbortTransaction();
        })).isInstanceOf(AbortTransaction.class);
        assertThat(jdbc.queryForObject("select count(*) from cf_outbox_event where project_id=? and event_type='PROJECT_APPROVED'",
            Integer.class, f.projectId())).isZero();
        assertThat(jdbc.queryForObject("select count(*) from cf_notification where project_id=?", Integer.class, f.projectId())).isZero();
        assertThat(jdbc.queryForObject("select count(*) from cf_notification_delivery d join cf_notification n on n.id=d.notification_id " +
            "where n.project_id=?", Integer.class, f.projectId())).isZero();

        submit(f);
        approve(f);
        assertThat(jdbc.queryForObject("select count(*) from cf_outbox_event where project_id=? and event_type='PROJECT_APPROVED'",
            Integer.class, f.projectId())).isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from cf_notification where project_id=?", Integer.class, f.projectId())).isZero();
        pollWorker();
        assertThat(body(list(f.member(), 0, 20, false)).path("totalElements").asLong()).isEqualTo(1);
    }

    @Test
    void failureAndRetryDoNotUndoTheCommittedEvaluationOrRunItsCommandAgain() throws Exception {
        Fixture f = fixture("REVIEW");
        accept(f, 89);
        long evaluationId = jdbc.queryForObject("select id from cf_evaluation where project_id=?", Long.class, f.projectId());
        assertThat(jdbc.queryForObject("select count(*) from cf_outbox_event where project_id=? and event_type='NEW_FEEDBACK'",
            Integer.class, f.projectId())).isZero();
        assertThat(jdbc.queryForObject("select count(*) from cf_outbox_event where project_id=? and event_type='EVALUATION_RECEIVED'",
            Integer.class, f.projectId())).isEqualTo(1);
        String constraintName = "ck_cf12_test_fail_evaluation_" + f.projectId();
        tx.executeWithoutResult(s -> jdbc.execute("alter table cf_notification add constraint " + constraintName +
            " check (project_id <> " + f.projectId() + " or template_key <> 'EVALUATION_RECEIVED')"));
        try {
            pollWorker();
            assertThat(jdbc.queryForObject("select status from cf_project where id=?", String.class, f.projectId())).isEqualTo("COMPLETED");
            assertThat(jdbc.queryForObject("select total_score from cf_evaluation where id=?", Integer.class, evaluationId)).isEqualTo(89);
            assertThat(jdbc.queryForObject("select count(*) from cf_evaluation where project_id=?", Integer.class, f.projectId())).isEqualTo(1);
            assertThat(jdbc.queryForObject("select count(*) from cf_project_history where project_id=? and event_type='COMPLETED'",
                Integer.class, f.projectId())).isEqualTo(1);
            assertThat(jdbc.queryForObject("select published_at is null and retry_count>0 from cf_outbox_event " +
                "where event_type='EVALUATION_RECEIVED' and project_id=?", Boolean.class, f.projectId())).isTrue();
            assertThat(jdbc.queryForObject("select count(*) from cf_notification where project_id=?", Integer.class, f.projectId())).isZero();
            assertThat(jdbc.queryForObject("select count(*) from cf_notification_delivery d join cf_notification n on n.id=d.notification_id " +
                "where n.project_id=?", Integer.class, f.projectId())).isZero();
        } finally {
            tx.executeWithoutResult(s -> jdbc.execute("alter table cf_notification drop constraint if exists " + constraintName));
        }

        tx.executeWithoutResult(s -> jdbc.update("update cf_outbox_event set available_at=now() where event_type='EVALUATION_RECEIVED' " +
            "and project_id=?", f.projectId()));
        pollWorker();
        assertThat(jdbc.queryForObject("select total_score from cf_evaluation where id=?", Integer.class, evaluationId)).isEqualTo(89);
        assertThat(jdbc.queryForObject("select count(*) from cf_evaluation where project_id=?", Integer.class, f.projectId())).isEqualTo(1);
        assertThat(jdbc.queryForObject("select published_at is not null from cf_outbox_event where event_type='EVALUATION_RECEIVED' " +
            "and project_id=?", Boolean.class, f.projectId())).isTrue();
        assertThat(body(list(f.member(), 0, 20, false)).path("totalElements").asLong()).isEqualTo(1);
    }

    @Test
    void staleTaskAssignmentAndBlockedRecipientAreNotDelivered() throws Exception {
        Fixture f = fixture("IN_PROGRESS");
        long taskId = createTask(f, f.member());
        long taskVersion = jdbc.queryForObject("select version from cf_task where id=?", Long.class, taskId);
        var reassigned = mvc.perform(put("/api/tasks/{taskId}/assignee", taskId)
            .header("Authorization", f.leader().bearer()).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsBytes(Map.of("assigneeId", f.leader().id(), "expectedVersion", taskVersion)))).andReturn().getResponse();
        assertThat(reassigned.getStatus()).isEqualTo(200);
        tx.executeWithoutResult(s -> jdbc.update("update jhi_user set activated=false where id=?", f.leader().id()));

        pollWorker();

        assertThat(notificationCount(f.member().id())).isZero();
        assertThat(notificationCount(f.leader().id())).isZero();
    }

    void setLocale(long userId, String locale) {
        tx.executeWithoutResult(s -> jdbc.update("update jhi_user set lang_key=? where id=?", locale, userId));
    }

    private int concurrentPoll(CountDownLatch ready, CountDownLatch start) throws InterruptedException {
        ready.countDown();
        if (!start.await(5, TimeUnit.SECONDS)) throw new IllegalStateException("Concurrent pollers were not released");
        return pollWorker();
    }

    private static final class AbortTransaction extends RuntimeException {}
}
