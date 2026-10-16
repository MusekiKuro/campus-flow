package com.campusflow.team;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.campusflow.IntegrationTest;
import java.util.Map;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.IntSupplier;
import org.junit.jupiter.api.Test;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.UnexpectedRollbackException;

@IntegrationTest
@AutoConfigureMockMvc(print = MockMvcPrint.NONE, printOnlyOnFailure = false)
@TestPropertySource(properties = "spring.datasource.hikari.maximum-pool-size=4")
class MembershipLifecycleConcurrencyIT extends LifecycleTestSupport {

    @Test
    void projectDepartureAndTaskAssignmentSerializeInBothOrders() throws Exception {
        Team firstTeam = team(true);
        long firstProject = project(firstTeam, "IN_PROGRESS", true, false);
        long firstTask = task(firstProject, firstTeam.leader(), "TODO");
        try (ExecutorService workers = Executors.newVirtualThreadPerTaskExecutor()) {
            CountDownLatch changed = new CountDownLatch(1), release = new CountDownLatch(1);
            Future<?> departure = workers.submit(() -> tx.executeWithoutResult(s -> {
                jdbc.execute("set local application_name='cf08-depart-first'");
                assertThat(leaveProjectStatus(firstTeam.member(), firstProject, 0)).isEqualTo(204);
                changed.countDown(); await(release);
            }));
            assertThat(changed.await(10, TimeUnit.SECONDS)).isTrue();
            Future<Integer> assignment = workers.submit(() -> failedRequest("cf08-assign-after-depart",
                () -> assignStatus(firstTeam.leader(), firstTask, firstTeam.member().id(), 0)));
            awaitBlocked("cf08-assign-after-depart", assignment);
            release.countDown(); departure.get(10, TimeUnit.SECONDS);
            assertThat(assignment.get(10, TimeUnit.SECONDS)).isEqualTo(409);
        }
        assertThat(jdbc.queryForObject("select assignee_id from cf_task where id=?", Long.class, firstTask))
            .isEqualTo(firstTeam.leader().id());
        assertThat(count("select count(*) from cf_task_history where task_id=?", firstTask)).isZero();
        assertThat(count("select count(*) from cf_project_history where project_id=? and event_type='MEMBER_REMOVED'",
            firstProject)).isEqualTo(1);

        Team secondTeam = team(true);
        long secondProject = project(secondTeam, "IN_PROGRESS", true, false);
        long secondTask = task(secondProject, secondTeam.leader(), "TODO");
        try (ExecutorService workers = Executors.newVirtualThreadPerTaskExecutor()) {
            CountDownLatch changed = new CountDownLatch(1), release = new CountDownLatch(1);
            Future<?> assignment = workers.submit(() -> tx.executeWithoutResult(s -> {
                jdbc.execute("set local application_name='cf08-assign-first'");
                assertThat(assignStatus(secondTeam.leader(), secondTask, secondTeam.member().id(), 0)).isEqualTo(200);
                changed.countDown(); await(release);
            }));
            assertThat(changed.await(10, TimeUnit.SECONDS)).isTrue();
            Future<Integer> departure = workers.submit(() -> failedRequest("cf08-depart-after-assign",
                () -> leaveProjectStatus(secondTeam.member(), secondProject, 0)));
            awaitBlocked("cf08-depart-after-assign", departure);
            release.countDown(); assignment.get(10, TimeUnit.SECONDS);
            assertThat(departure.get(10, TimeUnit.SECONDS)).isEqualTo(409);
        }
        assertThat(jdbc.queryForObject("select assignee_id from cf_task where id=?", Long.class, secondTask))
            .isEqualTo(secondTeam.member().id());
        assertThat(count("select count(*) from cf_task_history where task_id=? and event_type='ASSIGNED'",
            secondTask)).isEqualTo(1);
        assertThat(count("select count(*) from cf_project_history where project_id=? and event_type='MEMBER_REMOVED'",
            secondProject)).isZero();
        assertThat(count("select count(*) from cf_project_member where project_id=? and user_id=? and left_at is null",
            secondProject, secondTeam.member().id())).isEqualTo(1);
    }

    @Test
    void transferAndTaskAssignmentSerializeInBothOrders() throws Exception {
        Team firstTeam = team(true);
        long firstProject = project(firstTeam, "IN_PROGRESS", false, false);
        assertThat(addMember(firstTeam.leader(), firstProject, firstTeam.successor().id(), 0)).isEqualTo(201);
        long firstTask = task(firstProject, firstTeam.successor(), "TODO");
        try (ExecutorService workers = Executors.newVirtualThreadPerTaskExecutor()) {
            CountDownLatch changed = new CountDownLatch(1), release = new CountDownLatch(1);
            Future<?> transfer = workers.submit(() -> tx.executeWithoutResult(s -> {
                jdbc.execute("set local application_name='cf08-transfer-first'");
                assertThat(transferStatus(firstTeam.leader(), firstTeam.id(), firstTeam.successor().id(), 0)).isEqualTo(200);
                changed.countDown(); await(release);
            }));
            assertThat(changed.await(10, TimeUnit.SECONDS)).isTrue();
            Future<Integer> assignment = workers.submit(() -> failedRequest("cf08-assign-after-transfer",
                () -> assignStatus(firstTeam.leader(), firstTask, firstTeam.leader().id(), 0)));
            awaitBlocked("cf08-assign-after-transfer", assignment);
            release.countDown(); transfer.get(10, TimeUnit.SECONDS);
            assertThat(assignment.get(10, TimeUnit.SECONDS)).isEqualTo(404);
        }
        assertThat(jdbc.queryForObject("select assignee_id from cf_task where id=?", Long.class, firstTask))
            .isEqualTo(firstTeam.successor().id());
        assertThat(count("select count(*) from cf_task_history where task_id=?", firstTask)).isZero();
        assertThat(count("select count(*) from cf_team_member where team_id=? and role='LEADER' and left_at is null",
            firstTeam.id())).isEqualTo(1);

        Team secondTeam = team(true);
        long secondProject = project(secondTeam, "IN_PROGRESS", false, false);
        assertThat(addMember(secondTeam.leader(), secondProject, secondTeam.successor().id(), 0)).isEqualTo(201);
        long secondTask = task(secondProject, secondTeam.successor(), "TODO");
        try (ExecutorService workers = Executors.newVirtualThreadPerTaskExecutor()) {
            CountDownLatch changed = new CountDownLatch(1), release = new CountDownLatch(1);
            Future<?> assignment = workers.submit(() -> tx.executeWithoutResult(s -> {
                jdbc.execute("set local application_name='cf08-assign-before-transfer'");
                assertThat(assignStatus(secondTeam.leader(), secondTask, secondTeam.leader().id(), 0)).isEqualTo(200);
                changed.countDown(); await(release);
            }));
            assertThat(changed.await(10, TimeUnit.SECONDS)).isTrue();
            Future<Integer> transfer = workers.submit(() -> failedRequest("cf08-transfer-after-assign",
                () -> transferStatus(secondTeam.leader(), secondTeam.id(), secondTeam.successor().id(), 0)));
            awaitBlocked("cf08-transfer-after-assign", transfer);
            release.countDown(); assignment.get(10, TimeUnit.SECONDS);
            assertThat(transfer.get(10, TimeUnit.SECONDS)).isEqualTo(409);
        }
        assertThat(jdbc.queryForObject("select assignee_id from cf_task where id=?", Long.class, secondTask))
            .isEqualTo(secondTeam.leader().id());
        assertThat(count("select count(*) from cf_task_history where task_id=? and event_type='ASSIGNED'",
            secondTask)).isEqualTo(1);
        assertThat(count("select count(*) from cf_team_member where team_id=? and user_id=? and role='LEADER' " +
            "and left_at is null", secondTeam.id(), secondTeam.leader().id())).isEqualTo(1);
    }

    @Test
    void concurrentDoubleTransferKeepsOneLeaderAndOneRolePeriodPerUser() throws Exception {
        Team team = team(true);
        project(team, "DRAFT", false, false);
        try (ExecutorService workers = Executors.newVirtualThreadPerTaskExecutor()) {
            CountDownLatch transferred = new CountDownLatch(1), release = new CountDownLatch(1);
            Future<?> first = workers.submit(() -> tx.executeWithoutResult(s -> {
                jdbc.execute("set local application_name='cf08-double-transfer-first'");
                assertThat(transferStatus(team.leader(), team.id(), team.successor().id(), 0)).isEqualTo(200);
                transferred.countDown(); await(release);
            }));
            assertThat(transferred.await(10, TimeUnit.SECONDS)).isTrue();
            Future<Integer> second = workers.submit(() -> failedRequest("cf08-double-transfer-second",
                () -> transferStatus(team.leader(), team.id(), team.member().id(), 0)));
            awaitBlocked("cf08-double-transfer-second", second);
            release.countDown();
            first.get(10, TimeUnit.SECONDS);
            assertThat(second.get(10, TimeUnit.SECONDS)).isEqualTo(403);
        }

        assertThat(version("cf_team", team.id())).isEqualTo(1);
        assertThat(count("select count(*) from cf_team_member where team_id=? and role='LEADER' and left_at is null",
            team.id())).isEqualTo(1);
        assertThat(count("select count(*) from cf_team_member where team_id=? and user_id=? and role='LEADER' " +
            "and left_at is not null", team.id(), team.leader().id())).isEqualTo(1);
        assertThat(count("select count(*) from cf_team_member where team_id=? and user_id=? and role='MEMBER' " +
            "and left_at is null", team.id(), team.leader().id())).isEqualTo(1);
        assertThat(count("select count(*) from cf_team_member where team_id=? and user_id=? and role='MEMBER' " +
            "and left_at is not null", team.id(), team.successor().id())).isEqualTo(1);
        assertThat(count("select count(*) from cf_team_member where team_id=? and user_id=? and role='LEADER' " +
            "and left_at is null", team.id(), team.successor().id())).isEqualTo(1);
        assertThat(count("select count(*) from cf_team_member where team_id=? and user_id=? and role='MEMBER' " +
            "and left_at is null", team.id(), team.member().id())).isEqualTo(1);
    }

    @Test
    void submittedProjectAndTeamDepartureSerializeInBothOrders() throws Exception {
        Team firstTeam = team(true);
        long firstProject = project(firstTeam, "DRAFT", true, false);
        try (ExecutorService workers = Executors.newVirtualThreadPerTaskExecutor()) {
            CountDownLatch changed = new CountDownLatch(1), release = new CountDownLatch(1);
            Future<?> submit = workers.submit(() -> tx.executeWithoutResult(s -> {
                jdbc.execute("set local application_name='cf08-submit-first'");
                assertThat(submitStatus(firstTeam.leader(), firstProject, 0)).isEqualTo(200);
                changed.countDown(); await(release);
            }));
            assertThat(changed.await(10, TimeUnit.SECONDS)).isTrue();
            Future<Integer> departure = workers.submit(() -> failedRequest("cf08-depart-after-submit",
                () -> leaveTeamStatus(firstTeam.member(), firstTeam.id(), 0)));
            awaitBlocked("cf08-depart-after-submit", departure);
            release.countDown(); submit.get(10, TimeUnit.SECONDS);
            assertThat(departure.get(10, TimeUnit.SECONDS)).isEqualTo(409);
        }
        assertThat(jdbc.queryForObject("select status from cf_project where id=?", String.class, firstProject))
            .isEqualTo("SUBMITTED");
        assertThat(count("select count(*) from cf_project_member where project_id=? and user_id=? and left_at is null",
            firstProject, firstTeam.member().id())).isEqualTo(1);
        assertThat(count("select count(*) from cf_project_history where project_id=? and event_type='MEMBER_REMOVED'",
            firstProject)).isZero();

        Team secondTeam = team(true);
        long secondProject = project(secondTeam, "DRAFT", true, false);
        try (ExecutorService workers = Executors.newVirtualThreadPerTaskExecutor()) {
            CountDownLatch changed = new CountDownLatch(1), release = new CountDownLatch(1);
            Future<?> departure = workers.submit(() -> tx.executeWithoutResult(s -> {
                jdbc.execute("set local application_name='cf08-depart-before-submit'");
                assertThat(leaveTeamStatus(secondTeam.member(), secondTeam.id(), 0)).isEqualTo(204);
                changed.countDown(); await(release);
            }));
            assertThat(changed.await(10, TimeUnit.SECONDS)).isTrue();
            Future<Integer> submit = workers.submit(() -> failedRequest("cf08-submit-after-depart",
                () -> submitStatus(secondTeam.leader(), secondProject, 1)));
            awaitBlocked("cf08-submit-after-depart", submit);
            release.countDown(); departure.get(10, TimeUnit.SECONDS);
            assertThat(submit.get(10, TimeUnit.SECONDS)).isEqualTo(200);
        }
        assertThat(jdbc.queryForObject("select status from cf_project where id=?", String.class, secondProject))
            .isEqualTo("SUBMITTED");
        assertThat(count("select count(*) from cf_project_history where project_id=? and event_type='MEMBER_REMOVED'",
            secondProject)).isEqualTo(1);
        assertThat(count("select count(*) from cf_project_member where project_id=? and user_id=? and left_at is null",
            secondProject, secondTeam.member().id())).isZero();
    }

    private int leaveProjectStatus(Session actor, long project, long version) {
        try { return leaveProject(actor, project, actor.id(), version); }
        catch (Exception e) { throw new RuntimeException(e); }
    }
    private int leaveTeamStatus(Session actor, long team, long version) {
        try { return leaveTeam(actor, team, actor.id(), version); }
        catch (Exception e) { throw new RuntimeException(e); }
    }
    private int transferStatus(Session actor, long team, long successor, long version) {
        try { return transfer(actor, team, successor, version).getStatus(); }
        catch (Exception e) { throw new RuntimeException(e); }
    }
    private int assignStatus(Session actor, long task, long assignee, long version) {
        try { return assign(actor, task, assignee, version); }
        catch (Exception e) { throw new RuntimeException(e); }
    }
    private int submitStatus(Session actor, long project, long version) {
        try { return mvc.perform(post("/api/projects/{id}/actions/submit", project)
            .header("Authorization", actor.bearer()).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsBytes(Map.of("expectedVersion", version))))
            .andReturn().getResponse().getStatus(); }
        catch (Exception e) { throw new RuntimeException(e); }
    }
    private int failedRequest(String name, IntSupplier request) {
        AtomicInteger status = new AtomicInteger(-1);
        try { tx.executeWithoutResult(s -> { jdbc.execute("set local application_name='" + name + "'");
            status.set(request.getAsInt()); }); }
        catch (UnexpectedRollbackException ex) { if (status.get() < 400) throw ex; }
        return status.get();
    }
    private void awaitBlocked(String name, Future<?> operation) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (System.nanoTime() < deadline) {
            Boolean blocked = jdbc.queryForObject("select exists(select 1 from pg_stat_activity where application_name=? " +
                "and wait_event_type='Lock')", Boolean.class, name);
            if (Boolean.TRUE.equals(blocked)) return;
            if (operation.isDone()) fail("Operation completed before lock wait: " + name);
            Thread.sleep(25);
        }
        fail("Expected lock wait: " + name);
    }
    private static void await(CountDownLatch latch) {
        try { if (!latch.await(10, TimeUnit.SECONDS)) throw new AssertionError("barrier timeout"); }
        catch (InterruptedException ex) { Thread.currentThread().interrupt(); throw new AssertionError(ex); }
    }
}
