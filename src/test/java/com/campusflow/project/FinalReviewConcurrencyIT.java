package com.campusflow.project;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

import com.campusflow.IntegrationTest;
import com.campusflow.repository.UserRepository;
import java.util.Map;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.IntSupplier;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;

@IntegrationTest
@AutoConfigureMockMvc(print = MockMvcPrint.NONE, printOnlyOnFailure = false)
@TestPropertySource(properties = "spring.datasource.hikari.maximum-pool-size=6")
class FinalReviewConcurrencyIT extends FinalReviewTestSupport {
    @Autowired UserRepository users;

    @Test
    void adminBlockAndUnblockBeforeSubmitUseFreshSnapshotAfterUserWait() throws Exception {
        for (boolean enableAfterWait : new boolean[] {false, true}) {
            Fixture f = startedProject(true);
            task(f, "DONE");
            if (enableAfterWait) assertThat(adminEnabled(f, f.member(), false)).isEqualTo(200);
            long memberVersion = userVersion(f.member());
            long projectVersion = version(f);
            try (ExecutorService workers = Executors.newVirtualThreadPerTaskExecutor()) {
                CountDownLatch changed = new CountDownLatch(1), release = new CountDownLatch(1);
                Future<?> admin = workers.submit(() -> tx.executeWithoutResult(s -> {
                    jdbc.execute("set local application_name='cf09-admin-first'");
                    assertThat(adminEnabled(f, f.member(), enableAfterWait, memberVersion)).isEqualTo(200);
                    changed.countDown(); await(release);
                }));
                assertThat(changed.await(10, TimeUnit.SECONDS)).isTrue();
                Future<Integer> submit = workers.submit(() -> requestInTransaction("cf09-submit-after-admin",
                    () -> submitStatus(f, projectVersion)));
                awaitBlocked("cf09-submit-after-admin", submit);
                release.countDown(); admin.get(10, TimeUnit.SECONDS);
                assertThat(submit.get(10, TimeUnit.SECONDS)).isEqualTo(200);
            }
            assertThat(snapshotUserIds(f)).contains(f.leader().id());
            if (enableAfterWait) assertThat(snapshotUserIds(f)).contains(f.member().id());
            else assertThat(snapshotUserIds(f)).doesNotContain(f.member().id());
            assertThat(jdbc.queryForObject("select submission_number from cf_project where id=?", Integer.class, f.id())).isEqualTo(1);
            assertThat(count("cf_submission_member_snapshot", f.id())).isEqualTo(enableAfterWait ? 2 : 1);
        }
    }

    @Test
    void submitBeforeAdminBlockOrUnblockKeepsCommittedHistoricalComposition() throws Exception {
        for (boolean enableAfterSubmit : new boolean[] {false, true}) {
            Fixture f = startedProject(true);
            task(f, "DONE");
            if (enableAfterSubmit) assertThat(adminEnabled(f, f.member(), false)).isEqualTo(200);
            long memberVersion = userVersion(f.member());
            long projectVersion = version(f);
            try (ExecutorService workers = Executors.newVirtualThreadPerTaskExecutor()) {
                CountDownLatch submitted = new CountDownLatch(1), release = new CountDownLatch(1);
                Future<?> submit = workers.submit(() -> tx.executeWithoutResult(s -> {
                    jdbc.execute("set local application_name='cf09-submit-first'");
                    assertThat(submitStatus(f, projectVersion)).isEqualTo(200);
                    submitted.countDown(); await(release);
                }));
                assertThat(submitted.await(10, TimeUnit.SECONDS)).isTrue();
                Future<Integer> admin = workers.submit(() -> requestInTransaction("cf09-admin-after-submit",
                    () -> adminEnabled(f, f.member(), enableAfterSubmit, memberVersion)));
                awaitBlocked("cf09-admin-after-submit", admin);
                release.countDown(); submit.get(10, TimeUnit.SECONDS);
                assertThat(admin.get(10, TimeUnit.SECONDS)).isEqualTo(200);
            }
            assertThat(snapshotUserIds(f)).contains(f.leader().id());
            if (enableAfterSubmit) assertThat(snapshotUserIds(f)).doesNotContain(f.member().id());
            else assertThat(snapshotUserIds(f)).contains(f.member().id());
            assertThat(count("cf_submission_member_snapshot", f.id())).isEqualTo(enableAfterSubmit ? 1 : 2);
        }
    }

    @Test
    void actorBlockBeforeSubmitInvalidatesWarmedLeaderAfterWait() throws Exception {
        Fixture f = startedProject(false);
        task(f, "DONE");
        long projectVersion = version(f);
        try (ExecutorService workers = Executors.newVirtualThreadPerTaskExecutor()) {
            CountDownLatch blocked = new CountDownLatch(1), release = new CountDownLatch(1);
            Future<?> admin = workers.submit(() -> tx.executeWithoutResult(s -> {
                jdbc.execute("set local application_name='cf09-block-leader-first'");
                assertThat(adminEnabled(f, f.leader(), false)).isEqualTo(200);
                blocked.countDown(); await(release);
            }));
            assertThat(blocked.await(10, TimeUnit.SECONDS)).isTrue();
            Future<Integer> submit = workers.submit(() -> requestInTransaction("cf09-submit-after-leader-block", () -> {
                users.findOneWithAuthoritiesById(f.leader().id()).orElseThrow();
                return submitStatus(f, projectVersion);
            }));
            awaitBlocked("cf09-submit-after-leader-block", submit);
            release.countDown(); admin.get(10, TimeUnit.SECONDS);
            assertThat(submit.get(10, TimeUnit.SECONDS)).isEqualTo(401);
        }
        assertThat(count("cf_submission_member_snapshot", f.id())).isZero();
        assertThat(jdbc.queryForObject("select submission_number from cf_project where id=?", Integer.class, f.id())).isZero();
        assertThat(jdbc.queryForObject("select count(*) from cf_project_history where project_id=? and event_type='FINAL_SUBMITTED'",
            Integer.class, f.id())).isZero();
    }

    @Test
    void successfulSubmitFreezesLateTaskCreateAndMemberAdd() throws Exception {
        for (boolean memberAdd : new boolean[] {false, true}) {
            Fixture f = startedProject(false);
            task(f, "DONE");
            long projectVersion = version(f);
            try (ExecutorService workers = Executors.newVirtualThreadPerTaskExecutor()) {
                CountDownLatch submitted = new CountDownLatch(1), release = new CountDownLatch(1);
                Future<?> first = workers.submit(() -> tx.executeWithoutResult(s -> {
                    jdbc.execute("set local application_name='cf09-freeze-first'");
                    assertThat(submitStatus(f, projectVersion)).isEqualTo(200);
                    submitted.countDown(); await(release);
                }));
                assertThat(submitted.await(10, TimeUnit.SECONDS)).isTrue();
                Future<Integer> late = workers.submit(() -> requestInTransaction("cf09-late-aggregate", () ->
                    memberAdd ? addMemberStatus(f, projectVersion + 1) : createTaskStatus(f)));
                awaitBlocked("cf09-late-aggregate", late);
                release.countDown(); first.get(10, TimeUnit.SECONDS);
                assertThat(late.get(10, TimeUnit.SECONDS)).isEqualTo(409);
            }
            assertThat(jdbc.queryForObject("select status from cf_project where id=?", String.class, f.id())).isEqualTo("REVIEW");
            assertThat(count("cf_submission_member_snapshot", f.id())).isEqualTo(1);
            assertThat(jdbc.queryForObject("select count(*) from cf_task where project_id=? and deleted_at is null", Integer.class, f.id()))
                .isEqualTo(1);
            assertThat(jdbc.queryForObject("select count(*) from cf_project_member where project_id=?", Integer.class, f.id()))
                .isZero();
        }
    }

    @Test
    void childCreateBeforeSubmitIsSeenAndRejectsIncompleteAggregate() throws Exception {
        Fixture f = startedProject(false);
        task(f, "DONE");
        long projectVersion = version(f);
        try (ExecutorService workers = Executors.newVirtualThreadPerTaskExecutor()) {
            CountDownLatch created = new CountDownLatch(1), release = new CountDownLatch(1);
            Future<?> first = workers.submit(() -> tx.executeWithoutResult(s -> {
                jdbc.execute("set local application_name='cf09-child-first'");
                assertThat(createTaskStatus(f)).isEqualTo(201);
                created.countDown(); await(release);
            }));
            assertThat(created.await(10, TimeUnit.SECONDS)).isTrue();
            Future<Integer> submit = workers.submit(() -> requestInTransaction("cf09-submit-after-child",
                () -> submitStatus(f, projectVersion)));
            awaitBlocked("cf09-submit-after-child", submit);
            release.countDown(); first.get(10, TimeUnit.SECONDS);
            assertThat(submit.get(10, TimeUnit.SECONDS)).isEqualTo(409);
        }
        assertThat(jdbc.queryForObject("select status from cf_project where id=?", String.class, f.id())).isEqualTo("IN_PROGRESS");
        assertThat(jdbc.queryForObject("select count(*) from cf_task where project_id=? and status='TODO'", Integer.class, f.id()))
            .isEqualTo(1);
        assertThat(count("cf_submission_member_snapshot", f.id())).isZero();
    }

    @Test
    void memberAddBeforeSubmitRequiresFreshProjectVersionAndEntersSnapshot() throws Exception {
        Fixture f = startedProject(false);
        task(f, "DONE");
        long initialVersion = version(f);
        try (ExecutorService workers = Executors.newVirtualThreadPerTaskExecutor()) {
            CountDownLatch added = new CountDownLatch(1), release = new CountDownLatch(1);
            Future<?> first = workers.submit(() -> tx.executeWithoutResult(s -> {
                jdbc.execute("set local application_name='cf09-member-first'");
                assertThat(addMemberStatus(f, initialVersion)).isEqualTo(201);
                added.countDown(); await(release);
            }));
            assertThat(added.await(10, TimeUnit.SECONDS)).isTrue();
            Future<Integer> stale = workers.submit(() -> requestInTransaction("cf09-submit-after-member",
                () -> submitStatus(f, initialVersion)));
            awaitBlocked("cf09-submit-after-member", stale);
            release.countDown(); first.get(10, TimeUnit.SECONDS);
            assertThat(stale.get(10, TimeUnit.SECONDS)).isEqualTo(409);
        }
        assertThat(count("cf_submission_member_snapshot", f.id())).isZero();
        assertThat(version(f)).isEqualTo(initialVersion + 1);
        assertThat(submitStatus(f, version(f))).isEqualTo(200);
        assertThat(snapshotUserIds(f)).containsExactlyInAnyOrder(f.leader().id(), f.member().id());
        assertThat(count("cf_submission_member_snapshot", f.id())).isEqualTo(2);
    }

    @Test
    void successfulSubmitFreezesLegalReopenAndCompletedMilestoneEditOrDelete() throws Exception {
        for (String action : new String[] {"task-reopen", "milestone-edit", "milestone-delete"}) {
            Fixture f = startedProject(false);
            long taskId = task(f, "DONE"), milestoneId = milestone(f, "COMPLETED");
            long projectVersion = version(f);
            try (ExecutorService workers = Executors.newVirtualThreadPerTaskExecutor()) {
                CountDownLatch submitted = new CountDownLatch(1), release = new CountDownLatch(1);
                Future<?> first = workers.submit(() -> tx.executeWithoutResult(s -> {
                    jdbc.execute("set local application_name='cf09-final-freeze-first'");
                    assertThat(submitStatus(f, projectVersion)).isEqualTo(200);
                    submitted.countDown(); await(release);
                }));
                assertThat(submitted.await(10, TimeUnit.SECONDS)).isTrue();
                Future<Integer> late = workers.submit(() -> requestInTransaction("cf09-late-legal-child",
                    () -> legalChildStatus(f, action, taskId, milestoneId)));
                awaitBlocked("cf09-late-legal-child", late);
                release.countDown(); first.get(10, TimeUnit.SECONDS);
                assertThat(late.get(10, TimeUnit.SECONDS)).as(action).isEqualTo(409);
            }
            assertThat(jdbc.queryForObject("select status from cf_task where id=?", String.class, taskId)).isEqualTo("DONE");
            assertThat(jdbc.queryForObject("select status from cf_milestone where id=?", String.class, milestoneId))
                .isEqualTo("COMPLETED");
            assertThat(jdbc.queryForObject("select count(*) from cf_task_history where task_id=?", Integer.class, taskId))
                .isZero();
            assertThat(jdbc.queryForObject("select count(*) from cf_milestone_history where milestone_id=?",
                Integer.class, milestoneId)).isZero();
        }
    }

    @Test
    void concurrentAcceptCreatesExactlyOneEvaluationHistoryAndEvent() throws Exception {
        Fixture f = startedProject(false);
        task(f, "DONE");
        assertThat(submitStatus(f, version(f))).isEqualTo(200);
        long reviewVersion = version(f);
        try (ExecutorService workers = Executors.newVirtualThreadPerTaskExecutor()) {
            CountDownLatch accepted = new CountDownLatch(1), release = new CountDownLatch(1);
            Future<?> first = workers.submit(() -> tx.executeWithoutResult(s -> {
                jdbc.execute("set local application_name='cf09-accept-first'");
                assertThat(acceptStatus(f, f.mentor(), reviewVersion)).isEqualTo(200);
                accepted.countDown(); await(release);
            }));
            assertThat(accepted.await(10, TimeUnit.SECONDS)).isTrue();
            Future<Integer> second = workers.submit(() -> requestInTransaction("cf09-accept-after-first",
                () -> acceptStatus(f, f.mentor(), reviewVersion)));
            awaitBlocked("cf09-accept-after-first", second);
            release.countDown(); first.get(10, TimeUnit.SECONDS);
            assertThat(second.get(10, TimeUnit.SECONDS)).isEqualTo(409);
        }
        assertThat(jdbc.queryForObject("select status from cf_project where id=?", String.class, f.id())).isEqualTo("COMPLETED");
        assertThat(count("cf_evaluation", f.id())).isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from cf_project_history where project_id=? and event_type='COMPLETED'",
            Integer.class, f.id())).isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from cf_outbox_event where project_id=? and event_type='EVALUATION_RECEIVED'",
            Integer.class, f.id())).isEqualTo(1);
    }

    @Test
    void mentorReplacementBeforeAcceptInvalidatesOldMentorAfterProjectWait() throws Exception {
        Fixture f = startedProject(false);
        task(f, "DONE");
        assertThat(submitStatus(f, version(f))).isEqualTo(200);
        Session replacement = session(com.campusflow.domain.enumeration.GlobalRole.MENTOR);
        long reviewVersion = version(f);
        try (ExecutorService workers = Executors.newVirtualThreadPerTaskExecutor()) {
            CountDownLatch replaced = new CountDownLatch(1), release = new CountDownLatch(1);
            Future<?> first = workers.submit(() -> tx.executeWithoutResult(s -> {
                jdbc.execute("set local application_name='cf09-replace-first'");
                assertThat(assignMentorStatus(f, replacement, reviewVersion)).isEqualTo(200);
                replaced.countDown(); await(release);
            }));
            assertThat(replaced.await(10, TimeUnit.SECONDS)).isTrue();
            Future<Integer> old = workers.submit(() -> requestInTransaction("cf09-old-mentor-after-replace",
                () -> acceptStatus(f, f.mentor(), reviewVersion)));
            awaitBlocked("cf09-old-mentor-after-replace", old);
            release.countDown(); first.get(10, TimeUnit.SECONDS);
            assertThat(old.get(10, TimeUnit.SECONDS)).isEqualTo(404);
        }
        assertThat(jdbc.queryForObject("select status from cf_project where id=?", String.class, f.id())).isEqualTo("REVIEW");
        assertThat(count("cf_evaluation", f.id())).isZero();
        assertThat(jdbc.queryForObject("select mentor_id from cf_project where id=?", Long.class, f.id()))
            .isEqualTo(replacement.id());
        assertThat(acceptStatus(f, replacement, version(f))).isEqualTo(200);
    }

    @Test
    void acceptBeforeMentorReplacementKeepsHistoricalMentorAndBlocksLateChange() throws Exception {
        Fixture f = startedProject(false);
        task(f, "DONE");
        assertThat(submitStatus(f, version(f))).isEqualTo(200);
        Session replacement = session(com.campusflow.domain.enumeration.GlobalRole.MENTOR);
        long reviewVersion = version(f);
        try (ExecutorService workers = Executors.newVirtualThreadPerTaskExecutor()) {
            CountDownLatch accepted = new CountDownLatch(1), release = new CountDownLatch(1);
            Future<?> first = workers.submit(() -> tx.executeWithoutResult(s -> {
                jdbc.execute("set local application_name='cf09-accept-before-replace'");
                assertThat(acceptStatus(f, f.mentor(), reviewVersion)).isEqualTo(200);
                accepted.countDown(); await(release);
            }));
            assertThat(accepted.await(10, TimeUnit.SECONDS)).isTrue();
            Future<Integer> late = workers.submit(() -> requestInTransaction("cf09-replace-after-accept",
                () -> assignMentorStatus(f, replacement, reviewVersion + 1)));
            awaitBlocked("cf09-replace-after-accept", late);
            release.countDown(); first.get(10, TimeUnit.SECONDS);
            assertThat(late.get(10, TimeUnit.SECONDS)).isEqualTo(409);
        }
        assertThat(count("cf_evaluation", f.id())).isEqualTo(1);
        assertThat(jdbc.queryForObject("select mentor_id from cf_evaluation where project_id=?", Long.class, f.id()))
            .isEqualTo(f.mentor().id());
        assertThat(jdbc.queryForObject("select mentor_id from cf_project where id=?", Long.class, f.id()))
            .isEqualTo(f.mentor().id());
    }

    private java.util.List<Long> snapshotUserIds(Fixture f) {
        return jdbc.queryForList("select user_id from cf_submission_member_snapshot where project_id=? order by user_id",
            Long.class, f.id());
    }
    private long userVersion(Session s) { return jdbc.queryForObject("select version from jhi_user where id=?", Long.class, s.id()); }
    private int adminEnabled(Fixture f, Session target, boolean enabled) { return adminEnabled(f, target, enabled, userVersion(target)); }
    private int adminEnabled(Fixture f, Session target, boolean enabled, long expectedVersion) {
        try {
            String email = jdbc.queryForObject("select email from jhi_user where id=?", String.class, target.id());
            return mvc.perform(put("/api/admin/users/{id}", target.id()).header("Authorization", f.admin().bearer())
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of("firstName", "Final",
                    "lastName", "Reviewer", "email", email, "role", "STUDENT", "preferredLocale", "en",
                    "enabled", enabled, "expectedVersion", expectedVersion)))).andReturn().getResponse().getStatus();
        } catch (Exception e) { throw new RuntimeException(e); }
    }
    private int submitStatus(Fixture f, long version) {
        try { return mvc.perform(post("/api/projects/{id}/final-review/submit", f.id())
            .header("Authorization", f.leader().bearer()).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsBytes(Map.of("expectedVersion", version)))).andReturn().getResponse().getStatus(); }
        catch (Exception e) { throw new RuntimeException(e); }
    }
    private int createTaskStatus(Fixture f) {
        try { return mvc.perform(post("/api/tasks").header("Authorization", f.leader().bearer())
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of("projectId", f.id(),
                "title", "New task", "description", "Description", "assigneeId", f.leader().id(),
                "priority", "HIGH", "deadline", "2026-11-30")))).andReturn().getResponse().getStatus(); }
        catch (Exception e) { throw new RuntimeException(e); }
    }
    private int acceptStatus(Fixture f, Session actor, long version) {
        try { return mvc.perform(post("/api/projects/{id}/final-review/accept", f.id())
            .header("Authorization", actor.bearer()).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsBytes(rubric(version)))).andReturn().getResponse().getStatus(); }
        catch (Exception e) { throw new RuntimeException(e); }
    }
    private int assignMentorStatus(Fixture f, Session replacement, long expectedVersion) {
        try { return mvc.perform(put("/api/projects/{id}/mentor", f.id())
            .header("Authorization", f.admin().bearer()).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsBytes(Map.of("mentorId", replacement.id(), "expectedVersion", expectedVersion))))
            .andReturn().getResponse().getStatus(); }
        catch (Exception e) { throw new RuntimeException(e); }
    }
    private int legalChildStatus(Fixture f, String action, long taskId, long milestoneId) {
        try {
            return switch (action) {
                case "task-reopen" -> mvc.perform(post("/api/tasks/{id}/actions/reopen", taskId)
                    .header("Authorization", f.leader().bearer()).contentType(MediaType.APPLICATION_JSON)
                    .content(json.writeValueAsBytes(Map.of("expectedVersion", 0, "reason", "Improve"))))
                    .andReturn().getResponse().getStatus();
                case "milestone-edit" -> mvc.perform(put("/api/milestones/{id}", milestoneId)
                    .header("Authorization", f.leader().bearer()).contentType(MediaType.APPLICATION_JSON)
                    .content(json.writeValueAsBytes(Map.of("title", "Updated", "description", "Description",
                        "deadline", "2026-11-30", "reason", "Improve", "expectedVersion", 0))))
                    .andReturn().getResponse().getStatus();
                case "milestone-delete" -> mvc.perform(delete("/api/milestones/{id}", milestoneId)
                    .header("Authorization", f.leader().bearer()).param("expectedVersion", "0"))
                    .andReturn().getResponse().getStatus();
                default -> throw new AssertionError(action);
            };
        } catch (Exception e) { throw new RuntimeException(e); }
    }
    private int addMemberStatus(Fixture f, long expectedVersion) {
        try { return mvc.perform(post("/api/projects/{id}/members", f.id())
            .header("Authorization", f.leader().bearer()).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsBytes(Map.of("userId", f.member().id(), "expectedVersion", expectedVersion))))
            .andReturn().getResponse().getStatus(); }
        catch (Exception e) { throw new RuntimeException(e); }
    }
    private int requestInTransaction(String name, IntSupplier action) {
        AtomicInteger result = new AtomicInteger(-1);
        try { tx.executeWithoutResult(s -> {
            jdbc.execute("set local application_name='" + name + "'");
            result.set(action.getAsInt());
        }); } catch (org.springframework.transaction.UnexpectedRollbackException ex) {
            if (result.get() < 400) throw ex;
        }
        return result.get();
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
        fail("Expected lock wait: " + name);
    }
    private static void await(CountDownLatch latch) {
        try { if (!latch.await(10, TimeUnit.SECONDS)) throw new AssertionError("barrier timeout"); }
        catch (InterruptedException e) { Thread.currentThread().interrupt(); throw new AssertionError(e); }
    }
}
