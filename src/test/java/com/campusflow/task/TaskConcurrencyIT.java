package com.campusflow.task;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

import com.campusflow.IntegrationTest;
import java.util.Map;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;

@IntegrationTest
@AutoConfigureMockMvc(print = MockMvcPrint.NONE, printOnlyOnFailure = false)
@TestPropertySource(properties = "spring.datasource.hikari.maximum-pool-size=4")
class TaskConcurrencyIT extends TaskTestSupport {
    @org.springframework.beans.factory.annotation.Autowired com.campusflow.repository.UserRepository users;
    @Test
    void sameTaskVersionProducesOneCommittedUpdateAndOneHistorySet() throws Exception {
        Project p = project("IN_PROGRESS");
        long id = task(p, p.leader(), p.leader(), "TODO", "Original");
        try (ExecutorService workers = Executors.newVirtualThreadPerTaskExecutor()) {
            CountDownLatch written = new CountDownLatch(1), release = new CountDownLatch(1);
            Future<?> first = workers.submit(() -> tx.executeWithoutResult(s -> {
                jdbc.execute("set local application_name='cf06-task-winner'");
                assertThat(updateStatus(p.leader(), id, 0, "Winner")).isEqualTo(200);
                written.countDown(); await(release);
            }));
            assertThat(written.await(10, TimeUnit.SECONDS)).isTrue();
            Future<Integer> second = workers.submit(() -> failedRequest("cf06-task-loser", () -> updateStatus(p.leader(), id, 0, "Loser")));
            awaitBlocked("cf06-task-loser", second);
            release.countDown(); first.get(10, TimeUnit.SECONDS);
            assertThat(second.get(10, TimeUnit.SECONDS)).isEqualTo(409);
        }
        assertThat(jdbc.queryForObject("select title from cf_task where id=?", String.class, id)).isEqualTo("Winner");
        assertThat(jdbc.queryForObject("select version from cf_task where id=?", Long.class, id)).isEqualTo(1);
        assertThat(jdbc.queryForList("select event_type from cf_task_history where task_id=? order by id", String.class, id))
            .containsExactly("UPDATED");
        assertThat(jdbc.queryForObject("select count(*) from cf_outbox_event where project_id=? and event_type='TASK_ASSIGNED'",
            Integer.class, p.id())).isZero();
    }

    @Test
    void submitAndTaskCreateSerializeInBothOrders() throws Exception {
        Project p = project("DRAFT");
        try (ExecutorService workers = Executors.newVirtualThreadPerTaskExecutor()) {
            CountDownLatch frozen = new CountDownLatch(1), release = new CountDownLatch(1);
            Future<?> submit = workers.submit(() -> tx.executeWithoutResult(s -> {
                jdbc.execute("set local application_name='cf06-parent-first'");
                assertThat(submitStatus(p.leader(), p.id())).isEqualTo(200);
                frozen.countDown(); await(release);
            }));
            assertThat(frozen.await(10, TimeUnit.SECONDS)).isTrue();
            Future<Integer> create = workers.submit(() -> failedRequest("cf06-child-after-freeze", () -> createStatus(p.leader(), p.id(), p.leader().id())));
            awaitBlocked("cf06-child-after-freeze", create);
            release.countDown(); submit.get(10, TimeUnit.SECONDS);
            assertThat(create.get(10, TimeUnit.SECONDS)).isEqualTo(409);
        }
        assertThat(jdbc.queryForObject("select count(*) from cf_task where project_id=?", Integer.class, p.id())).isZero();
        Project q = project("DRAFT");
        try (ExecutorService workers = Executors.newVirtualThreadPerTaskExecutor()) {
            CountDownLatch created = new CountDownLatch(1), release = new CountDownLatch(1);
            Future<?> child = workers.submit(() -> tx.executeWithoutResult(s -> {
                jdbc.execute("set local application_name='cf06-child-first'");
                assertThat(createStatus(q.leader(), q.id(), q.leader().id())).isEqualTo(201);
                created.countDown(); await(release);
            }));
            assertThat(created.await(10, TimeUnit.SECONDS)).isTrue();
            Future<?> submit = workers.submit(() -> tx.executeWithoutResult(s -> {
                jdbc.execute("set local application_name='cf06-parent-after-child'");
                assertThat(submitStatus(q.leader(), q.id())).isEqualTo(200);
            }));
            awaitBlocked("cf06-parent-after-child", submit);
            release.countDown(); child.get(10, TimeUnit.SECONDS); submit.get(10, TimeUnit.SECONDS);
        }
        assertThat(jdbc.queryForObject("select count(*) from cf_task where project_id=?", Integer.class, q.id())).isEqualTo(1);
        assertThat(jdbc.queryForObject("select status from cf_project where id=?", String.class, q.id())).isEqualTo("SUBMITTED");
    }

    @Test
    void candidateBlockVersusAssignmentSerializesInBothOrders() throws Exception {
        Project p = project("IN_PROGRESS");
        long id = task(p, p.leader(), p.leader(), "TODO", "Assign");
        Session adminAccount = session("ROLE_ADMIN");
        try (ExecutorService workers = Executors.newVirtualThreadPerTaskExecutor()) {
            CountDownLatch blocked = new CountDownLatch(1), release = new CountDownLatch(1);
            Future<?> admin = workers.submit(() -> tx.executeWithoutResult(s -> {
                jdbc.execute("set local application_name='cf06-block-first'");
                assertThat(adminBlockStatus(adminAccount, p.member(), 0)).isEqualTo(200);
                blocked.countDown(); await(release);
            }));
            assertThat(blocked.await(10, TimeUnit.SECONDS)).isTrue();
            Future<Integer> assign = workers.submit(() -> failedRequest("cf06-assign-after-block", () -> {
                users.findOneWithAuthoritiesById(p.member().id()).orElseThrow();
                return assignStatus(p.leader(), id, p.member().id(), 0);
            }));
            awaitBlocked("cf06-assign-after-block", assign);
            release.countDown(); admin.get(10, TimeUnit.SECONDS);
            assertThat(assign.get(10, TimeUnit.SECONDS)).isEqualTo(409);
        }
        assertThat(jdbc.queryForObject("select assignee_id from cf_task where id=?", Long.class, id)).isEqualTo(p.leader().id());
        assertThat(jdbc.queryForObject("select count(*) from cf_task_history where task_id=?", Integer.class, id)).isZero();
        Project q = project("IN_PROGRESS");
        long other = task(q, q.leader(), q.leader(), "TODO", "Assign first");
        try (ExecutorService workers = Executors.newVirtualThreadPerTaskExecutor()) {
            CountDownLatch assigned = new CountDownLatch(1), release = new CountDownLatch(1);
            Future<?> assign = workers.submit(() -> tx.executeWithoutResult(s -> {
                jdbc.execute("set local application_name='cf06-assign-first'");
                assertThat(assignStatus(q.leader(), other, q.member().id(), 0)).isEqualTo(200);
                assigned.countDown(); await(release);
            }));
            assertThat(assigned.await(10, TimeUnit.SECONDS)).isTrue();
            Future<?> admin = workers.submit(() -> tx.executeWithoutResult(s -> {
                jdbc.execute("set local application_name='cf06-block-after-assign'");
                assertThat(adminBlockStatus(adminAccount, q.member(), 0)).isEqualTo(200);
            }));
            awaitBlocked("cf06-block-after-assign", admin);
            release.countDown(); assign.get(10, TimeUnit.SECONDS); admin.get(10, TimeUnit.SECONDS);
        }
        assertThat(jdbc.queryForObject("select assignee_id from cf_task where id=?", Long.class, other)).isEqualTo(q.member().id());
        assertThat(jdbc.queryForObject("select count(*) from cf_task_history where task_id=? and event_type='ASSIGNED'",
            Integer.class, other)).isEqualTo(1);
    }

    @Test
    void actorBlockAndTaskWriteSerializeInBothOrders() throws Exception {
        Session admin = session("ROLE_ADMIN");
        Project p = project("IN_PROGRESS");
        long id = task(p, p.leader(), p.leader(), "TODO", "Actor block");
        try (ExecutorService workers = Executors.newVirtualThreadPerTaskExecutor()) {
            CountDownLatch blocked = new CountDownLatch(1), release = new CountDownLatch(1);
            Future<?> accountFirst = workers.submit(() -> tx.executeWithoutResult(s -> {
                jdbc.execute("set local application_name='cf06-actor-block-first'");
                assertThat(adminBlockStatus(admin, p.leader(), 0)).isEqualTo(200);
                blocked.countDown(); await(release);
            }));
            assertThat(blocked.await(10, TimeUnit.SECONDS)).isTrue();
            Future<Integer> lateWrite = workers.submit(() -> failedRequest("cf06-write-after-actor-block", () -> {
                users.findOneWithAuthoritiesById(p.leader().id()).orElseThrow();
                return updateStatus(p.leader(), id, 0, "Forbidden");
            }));
            awaitBlocked("cf06-write-after-actor-block", lateWrite);
            release.countDown(); accountFirst.get(10, TimeUnit.SECONDS);
            assertThat(lateWrite.get(10, TimeUnit.SECONDS)).isEqualTo(401);
        }
        assertThat(jdbc.queryForObject("select title from cf_task where id=?", String.class, id)).isEqualTo("Actor block");
        assertThat(jdbc.queryForObject("select count(*) from cf_task_history where task_id=?", Integer.class, id)).isZero();
        Project q = project("IN_PROGRESS");
        long other = task(q, q.leader(), q.leader(), "TODO", "Actor writes first");
        try (ExecutorService workers = Executors.newVirtualThreadPerTaskExecutor()) {
            CountDownLatch written = new CountDownLatch(1), release = new CountDownLatch(1);
            Future<?> first = workers.submit(() -> tx.executeWithoutResult(s -> {
                jdbc.execute("set local application_name='cf06-actor-write-first'");
                assertThat(updateStatus(q.leader(), other, 0, "Committed")).isEqualTo(200);
                written.countDown(); await(release);
            }));
            assertThat(written.await(10, TimeUnit.SECONDS)).isTrue();
            Future<?> lateBlock = workers.submit(() -> tx.executeWithoutResult(s -> {
                jdbc.execute("set local application_name='cf06-actor-block-after-write'");
                assertThat(adminBlockStatus(admin, q.leader(), 0)).isEqualTo(200);
            }));
            awaitBlocked("cf06-actor-block-after-write", lateBlock);
            release.countDown(); first.get(10, TimeUnit.SECONDS); lateBlock.get(10, TimeUnit.SECONDS);
        }
        assertThat(jdbc.queryForObject("select title from cf_task where id=?", String.class, other)).isEqualTo("Committed");
        assertThat(jdbc.queryForObject("select count(*) from cf_task_history where task_id=? and event_type='UPDATED'",
            Integer.class, other)).isEqualTo(1);
    }

    @Test
    void realParentDeadlineShrinkSerializesWithTaskCreateAndUpdate() throws Exception {
        Project p = project("DRAFT");
        try (ExecutorService workers = Executors.newVirtualThreadPerTaskExecutor()) {
            CountDownLatch shrunk = new CountDownLatch(1), release = new CountDownLatch(1);
            Future<?> first = workers.submit(() -> tx.executeWithoutResult(s -> {
                jdbc.execute("set local application_name='cf06-shrink-first'");
                assertThat(shrinkStatus(p.leader(), p.id(), "2026-10-20")).isEqualTo(200);
                shrunk.countDown(); await(release);
            }));
            assertThat(shrunk.await(10, TimeUnit.SECONDS)).isTrue();
            Future<Integer> create = workers.submit(() -> failedRequest("cf06-create-after-shrink", () -> createStatus(p.leader(), p.id(), p.leader().id())));
            awaitBlocked("cf06-create-after-shrink", create);
            release.countDown(); first.get(10, TimeUnit.SECONDS);
            assertThat(create.get(10, TimeUnit.SECONDS)).isEqualTo(409);
        }
        assertThat(jdbc.queryForObject("select count(*) from cf_task where project_id=?", Integer.class, p.id())).isZero();
        Project q = project("DRAFT");
        try (ExecutorService workers = Executors.newVirtualThreadPerTaskExecutor()) {
            CountDownLatch created = new CountDownLatch(1), release = new CountDownLatch(1);
            Future<?> first = workers.submit(() -> tx.executeWithoutResult(s -> {
                jdbc.execute("set local application_name='cf06-create-before-shrink'");
                assertThat(createStatus(q.leader(), q.id(), q.leader().id())).isEqualTo(201);
                created.countDown(); await(release);
            }));
            assertThat(created.await(10, TimeUnit.SECONDS)).isTrue();
            Future<Integer> shrink = workers.submit(() -> failedRequest("cf06-shrink-after-create", () -> shrinkStatus(q.leader(), q.id(), "2026-10-20")));
            awaitBlocked("cf06-shrink-after-create", shrink);
            release.countDown(); first.get(10, TimeUnit.SECONDS);
            assertThat(shrink.get(10, TimeUnit.SECONDS)).isEqualTo(409);
        }
        assertThat(jdbc.queryForObject("select deadline from cf_project where id=?", java.sql.Date.class, q.id()).toLocalDate()).isEqualTo(java.time.LocalDate.parse("2026-12-31"));
        Project r = project("DRAFT");
        long existing = task(r, r.leader(), r.leader(), "TODO", "Short deadline");
        tx.executeWithoutResult(s -> jdbc.update("update cf_task set deadline='2026-10-10' where id=?", existing));
        try (ExecutorService workers = Executors.newVirtualThreadPerTaskExecutor()) {
            CountDownLatch shrunk = new CountDownLatch(1), release = new CountDownLatch(1);
            Future<?> first = workers.submit(() -> tx.executeWithoutResult(s -> {
                jdbc.execute("set local application_name='cf06-update-shrink-first'");
                assertThat(shrinkStatus(r.leader(), r.id(), "2026-10-20")).isEqualTo(200);
                shrunk.countDown(); await(release);
            }));
            assertThat(shrunk.await(10, TimeUnit.SECONDS)).isTrue();
            Future<Integer> late = workers.submit(() -> failedRequest("cf06-update-after-shrink", () -> updateStatus(r.leader(), existing, 0, "Beyond parent")));
            awaitBlocked("cf06-update-after-shrink", late);
            release.countDown(); first.get(10, TimeUnit.SECONDS);
            assertThat(late.get(10, TimeUnit.SECONDS)).isEqualTo(409);
        }
        assertThat(jdbc.queryForObject("select count(*) from cf_task_history where task_id=?", Integer.class, existing)).isZero();
        Project u = project("DRAFT");
        long updating = task(u, u.leader(), u.leader(), "TODO", "Update first");
        tx.executeWithoutResult(s -> jdbc.update("update cf_task set deadline='2026-10-10' where id=?", updating));
        try (ExecutorService workers = Executors.newVirtualThreadPerTaskExecutor()) {
            CountDownLatch changed = new CountDownLatch(1), release = new CountDownLatch(1);
            Future<?> first = workers.submit(() -> tx.executeWithoutResult(s -> {
                jdbc.execute("set local application_name='cf06-child-update-first'");
                assertThat(updateStatus(u.leader(), updating, 0, "Longer")).isEqualTo(200);
                changed.countDown(); await(release);
            }));
            assertThat(changed.await(10, TimeUnit.SECONDS)).isTrue();
            Future<Integer> shrink = workers.submit(() -> failedRequest("cf06-shrink-after-update", () -> shrinkStatus(u.leader(), u.id(), "2026-10-20")));
            awaitBlocked("cf06-shrink-after-update", shrink);
            release.countDown(); first.get(10, TimeUnit.SECONDS);
            assertThat(shrink.get(10, TimeUnit.SECONDS)).isEqualTo(409);
        }
        assertThat(jdbc.queryForObject("select deadline from cf_project where id=?", java.sql.Date.class, u.id()).toLocalDate())
            .isEqualTo(java.time.LocalDate.parse("2026-12-31"));
        assertThat(jdbc.queryForObject("select count(*) from cf_task_history where task_id=? and event_type='UPDATED'",
            Integer.class, updating)).isEqualTo(1);
    }

    private int shrinkStatus(Session leader, long project, String deadline) {
        try {
            long category = jdbc.queryForObject("select category_id from cf_project where id=?", Long.class, project);
            return mvc.perform(put("/api/projects/{id}", project).header("Authorization", leader.bearer())
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of(
                    "title", "Task project", "description", "Description", "categoryId", category,
                    "startDate", "2026-10-01", "deadline", deadline, "expectedVersion", 0))))
                .andReturn().getResponse().getStatus();
        } catch (Exception e) { throw new RuntimeException(e); }
    }
    private int submitStatus(Session leader, long project) {
        try { return mvc.perform(post("/api/projects/{id}/actions/submit", project)
            .header("Authorization", leader.bearer()).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsBytes(Map.of("expectedVersion", 0))))
            .andReturn().getResponse().getStatus(); }
        catch (Exception e) { throw new RuntimeException(e); }
    }
    private int adminBlockStatus(Session admin, Session target, long version) {
        try {
            String email = jdbc.queryForObject("select email from jhi_user where id=?", String.class, target.id());
            return mvc.perform(put("/api/admin/users/{id}", target.id()).header("Authorization", admin.bearer())
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of(
                    "firstName", "Task", "lastName", "Tester", "email", email,
                    "role", "STUDENT", "preferredLocale", "en", "enabled", false, "expectedVersion", version))))
                .andReturn().getResponse().getStatus();
        } catch (Exception e) { throw new RuntimeException(e); }
    }
    private int updateStatus(Session actor, long id, long version, String title) {
        try {
            Map<String,Object> request = new java.util.HashMap<>(update(actor.id(), version)); request.put("title", title);
            return mvc.perform(put("/api/tasks/{id}", id).header("Authorization", actor.bearer())
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(request)))
                .andReturn().getResponse().getStatus();
        } catch (Exception e) { throw new RuntimeException(e); }
    }
    private int createStatus(Session actor, long project, long assignee) {
        try { return mvc.perform(post("/api/tasks").header("Authorization", actor.bearer())
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(draft(project, assignee))))
            .andReturn().getResponse().getStatus(); }
        catch (Exception e) { throw new RuntimeException(e); }
    }
    private int assignStatus(Session actor, long id, long assignee, long version) {
        try { return mvc.perform(put("/api/tasks/{id}/assignee", id).header("Authorization", actor.bearer())
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of("assigneeId", assignee,
                "expectedVersion", version)))).andReturn().getResponse().getStatus(); }
        catch (Exception e) { throw new RuntimeException(e); }
    }
    private int failedRequest(String applicationName, java.util.function.IntSupplier operation) {
        java.util.concurrent.atomic.AtomicInteger status = new java.util.concurrent.atomic.AtomicInteger(-1);
        try {
            tx.executeWithoutResult(s -> {
                jdbc.execute("set local application_name='" + applicationName + "'");
                status.set(operation.getAsInt());
            });
        } catch (org.springframework.transaction.UnexpectedRollbackException ex) {
            if (status.get() < 400) throw ex;
        }
        return status.get();
    }
    private void awaitBlocked(String name, Future<?> operation) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (System.nanoTime() < deadline) {
            Boolean blocked = jdbc.queryForObject("select exists(select 1 from pg_stat_activity where application_name=? " +
                "and wait_event_type='Lock')", Boolean.class, name);
            if (Boolean.TRUE.equals(blocked)) return;
            if (operation.isDone()) fail("Operation completed before expected lock wait: " + name);
            Thread.sleep(25);
        }
        fail("Expected lock wait: " + name + " activity=" + jdbc.queryForList("select application_name,state,wait_event_type " +
            "from pg_stat_activity where datname=current_database()"));
    }
    private static void await(CountDownLatch latch) {
        try { if (!latch.await(10, TimeUnit.SECONDS)) throw new AssertionError("barrier timeout"); }
        catch (InterruptedException e) { Thread.currentThread().interrupt(); throw new AssertionError(e); }
    }
}
