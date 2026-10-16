package com.campusflow.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import com.campusflow.project.ProjectWriteGuard;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MvcResult;

@TestPropertySource(properties = "spring.datasource.hikari.maximum-pool-size=8")
class NotificationLockOrderIT extends NotificationTestSupport {

    @Autowired NotificationEventProcessor processor;
    @Autowired ProjectWriteGuard writes;

    @Test
    void assignmentDeliveryAndTaskReassignmentUseADeadlockFreeParentBeforeUserOrder() throws Exception {
        Fixture fixture = fixture("IN_PROGRESS");
        long taskId = createTask(fixture, fixture.leader());
        long originalOutboxId = taskAssignmentOutboxId(taskId, fixture.leader().id());

        AtomicInteger writerPid = new AtomicInteger();
        CountDownLatch projectLocked = new CountDownLatch(1);
        CountDownLatch allowReassignment = new CountDownLatch(1);

        try (ExecutorService threads = Executors.newFixedThreadPool(2)) {
            Future<?> writer = threads.submit(() -> tx.executeWithoutResult(status -> {
                jdbc.execute("set local application_name='cf12-lock-writer'");
                writerPid.set(jdbc.queryForObject("select pg_backend_pid()", Integer.class));
                writes.lockProject(fixture.projectId());
                projectLocked.countDown();
                await(allowReassignment);

                MvcResult response;
                try {
                    response = mvc.perform(put("/api/tasks/{taskId}/assignee", taskId)
                        .header("Authorization", fixture.leader().bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsBytes(Map.of(
                            "assigneeId", fixture.member().id(), "expectedVersion", 0))))
                        .andReturn();
                } catch (Exception failure) {
                    throw new AssertionError("Reassignment API failed inside the writer transaction", failure);
                }
                assertThat(response.getResponse().getStatus()).isEqualTo(200);
            }));

            Future<Boolean> notificationWorker = null;
            try {
                assertThat(projectLocked.await(10, TimeUnit.SECONDS))
                    .as("writer holds the normal Team → Project locks before reassignment")
                    .isTrue();

                notificationWorker = threads.submit(() -> processor.processOne(originalOutboxId));
                awaitProcessorBlockedByWriter(writerPid.get(), notificationWorker);

                // At this point PostgreSQL reports the processor itself waiting on this writer.
                // Releasing the API call deterministically builds the formerly live lock cycle.
                allowReassignment.countDown();
                writer.get(15, TimeUnit.SECONDS);
                assertThat(notificationWorker.get(15, TimeUnit.SECONDS)).isTrue();
            } finally {
                allowReassignment.countDown();
                if (notificationWorker != null && !notificationWorker.isDone()) {
                    notificationWorker.get(15, TimeUnit.SECONDS);
                }
            }
        }

        assertThat(jdbc.queryForObject("select assignee_id from cf_task where id=?", Long.class, taskId))
            .isEqualTo(fixture.member().id());
        assertThat(jdbc.queryForObject("select version from cf_task where id=?", Long.class, taskId)).isEqualTo(1);
        assertThat(jdbc.queryForList("select event_type from cf_task_history where task_id=? order by id",
            String.class, taskId)).containsExactly("CREATED", "ASSIGNED", "ASSIGNED");

        List<Long> assignmentOutboxIds = taskAssignmentOutboxIds(taskId);
        assertThat(assignmentOutboxIds).hasSize(2).first().isEqualTo(originalOutboxId);
        long reassignmentOutboxId = assignmentOutboxIds.get(1);
        assertThat(processor.processOne(reassignmentOutboxId)).isTrue();

        assertThat(jdbc.queryForObject("select published_at is not null from cf_outbox_event where id=?",
            Boolean.class, originalOutboxId)).isTrue();
        assertThat(jdbc.queryForObject("select published_at is not null from cf_outbox_event where id=?",
            Boolean.class, reassignmentOutboxId)).isTrue();
        assertThat(jdbc.queryForObject("select count(*) from cf_notification where outbox_event_id=?",
            Integer.class, originalOutboxId)).isZero();

        List<Map<String, Object>> notices = jdbc.queryForList("select recipient_id,outbox_event_id,object_id " +
            "from cf_notification where project_id=? and template_key='TASK_ASSIGNED'", fixture.projectId());
        assertThat(notices).hasSize(1);
        assertThat(((Number) notices.get(0).get("recipient_id")).longValue()).isEqualTo(fixture.member().id());
        assertThat(((Number) notices.get(0).get("outbox_event_id")).longValue()).isEqualTo(reassignmentOutboxId);
        assertThat(notificationCount(fixture.leader().id())).isZero();
        assertThat(notificationCount(fixture.member().id())).isEqualTo(1);
    }

    private long taskAssignmentOutboxId(long taskId, long assigneeId) {
        return jdbc.queryForObject("select o.id from cf_outbox_event o join cf_task_history h on h.id=o.object_id " +
            "where h.task_id=? and h.event_type='ASSIGNED' and h.new_assignee_id=? and o.event_type='TASK_ASSIGNED' " +
            "order by h.id limit 1", Long.class, taskId, assigneeId);
    }

    private List<Long> taskAssignmentOutboxIds(long taskId) {
        return jdbc.queryForList("select o.id from cf_outbox_event o join cf_task_history h on h.id=o.object_id " +
            "where h.task_id=? and h.event_type='ASSIGNED' and o.event_type='TASK_ASSIGNED' order by h.id",
            Long.class, taskId);
    }

    private void awaitProcessorBlockedByWriter(int writerBackendPid, Future<?> worker) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (System.nanoTime() < deadline) {
            Boolean blocked = jdbc.queryForObject("select exists (select 1 from pg_stat_activity a " +
                "where a.datname=current_database() and a.pid<>pg_backend_pid() and a.pid<>?::integer " +
                "and a.state='active' and a.wait_event_type='Lock' " +
                "and ?::integer=any(pg_blocking_pids(a.pid)) " +
                "and (lower(a.query) like '%insert into cf_notification%' " +
                "or lower(a.query) like '%from cf_team%' or lower(a.query) like '%from cf_project%'))",
                Boolean.class, writerBackendPid, writerBackendPid);
            if (Boolean.TRUE.equals(blocked)) return;
            if (worker.isDone()) {
                worker.get(1, TimeUnit.SECONDS);
                throw new AssertionError("Notification processor completed before the expected PostgreSQL lock wait");
            }
            Thread.sleep(10);
        }
        throw new AssertionError("Notification processor never waited on the writer; activity=" +
            jdbc.queryForList("select pid,application_name,state,wait_event_type,wait_event,left(query,180) query " +
                "from pg_stat_activity where datname=current_database()"));
    }

    private static void await(CountDownLatch latch) {
        try {
            if (!latch.await(10, TimeUnit.SECONDS)) throw new AssertionError("Writer barrier timed out");
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new AssertionError("Interrupted while waiting for the writer barrier", interrupted);
        }
    }
}
