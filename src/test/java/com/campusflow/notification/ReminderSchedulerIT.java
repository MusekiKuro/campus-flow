package com.campusflow.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.campusflow.project.ProjectWriteGuard;
import com.campusflow.shared.DeadlinePolicy;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;

@Import(ReminderSchedulerIT.ClockConfiguration.class)
@TestPropertySource(
    properties = { "campusflow.notifications.reminder-poll-interval-ms=3600000", "spring.datasource.hikari.maximum-pool-size=8" }
)
class ReminderSchedulerIT extends NotificationTestSupport {

    private static final String EVENT_TYPE = "DEADLINE_APPROACHING";

    @Autowired
    ReminderScheduler scheduler;

    @Autowired
    DeadlinePolicy deadlines;

    @Autowired
    MutableClock clock;

    @Autowired
    ProjectWriteGuard projectWrites;

    @Autowired
    NotificationService notifications;

    @BeforeEach
    void resetClockToWallTime() {
        clock.useRealtime();
    }

    @Test
    void schedulesEveryTargetAtTheAlmatyReminderBoundary() throws Exception {
        Fixture f = fixture("IN_PROGRESS");
        LocalDate deadline = LocalDate.of(2026, 10, 18);
        Instant reminderAt = deadlines.reminderAt(deadline);
        assertThat(reminderAt).isEqualTo(Instant.parse("2026-10-17T19:00:00Z"));
        setProjectDeadline(f.projectId(), deadline);
        long taskId = insertTask(f, f.projectId(), f.member().id(), deadline, "TODO", false);
        long milestoneId = insertMilestone(f, f.projectId(), deadline, "NOT_STARTED", false);

        clock.set(reminderAt.minusNanos(1));
        scheduler.scheduleDue();
        assertThat(outboxCount(eventKey("PROJECT", f.projectId(), deadline))).isZero();
        assertThat(outboxCount(eventKey("TASK", taskId, deadline))).isZero();
        assertThat(outboxCount(eventKey("MILESTONE", milestoneId, deadline))).isZero();

        clock.set(reminderAt);
        scheduler.scheduleDue();
        assertSystemEvent("PROJECT", f.projectId(), f.projectId(), deadline, reminderAt, reminderAt);
        assertSystemEvent("TASK", taskId, f.projectId(), deadline, reminderAt, reminderAt);
        assertSystemEvent("MILESTONE", milestoneId, f.projectId(), deadline, reminderAt, reminderAt);
    }

    @Test
    void schedulesLateCreatedTargetsOnceAndStopsAtExclusiveEnd() throws Exception {
        Fixture f = fixture("IN_PROGRESS");
        LocalDate deadline = LocalDate.of(2026, 10, 20);
        Instant endExclusive = deadlines.endExclusive(deadline);
        Instant reminderAt = deadlines.reminderAt(deadline);
        setProjectDeadline(f.projectId(), deadline);

        clock.set(endExclusive.minusNanos(1));
        long taskId = insertTask(f, f.projectId(), f.member().id(), deadline, "TODO", false);
        long milestoneId = insertMilestone(f, f.projectId(), deadline, "NOT_STARTED", false);
        scheduler.scheduleDue();
        scheduler.scheduleDue();
        assertThat(outboxCount(eventKey("PROJECT", f.projectId(), deadline))).isEqualTo(1);
        assertThat(outboxCount(eventKey("TASK", taskId, deadline))).isEqualTo(1);
        assertThat(outboxCount(eventKey("MILESTONE", milestoneId, deadline))).isEqualTo(1);
        assertThat(availableAt(eventKey("TASK", taskId, deadline))).isEqualTo(reminderAt);

        clock.set(endExclusive);
        long expiredWindowTask = insertTask(f, f.projectId(), f.member().id(), deadline, "TODO", false);
        scheduler.scheduleDue();
        assertThat(outboxCount(eventKey("TASK", expiredWindowTask, deadline))).isZero();
    }

    @Test
    void excludesDeletedAndCompletedTargetsAndClosedDeletedTeamArchive() throws Exception {
        Fixture f = fixture("IN_PROGRESS");
        LocalDate deadline = LocalDate.now(DeadlinePolicy.ALMATY);
        Instant reminderAt = deadlines.reminderAt(deadline);
        setProjectDeadline(f.projectId(), deadline);
        long liveTask = insertTask(f, f.projectId(), f.member().id(), deadline, "TODO", false);
        long completedTask = insertTask(f, f.projectId(), f.member().id(), deadline, "DONE", false);
        long deletedTask = insertTask(f, f.projectId(), f.member().id(), deadline, "TODO", true);
        long liveMilestone = insertMilestone(f, f.projectId(), deadline, "NOT_STARTED", false);
        long completedMilestone = insertMilestone(f, f.projectId(), deadline, "COMPLETED", false);
        long deletedMilestone = insertMilestone(f, f.projectId(), deadline, "NOT_STARTED", true);

        Fixture deletedDraft = secondProject(f, "DRAFT");
        setProjectDeadline(deletedDraft.projectId(), deadline);
        var projectDelete = mvc
            .perform(
                delete("/api/projects/{id}", deletedDraft.projectId())
                    .param("expectedVersion", Long.toString(version(deletedDraft.projectId())))
                    .header("Authorization", f.leader().bearer())
            )
            .andReturn()
            .getResponse();
        assertThat(projectDelete.getStatus()).isEqualTo(204);

        Archive archive = createAndCloseArchive(f, deadline);

        clock.set(reminderAt);
        scheduler.scheduleDue();
        assertThat(outboxCount(eventKey("PROJECT", f.projectId(), deadline))).isEqualTo(1);
        assertThat(outboxCount(eventKey("TASK", liveTask, deadline))).isEqualTo(1);
        assertThat(outboxCount(eventKey("MILESTONE", liveMilestone, deadline))).isEqualTo(1);
        assertThat(outboxCount(eventKey("TASK", completedTask, deadline))).isZero();
        assertThat(outboxCount(eventKey("TASK", deletedTask, deadline))).isZero();
        assertThat(outboxCount(eventKey("MILESTONE", completedMilestone, deadline))).isZero();
        assertThat(outboxCount(eventKey("MILESTONE", deletedMilestone, deadline))).isZero();
        assertThat(outboxCount(eventKey("PROJECT", deletedDraft.projectId(), deadline))).isZero();
        assertThat(outboxCount(eventKey("PROJECT", archive.projectId(), deadline))).isZero();
        assertThat(outboxCount(eventKey("TASK", archive.taskId(), deadline))).isZero();
        assertThat(
            jdbc.queryForObject(
                "select closed_at is not null and deleted_at is not null " + "from cf_team where id=?",
                Boolean.class,
                archive.teamId()
            )
        ).isTrue();
    }

    @Test
    void reschedulingUsesNewDateKeyAndSuppressesOldSnapshot() throws Exception {
        Fixture f = fixture("IN_PROGRESS");
        LocalDate today = LocalDate.now(DeadlinePolicy.ALMATY);
        LocalDate yesterday = today.minusDays(1);
        long taskId = insertTask(f, f.projectId(), f.member().id(), yesterday, "TODO", false);
        String oldKey = eventKey("TASK", taskId, yesterday);
        String currentKey = eventKey("TASK", taskId, today);

        clock.set(deadlines.reminderAt(yesterday).plusSeconds(10));
        scheduler.scheduleDue();
        assertThat(outboxCount(oldKey)).isEqualTo(1);

        tx.executeWithoutResult(s -> jdbc.update("update cf_task set deadline=?,version=version+1 where id=?", today, taskId));
        clock.set(Instant.now());
        scheduler.scheduleDue();
        assertThat(outboxCount(currentKey)).isEqualTo(1);

        pollUntilPublished(oldKey, currentKey);
        assertThat(isPublished(oldKey)).isTrue();
        assertThat(isPublished(currentKey)).isTrue();
        assertThat(notificationCount(oldKey, f.member().id())).isZero();
        assertThat(notificationCount(currentKey, f.member().id())).isEqualTo(1);
        assertThat(deliveryStates(currentKey, f.member().id())).isEqualTo("EMAIL:PENDING,IN_APP:CONFIRMED");
    }

    @Test
    void concurrentSchedulerAndWorkersKeepOneDeadlineDelivery() throws Exception {
        Fixture f = fixture("IN_PROGRESS");
        LocalDate deadline = LocalDate.now(DeadlinePolicy.ALMATY);
        long taskId = insertTask(f, f.projectId(), f.member().id(), deadline, "TODO", false);
        String key = eventKey("TASK", taskId, deadline);
        clock.set(Instant.now());

        CountDownLatch schedulerReady = new CountDownLatch(2);
        CountDownLatch schedulerStart = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> scheduleAfterBarrier(schedulerReady, schedulerStart));
            var second = executor.submit(() -> scheduleAfterBarrier(schedulerReady, schedulerStart));
            assertThat(schedulerReady.await(5, TimeUnit.SECONDS)).isTrue();
            schedulerStart.countDown();
            first.get(15, TimeUnit.SECONDS);
            second.get(15, TimeUnit.SECONDS);
        }
        assertThat(outboxCount(key)).isEqualTo(1);

        CountDownLatch workerReady = new CountDownLatch(2);
        CountDownLatch workerStart = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> pollAfterBarrier(workerReady, workerStart));
            var second = executor.submit(() -> pollAfterBarrier(workerReady, workerStart));
            assertThat(workerReady.await(5, TimeUnit.SECONDS)).isTrue();
            workerStart.countDown();
            first.get(15, TimeUnit.SECONDS);
            second.get(15, TimeUnit.SECONDS);
        }

        pollUntilPublished(key);
        assertThat(outboxCount(key)).isEqualTo(1);
        assertThat(notificationCount(key, f.member().id())).isEqualTo(1);
        assertThat(deliveryStates(key, f.member().id())).isEqualTo("EMAIL:PENDING,IN_APP:CONFIRMED");
    }

    @Test
    void schedulerAndProjectLifecycleLockProjectsInAscendingIdOrder() throws Exception {
        Fixture firstProject = fixture("IN_PROGRESS");
        Fixture secondProject = secondProject(firstProject, "IN_PROGRESS");
        assertThat(firstProject.projectId()).isLessThan(secondProject.projectId());

        LocalDate deadline = LocalDate.of(2030, 1, 1);
        setProjectDeadline(firstProject.projectId(), deadline);
        setProjectDeadline(secondProject.projectId(), deadline);
        long secondProjectMilestone = insertMilestone(firstProject, secondProject.projectId(), deadline, "NOT_STARTED", false);
        long firstProjectMilestone = insertMilestone(firstProject, firstProject.projectId(), deadline, "NOT_STARTED", false);
        assertThat(secondProjectMilestone).isLessThan(firstProjectMilestone);
        clock.set(deadlines.reminderAt(deadline).plusSeconds(10));

        CountDownLatch writerLockedFirstProject = new CountDownLatch(1);
        CountDownLatch writerMayTrySecondProject = new CountDownLatch(1);
        CountDownLatch writerLockedSecondProject = new CountDownLatch(1);
        CountDownLatch schedulerStarted = new CountDownLatch(1);
        AtomicBoolean writerShouldTrySecondProject = new AtomicBoolean();
        AtomicInteger writerBackendPid = new AtomicInteger(-1);
        var executor = Executors.newFixedThreadPool(2);
        Future<?> writerFuture = null;
        Future<Integer> schedulerFuture = null;
        try {
            writerFuture = executor.submit(() ->
                tx.executeWithoutResult(status -> {
                    projectWrites.lockProject(firstProject.projectId());
                    writerBackendPid.set(jdbc.queryForObject("select pg_backend_pid()", Integer.class));
                    writerLockedFirstProject.countDown();
                    awaitLatch(writerMayTrySecondProject, "writer was not released for project 2");
                    if (!writerShouldTrySecondProject.get()) return;
                    projectWrites.lockProject(secondProject.projectId());
                    writerLockedSecondProject.countDown();
                })
            );
            assertThat(writerLockedFirstProject.await(10, TimeUnit.SECONDS)).isTrue();
            assertThat(writerBackendPid.get()).isPositive();

            schedulerFuture = executor.submit(() -> {
                schedulerStarted.countDown();
                return scheduler.scheduleDue();
            });
            assertThat(schedulerStarted.await(10, TimeUnit.SECONDS)).isTrue();
            int schedulerBackendPid = awaitSchedulerBlockedBy(writerBackendPid.get(), schedulerFuture);
            assertThat(schedulerBackendPid).isPositive().isNotEqualTo(writerBackendPid.get());

            writerShouldTrySecondProject.set(true);
            writerMayTrySecondProject.countDown();
            assertThat(writerLockedSecondProject.await(10, TimeUnit.SECONDS)).isTrue();
            writerFuture.get(10, TimeUnit.SECONDS);
            schedulerFuture.get(10, TimeUnit.SECONDS);

            String firstProjectKey = eventKey("PROJECT", firstProject.projectId(), deadline);
            String secondProjectKey = eventKey("PROJECT", secondProject.projectId(), deadline);
            String firstMilestoneKey = eventKey("MILESTONE", firstProjectMilestone, deadline);
            String secondMilestoneKey = eventKey("MILESTONE", secondProjectMilestone, deadline);
            assertThat(List.of(firstProjectKey, secondProjectKey, firstMilestoneKey, secondMilestoneKey)).allSatisfy(key ->
                assertThat(outboxCount(key)).isEqualTo(1)
            );
            assertThat(
                jdbc.queryForList(
                    "select event_key from cf_outbox_event where project_id in (?,?) " + "and event_type=?",
                    String.class,
                    firstProject.projectId(),
                    secondProject.projectId(),
                    EVENT_TYPE
                )
            ).containsExactlyInAnyOrder(firstProjectKey, secondProjectKey, firstMilestoneKey, secondMilestoneKey);
        } finally {
            writerMayTrySecondProject.countDown();
            executor.shutdown();
            if (!executor.awaitTermination(10, TimeUnit.SECONDS)) {
                executor.shutdownNow();
                assertThat(executor.awaitTermination(10, TimeUnit.SECONDS))
                    .as("concurrent database transactions finish and release their locks")
                    .isTrue();
            }
        }
    }

    @Test
    void workerWaitsForPostgresAvailableAtIndependentOfFixedApplicationClock() throws Exception {
        Fixture f = fixture("IN_PROGRESS");
        LocalDate deadline = LocalDate.now(DeadlinePolicy.ALMATY).plusDays(30);
        long taskId = insertTask(f, f.projectId(), f.member().id(), deadline, "TODO", false);
        String key = eventKey("TASK", taskId, deadline);
        String payload = json.writeValueAsString(
            Map.of("source", "REMINDER_SCHEDULER", "targetType", "TASK", "deadline", deadline.toString())
        );
        tx.executeWithoutResult(s ->
            jdbc.update(
                "insert into cf_outbox_event(event_id,event_key,event_type,object_id," +
                    "project_id,occurred_at,payload_json,published_at,retry_count,available_at) " +
                    "values (?,?,?, ?,?,now(),?::jsonb,null,0,now()+interval '1 hour')",
                UUID.randomUUID(),
                key,
                EVENT_TYPE,
                taskId,
                f.projectId(),
                payload
            )
        );

        clock.set(Instant.now().plusSeconds(30L * 24 * 60 * 60));
        pollWorker();
        assertThat(isPublished(key)).isFalse();
        assertThat(notificationCount(key, f.member().id())).isZero();

        tx.executeWithoutResult(s -> jdbc.update("update cf_outbox_event set available_at=now() where event_key=?", key));
        pollUntilPublished(key);
        assertThat(isPublished(key)).isTrue();
        assertThat(notificationCount(key, f.member().id())).isEqualTo(1);
    }

    @Test
    void expiredReminderIsConsumedWithoutCreatingAUserNotification() throws Exception {
        Fixture f = fixture("IN_PROGRESS");
        LocalDate deadline = LocalDate.now(DeadlinePolicy.ALMATY);
        long taskId = insertTask(f, f.projectId(), f.member().id(), deadline, "TODO", false);
        String key = eventKey("TASK", taskId, deadline);
        String payload = json.writeValueAsString(
            Map.of("source", "REMINDER_SCHEDULER", "targetType", "TASK", "deadline", deadline.toString())
        );
        tx.executeWithoutResult(s ->
            jdbc.update(
                "insert into cf_outbox_event(event_id,event_key,event_type,object_id," +
                    "project_id,occurred_at,payload_json,published_at,retry_count,available_at) " +
                    "values (?,?,?, ?,?,now(),?::jsonb,null,0,now())",
                UUID.randomUUID(),
                key,
                EVENT_TYPE,
                taskId,
                f.projectId(),
                payload
            )
        );

        clock.set(deadlines.endExclusive(deadline));
        pollUntilPublished(key);

        assertThat(notificationCount(key, f.member().id())).isZero();
        assertThat(jdbc.queryForObject("select count(*) from cf_notification where event_key=?", Integer.class, key)).isZero();
    }

    @Test
    void queuedReminderStopsBeingEligibleAtAlmatyDeadlineBoundary() throws Exception {
        Fixture f = fixture("IN_PROGRESS");
        LocalDate deadline = LocalDate.now(DeadlinePolicy.ALMATY);
        long taskId = insertTask(f, f.projectId(), f.member().id(), deadline, "TODO", false);
        String key = eventKey("TASK", taskId, deadline);
        clock.set(deadlines.endExclusive(deadline).minusSeconds(1));
        scheduler.scheduleDue();
        pollUntilPublished(key);
        long notification = jdbc.queryForObject(
            "select id from cf_notification where event_key=? and recipient_id=?",
            Long.class,
            key,
            f.member().id()
        );

        assertThat(notifications.isCurrentlyVisible(notification, f.member().id())).isTrue();
        clock.set(deadlines.endExclusive(deadline));
        assertThat(notifications.isCurrentlyVisible(notification, f.member().id())).isFalse();
    }

    private int scheduleAfterBarrier(CountDownLatch ready, CountDownLatch start) throws InterruptedException {
        ready.countDown();
        if (!start.await(5, TimeUnit.SECONDS)) throw new IllegalStateException("Concurrent schedulers were not released");
        return scheduler.scheduleDue();
    }

    private int pollAfterBarrier(CountDownLatch ready, CountDownLatch start) throws InterruptedException {
        ready.countDown();
        if (!start.await(5, TimeUnit.SECONDS)) throw new IllegalStateException("Concurrent workers were not released");
        return pollWorker();
    }

    private int awaitSchedulerBlockedBy(int blockerPid, Future<Integer> schedulerFuture) throws Exception {
        long timeoutAt = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (System.nanoTime() < timeoutAt) {
            List<Integer> blockedPids = jdbc.queryForList(
                "select pid from pg_stat_activity " +
                    "where datname=current_database() and wait_event_type='Lock' " +
                    "and lower(query) like 'insert into cf_outbox_event%' " +
                    "and ?=any(pg_blocking_pids(pid)) order by pid",
                Integer.class,
                blockerPid
            );
            if (!blockedPids.isEmpty()) return blockedPids.get(0);
            if (schedulerFuture.isDone()) {
                schedulerFuture.get();
                throw new AssertionError("scheduler completed without waiting on the first project lock");
            }
            TimeUnit.MILLISECONDS.sleep(20);
        }
        throw new AssertionError("scheduler did not block behind the writer's first project lock");
    }

    private static void awaitLatch(CountDownLatch latch, String message) {
        try {
            if (!latch.await(10, TimeUnit.SECONDS)) throw new IllegalStateException(message);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(message, interrupted);
        }
    }

    private void setProjectDeadline(long projectId, LocalDate deadline) {
        tx.executeWithoutResult(s -> jdbc.update("update cf_project set deadline=?,version=version+1 where id=?", deadline, projectId));
    }

    private long insertTask(Fixture f, long projectId, long assigneeId, LocalDate deadline, String status, boolean deleted) {
        return tx.execute(s ->
            jdbc.queryForObject(
                "insert into cf_task(project_id,title,description,assignee_id,status,priority," +
                    "deadline,deleted_at,deleted_by_user_id,created_by_user_id,updated_by_user_id) " +
                    "values (?,?,?, ?,?,'HIGH',?,case when ? then now() else null end,case when ? then ? else null end,?,?) returning id",
                Long.class,
                projectId,
                "Reminder task " + UUID.randomUUID(),
                "Private task description",
                assigneeId,
                status,
                deadline,
                deleted,
                deleted,
                f.leader().id(),
                f.leader().id(),
                f.leader().id()
            )
        );
    }

    private long insertMilestone(Fixture f, long projectId, LocalDate deadline, String status, boolean deleted) {
        boolean completed = "COMPLETED".equals(status);
        return tx.execute(s ->
            jdbc.queryForObject(
                "insert into cf_milestone(project_id,title,description,deadline,status," +
                    "completed_at,completed_by_user_id,deleted_at,deleted_by_user_id,created_by_user_id,updated_by_user_id) " +
                    "values (?,?,?,?,?,case when ? then now() else null end,case when ? then ? else null end," +
                    "case when ? then now() else null end,case when ? then ? else null end,?,?) returning id",
                Long.class,
                projectId,
                "Reminder milestone " + UUID.randomUUID(),
                "Private milestone description",
                deadline,
                status,
                completed,
                completed,
                f.leader().id(),
                deleted,
                deleted,
                f.leader().id(),
                f.leader().id(),
                f.leader().id()
            )
        );
    }

    private Archive createAndCloseArchive(Fixture f, LocalDate deadline) throws Exception {
        var teamResponse = mvc
            .perform(
                post("/api/teams")
                    .header("Authorization", f.leader().bearer())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        json.writeValueAsBytes(
                            Map.of("name", "CF12 reminder archive " + UUID.randomUUID(), "description", "Closed archive fixture")
                        )
                    )
            )
            .andReturn();
        assertThat(teamResponse.getResponse().getStatus()).isEqualTo(201);
        long teamId = body(teamResponse).path("id").asLong();
        long projectId = tx.execute(s ->
            jdbc.queryForObject(
                "insert into cf_project(team_id,category_id,mentor_id,title," +
                    "description,status,start_date,deadline,submission_number,problem_flag,created_by_user_id,updated_by_user_id) " +
                    "values (?,?,?,?,'Completed archive fixture','COMPLETED',?,?,1,false,?,?) returning id",
                Long.class,
                teamId,
                f.categoryId(),
                f.mentor().id(),
                "Completed reminder archive " + UUID.randomUUID(),
                deadline.minusDays(1),
                deadline,
                f.leader().id(),
                f.leader().id()
            )
        );
        long taskId = insertTask(f, projectId, f.leader().id(), deadline, "DONE", false);
        tx.executeWithoutResult(s -> {
            jdbc.update(
                "insert into cf_evaluation(project_id,mentor_id,idea_score,implementation_score,task_score," +
                    "technical_score,presentation_score,total_score,feedback,created_by_user_id,updated_by_user_id) " +
                    "values (?,?,13,27,18,17,14,89,'Accepted archive',?,?)",
                projectId,
                f.mentor().id(),
                f.mentor().id(),
                f.mentor().id()
            );
            jdbc.update(
                "insert into cf_submission_member_snapshot(project_id,submission_number,user_id,source,captured_at) " +
                    "values (?,1,?,'LEADER',now())",
                projectId,
                f.leader().id()
            );
        });
        var closeResponse = mvc
            .perform(
                post("/api/admin/teams/{teamId}/close", teamId)
                    .header("Authorization", f.admin().bearer())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(json.writeValueAsBytes(Map.of("expectedVersion", 0)))
            )
            .andReturn()
            .getResponse();
        assertThat(closeResponse.getStatus()).isEqualTo(200);
        tx.executeWithoutResult(s ->
            jdbc.update(
                "update cf_team set deleted_at=now(),deleted_by_user_id=?,version=version+1 " + "where id=?",
                f.admin().id(),
                teamId
            )
        );
        return new Archive(teamId, projectId, taskId);
    }

    private void assertSystemEvent(
        String targetType,
        long targetId,
        long projectId,
        LocalDate deadline,
        Instant occurredAt,
        Instant availableAt
    ) {
        String key = eventKey(targetType, targetId, deadline);
        assertThat(outboxCount(key)).isEqualTo(1);
        assertThat(
            jdbc.queryForObject(
                "select event_type='DEADLINE_APPROACHING' and object_id=? and project_id=? " + "from cf_outbox_event where event_key=?",
                Boolean.class,
                targetId,
                projectId,
                key
            )
        ).isTrue();
        assertThat(
            jdbc.queryForObject(
                "select payload_json->>'source'='REMINDER_SCHEDULER' and " +
                    "payload_json->>'targetType'=? and payload_json->>'deadline'=? and " +
                    "(payload_json-ARRAY['source','targetType','deadline']::text[])='{}'::jsonb " +
                    "from cf_outbox_event where event_key=?",
                Boolean.class,
                targetType,
                deadline.toString(),
                key
            )
        ).isTrue();
        assertThat(
            jdbc.queryForObject(
                "select created_by_user_id is null and updated_by_user_id is null " + "from cf_outbox_event where event_key=?",
                Boolean.class,
                key
            )
        ).isTrue();
        assertThat(outboxTimestamp("occurred_at", key)).isEqualTo(occurredAt);
        assertThat(outboxTimestamp("available_at", key)).isEqualTo(availableAt);
    }

    private Instant availableAt(String key) {
        return outboxTimestamp("available_at", key);
    }

    private Instant outboxTimestamp(String column, String key) {
        return jdbc.queryForObject("select " + column + " from cf_outbox_event where event_key=?", Timestamp.class, key).toInstant();
    }

    private int outboxCount(String key) {
        return jdbc.queryForObject("select count(*) from cf_outbox_event where event_key=?", Integer.class, key);
    }

    private boolean isPublished(String key) {
        return jdbc.queryForObject("select published_at is not null from cf_outbox_event where event_key=?", Boolean.class, key);
    }

    private void pollUntilPublished(String... eventKeys) {
        for (int attempt = 0; attempt < 20 && !allPublished(eventKeys); attempt++) {
            pollWorker();
        }
        for (String eventKey : eventKeys) {
            assertThat(isPublished(eventKey)).as("outbox event %s is consumed", eventKey).isTrue();
        }
    }

    private boolean allPublished(String... eventKeys) {
        for (String eventKey : eventKeys) {
            if (outboxCount(eventKey) != 1 || !isPublished(eventKey)) return false;
        }
        return true;
    }

    private int notificationCount(String key, long recipientId) {
        return jdbc.queryForObject(
            "select count(*) from cf_notification where event_key=? and recipient_id=? and template_key=?",
            Integer.class,
            key,
            recipientId,
            EVENT_TYPE
        );
    }

    private String deliveryStates(String key, long recipientId) {
        return jdbc.queryForObject(
            "select string_agg(d.channel||':'||d.status,',' order by d.channel) " +
                "from cf_notification_delivery d join cf_notification n on n.id=d.notification_id " +
                "where n.event_key=? and n.recipient_id=? and n.template_key=?",
            String.class,
            key,
            recipientId,
            EVENT_TYPE
        );
    }

    private static String eventKey(String targetType, long targetId, LocalDate deadline) {
        return "deadline:" + targetType + ":" + targetId + ":" + deadline;
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class ClockConfiguration {

        @Bean
        @Primary
        MutableClock reminderSchedulerTestClock() {
            return new MutableClock();
        }
    }

    static final class MutableClock extends Clock {

        private final AtomicReference<Instant> fixed = new AtomicReference<>();

        void set(Instant value) {
            fixed.set(value);
        }

        void useRealtime() {
            fixed.set(null);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return Clock.fixed(instant(), zone);
        }

        @Override
        public Instant instant() {
            Instant value = fixed.get();
            return value == null ? Instant.now() : value;
        }
    }

    private record Archive(long teamId, long projectId, long taskId) {}
}
