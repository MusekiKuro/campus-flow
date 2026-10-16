package com.campusflow.milestone;

import static org.assertj.core.api.Assertions.*;

import com.campusflow.IntegrationTest;
import com.campusflow.repository.UserRepository;
import java.util.Map;
import java.util.concurrent.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@IntegrationTest
@AutoConfigureMockMvc(print = MockMvcPrint.NONE, printOnlyOnFailure = false)
@TestPropertySource(properties = "spring.datasource.hikari.maximum-pool-size=5")
class MilestoneConcurrencyIT {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired TransactionTemplate tx;
    @Autowired PasswordEncoder passwords;
    @Autowired UserRepository users;
    MilestoneTestSupport f;

    @BeforeEach void fixtures() { f = new MilestoneTestSupport(mvc, json, jdbc, tx, passwords); }

    @Test void checkAndEditSerializeInBothOrdersWithoutRestoringOldCheck() throws Exception {
        var leader = f.session("ROLE_USER");
        var mentor = f.session("ROLE_MENTOR");
        var project = f.project(leader, mentor, "IN_PROGRESS", "2026-12-31");
        long first = completed(leader, project.id());
        try (ExecutorService workers = Executors.newVirtualThreadPerTaskExecutor()) {
            CountDownLatch checked = new CountDownLatch(1), release = new CountDownLatch(1);
            Future<Integer> check = workers.submit(() -> tx.execute(s -> {
                jdbc.execute("set local application_name='cf07-check-first'");
                int status = status(mentor, "POST", "/api/milestones/" + first + "/check", check(2, "First"));
                checked.countDown(); await(release);
                return status;
            }));
            assertThat(checked.await(10, TimeUnit.SECONDS)).isTrue();
            Future<Integer> edit = workers.submit(() -> tx.execute(s -> {
                jdbc.execute("set local application_name='cf07-edit-after-check'");
                return observed(s, status(leader, "PUT", "/api/milestones/" + first, change(2, "Late edit")));
            }));
            awaitBlocked("cf07-edit-after-check", edit);
            release.countDown();
            assertThat(check.get(10, TimeUnit.SECONDS)).isEqualTo(200);
            assertThat(edit.get(10, TimeUnit.SECONDS)).isEqualTo(409);
        }
        assertThat(jdbc.queryForObject("select check_remarks from cf_milestone where id=?", String.class, first))
            .isEqualTo("First");
        assertThat(historyCount(first, "CHECKED")).isEqualTo(1);

        long second = completed(leader, project.id());
        try (ExecutorService workers = Executors.newVirtualThreadPerTaskExecutor()) {
            CountDownLatch edited = new CountDownLatch(1), release = new CountDownLatch(1);
            Future<Integer> edit = workers.submit(() -> tx.execute(s -> {
                jdbc.execute("set local application_name='cf07-edit-first'");
                int status = status(leader, "PUT", "/api/milestones/" + second, change(2, "First edit"));
                edited.countDown(); await(release);
                return status;
            }));
            assertThat(edited.await(10, TimeUnit.SECONDS)).isTrue();
            Future<Integer> check = workers.submit(() -> tx.execute(s -> {
                jdbc.execute("set local application_name='cf07-check-after-edit'");
                return observed(s, status(mentor, "POST", "/api/milestones/" + second + "/check", check(2, "Late")));
            }));
            awaitBlocked("cf07-check-after-edit", check);
            release.countDown();
            assertThat(edit.get(10, TimeUnit.SECONDS)).isEqualTo(200);
            assertThat(check.get(10, TimeUnit.SECONDS)).isEqualTo(409);
        }
        assertThat(jdbc.queryForObject("select checked_at from cf_milestone where id=?", java.sql.Timestamp.class, second))
            .isNull();
        assertThat(historyCount(second, "CHECKED")).isZero();
    }

    @Test void checkAndReopenSerializeInBothOrders() throws Exception {
        var leader = f.session("ROLE_USER");
        var mentor = f.session("ROLE_MENTOR");
        var project = f.project(leader, mentor, "IN_PROGRESS", "2026-12-31");
        long checkFirst = completed(leader, project.id());
        var first = race("cf07-check-first-reopen", () -> status(mentor, "POST",
                "/api/milestones/" + checkFirst + "/check", check(2, "Before reopen")),
            "cf07-reopen-after-check", () -> status(leader, "POST",
                "/api/milestones/" + checkFirst + "/actions/reopen", action(2, "Too late")));
        assertThat(first.first()).isEqualTo(200);
        assertThat(first.second()).isEqualTo(409);
        assertThat(jdbc.queryForMap("select status,check_remarks from cf_milestone where id=?", checkFirst))
            .containsEntry("status", "COMPLETED").containsEntry("check_remarks", "Before reopen");
        assertThat(historyCount(checkFirst, "CHECKED")).isEqualTo(1);

        long reopenFirst = completed(leader, project.id());
        var second = race("cf07-reopen-first", () -> status(leader, "POST",
                "/api/milestones/" + reopenFirst + "/actions/reopen", action(2, "Rework")),
            "cf07-check-after-reopen", () -> status(mentor, "POST",
                "/api/milestones/" + reopenFirst + "/check", check(2, "Too late")));
        assertThat(second.first()).isEqualTo(200);
        assertThat(second.second()).isEqualTo(409);
        assertThat(jdbc.queryForMap("select status,checked_at from cf_milestone where id=?", reopenFirst))
            .containsEntry("status", "IN_PROGRESS").containsEntry("checked_at", null);
        assertThat(historyCount(reopenFirst, "CHECKED")).isZero();
    }

    @Test void sameChildVersionAllowsExactlyOneCheckOrCompletion() throws Exception {
        var leader = f.session("ROLE_USER");
        var mentor = f.session("ROLE_MENTOR");
        var project = f.project(leader, mentor, "IN_PROGRESS", "2026-12-31");
        long checkedId = completed(leader, project.id());
        var checks = race("cf07-first-check", () -> status(mentor, "POST",
                "/api/milestones/" + checkedId + "/check", check(2, "Winner")),
            "cf07-second-check", () -> status(mentor, "POST",
                "/api/milestones/" + checkedId + "/check", check(2, "Loser")));
        assertThat(checks.first()).isEqualTo(200);
        assertThat(checks.second()).isEqualTo(409);
        assertThat(jdbc.queryForMap("select version,check_remarks from cf_milestone where id=?", checkedId))
            .containsEntry("version", 3L).containsEntry("check_remarks", "Winner");
        assertThat(historyCount(checkedId, "CHECKED")).isEqualTo(1);

        long completedId = create(leader, project.id());
        assertThat(status(leader, "POST", "/api/milestones/" + completedId + "/actions/start",
            action(0, "Start"))).isEqualTo(200);
        var completions = race("cf07-first-complete", () -> status(leader, "POST",
                "/api/milestones/" + completedId + "/actions/complete", action(1, "Winner")),
            "cf07-second-complete", () -> status(leader, "POST",
                "/api/milestones/" + completedId + "/actions/complete", action(1, "Loser")));
        assertThat(completions.first()).isEqualTo(200);
        assertThat(completions.second()).isEqualTo(409);
        assertThat(jdbc.queryForMap("select status,version from cf_milestone where id=?", completedId))
            .containsEntry("status", "COMPLETED").containsEntry("version", 2L);
        assertThat(historyCount(completedId, "COMPLETED")).isEqualTo(1);
    }

    @Test void mentorReplacementAndCheckSerializeInBothOrders() throws Exception {
        var leader = f.session("ROLE_USER");
        var oldMentor = f.session("ROLE_MENTOR");
        var newMentor = f.session("ROLE_MENTOR");
        var admin = f.session("ROLE_ADMIN");
        var project = f.project(leader, oldMentor, "IN_PROGRESS", "2026-12-31");
        long first = completed(leader, project.id());
        try (ExecutorService workers = Executors.newVirtualThreadPerTaskExecutor()) {
            CountDownLatch replaced = new CountDownLatch(1), release = new CountDownLatch(1);
            Future<Integer> replace = workers.submit(() -> tx.execute(s -> {
                jdbc.execute("set local application_name='cf07-replace-first'");
                int result = status(admin, "PUT", "/api/projects/" + project.id() + "/mentor",
                    Map.of("mentorId", newMentor.id(), "expectedVersion", 0));
                replaced.countDown(); await(release);
                return result;
            }));
            assertThat(replaced.await(10, TimeUnit.SECONDS)).isTrue();
            Future<Integer> check = workers.submit(() -> tx.execute(s -> {
                jdbc.execute("set local application_name='cf07-old-mentor-late'");
                return observed(s, status(oldMentor, "POST", "/api/milestones/" + first + "/check", check(2, "Stale mentor")));
            }));
            awaitBlocked("cf07-old-mentor-late", check);
            release.countDown(); assertThat(replace.get(10, TimeUnit.SECONDS)).isEqualTo(200);
            assertThat(check.get(10, TimeUnit.SECONDS)).isEqualTo(404);
        }
        assertThat(historyCount(first, "CHECKED")).isZero();

        long second = completed(leader, project.id());
        try (ExecutorService workers = Executors.newVirtualThreadPerTaskExecutor()) {
            CountDownLatch checked = new CountDownLatch(1), release = new CountDownLatch(1);
            Future<Integer> check = workers.submit(() -> tx.execute(s -> {
                jdbc.execute("set local application_name='cf07-check-before-replace'");
                int status = status(newMentor, "POST", "/api/milestones/" + second + "/check", check(2, "History survives"));
                checked.countDown(); await(release);
                return status;
            }));
            assertThat(checked.await(10, TimeUnit.SECONDS)).isTrue();
            Future<Integer> replace = workers.submit(() -> tx.execute(s -> {
                jdbc.execute("set local application_name='cf07-replace-after-check'");
                return status(admin, "PUT", "/api/projects/" + project.id() + "/mentor",
                    Map.of("mentorId", oldMentor.id(), "expectedVersion", 1));
            }));
            awaitBlocked("cf07-replace-after-check", replace);
            release.countDown();
            assertThat(check.get(10, TimeUnit.SECONDS)).isEqualTo(200);
            assertThat(replace.get(10, TimeUnit.SECONDS)).isEqualTo(200);
        }
        assertThat(historyCount(second, "CHECKED")).isEqualTo(1);
        assertThat(jdbc.queryForObject("select actor_user_id from cf_milestone_history " +
            "where milestone_id=? and event_type='CHECKED'", Long.class, second)).isEqualTo(newMentor.id());
    }

    @Test void adminBlockingActorAndStageStartSerializeInBothOrdersWithWarmUser() throws Exception {
        var leader = f.session("ROLE_USER");
        var admin = f.session("ROLE_ADMIN");
        var project = f.project(leader, null, "IN_PROGRESS", "2026-12-31");
        long id = create(leader, project.id());
        try (ExecutorService workers = Executors.newVirtualThreadPerTaskExecutor()) {
            CountDownLatch locked = new CountDownLatch(1), release = new CountDownLatch(1);
            Future<Integer> block = workers.submit(() -> tx.execute(s -> {
                jdbc.execute("set local application_name='cf07-block-actor-first'");
                int result = status(admin, "PUT", "/api/admin/users/" + leader.id(), adminBlock(leader.id()));
                locked.countDown(); await(release);
                return result;
            }));
            assertThat(locked.await(10, TimeUnit.SECONDS)).isTrue();
            Future<Integer> start = workers.submit(() -> tx.execute(s -> {
                jdbc.execute("set local application_name='cf07-start-after-block'");
                users.findOneWithAuthoritiesById(leader.id()).orElseThrow();
                return observed(s, status(leader, "POST", "/api/milestones/" + id + "/actions/start", action(0, "Late")));
            }));
            awaitBlocked("cf07-start-after-block", start);
            release.countDown(); assertThat(block.get(10, TimeUnit.SECONDS)).isEqualTo(200);
            assertThat(start.get(10, TimeUnit.SECONDS)).isEqualTo(401);
        }
        assertThat(jdbc.queryForObject("select status from cf_milestone where id=?", String.class, id))
            .isEqualTo("NOT_STARTED");
        assertThat(historyCount(id, "STARTED")).isZero();

        var otherLeader = f.session("ROLE_USER");
        var otherProject = f.project(otherLeader, null, "IN_PROGRESS", "2026-12-31");
        long otherId = create(otherLeader, otherProject.id());
        var startedFirst = race("cf07-start-before-admin", () -> status(otherLeader, "POST",
                "/api/milestones/" + otherId + "/actions/start", action(0, "Before block")),
            "cf07-admin-after-start", () -> status(admin, "PUT", "/api/admin/users/" + otherLeader.id(),
                adminBlock(otherLeader.id())));
        assertThat(startedFirst.first()).isEqualTo(200);
        assertThat(startedFirst.second()).isEqualTo(200);
        assertThat(jdbc.queryForObject("select status from cf_milestone where id=?", String.class, otherId))
            .isEqualTo("IN_PROGRESS");
        assertThat(historyCount(otherId, "STARTED")).isEqualTo(1);
    }

    @Test void parentDeadlineShrinkAndStageCreateSerialize() throws Exception {
        var leader = f.session("ROLE_USER");
        var project = f.project(leader, null, "IN_PROGRESS", "2026-12-31");
        try (ExecutorService workers = Executors.newVirtualThreadPerTaskExecutor()) {
            CountDownLatch shrunk = new CountDownLatch(1), release = new CountDownLatch(1);
            Future<Integer> shrink = workers.submit(() -> tx.execute(s -> {
                jdbc.execute("set local application_name='cf07-shrink-first'");
                int result = status(leader, "PUT", "/api/projects/" + project.id(),
                    projectUpdate(project, "2026-10-01", 0));
                shrunk.countDown(); await(release);
                return result;
            }));
            assertThat(shrunk.await(10, TimeUnit.SECONDS)).isTrue();
            Future<Integer> create = workers.submit(() -> tx.execute(s -> {
                jdbc.execute("set local application_name='cf07-create-after-shrink'");
                return observed(s, status(leader, "POST", "/api/milestones", draft(project.id(), "2026-11-01")));
            }));
            awaitBlocked("cf07-create-after-shrink", create);
            release.countDown(); assertThat(shrink.get(10, TimeUnit.SECONDS)).isEqualTo(200);
            assertThat(create.get(10, TimeUnit.SECONDS)).isEqualTo(400);
        }
        assertThat(jdbc.queryForObject("select count(*) from cf_milestone where project_id=?", Integer.class, project.id()))
            .isZero();
        assertThat(projectEventCount(project.id(), "UPDATED")).isEqualTo(1);
        assertThat(stageEventCount(project.id(), "CREATED")).isZero();

        var createFirstProject = f.project(leader, null, "IN_PROGRESS", "2026-12-31");
        var createFirst = race("cf07-create-before-shrink", () -> status(leader, "POST", "/api/milestones",
                draft(createFirstProject.id(), "2026-11-01")),
            "cf07-shrink-after-create", () -> status(leader, "PUT", "/api/projects/" + createFirstProject.id(),
                projectUpdate(createFirstProject, "2026-10-01", 0)));
        assertThat(createFirst.first()).isEqualTo(201);
        assertThat(createFirst.second()).isEqualTo(409);
        assertThat(jdbc.queryForObject("select deadline from cf_project where id=?", java.sql.Date.class,
            createFirstProject.id()).toString()).isEqualTo("2026-12-31");
        assertThat(jdbc.queryForObject("select count(*) from cf_milestone where project_id=?", Integer.class,
            createFirstProject.id())).isEqualTo(1);
        assertThat(stageEventCount(createFirstProject.id(), "CREATED")).isEqualTo(1);
        assertThat(projectEventCount(createFirstProject.id(), "UPDATED")).isZero();
    }

    @Test void parentDeadlineShrinkAndStageUpdateSerializeInBothOrders() throws Exception {
        var leader = f.session("ROLE_USER");
        var shrinkFirstProject = f.project(leader, null, "IN_PROGRESS", "2026-12-31");
        long shrinkFirstId = create(leader, shrinkFirstProject.id());
        var shrinkFirst = race("cf07-shrink-before-update", () -> status(leader, "PUT",
                "/api/projects/" + shrinkFirstProject.id(), projectUpdate(shrinkFirstProject, "2026-12-01", 0)),
            "cf07-update-after-shrink", () -> status(leader, "PUT", "/api/milestones/" + shrinkFirstId,
                changeDeadline(0, "2026-12-15")));
        assertThat(shrinkFirst.first()).isEqualTo(200);
        assertThat(shrinkFirst.second()).isEqualTo(400);
        assertThat(jdbc.queryForObject("select deadline from cf_milestone where id=?", java.sql.Date.class,
            shrinkFirstId).toString()).isEqualTo("2026-12-01");
        assertThat(historyCount(shrinkFirstId, "UPDATED")).isZero();
        assertThat(projectEventCount(shrinkFirstProject.id(), "UPDATED")).isEqualTo(1);

        var updateFirstProject = f.project(leader, null, "IN_PROGRESS", "2026-12-31");
        long updateFirstId = create(leader, updateFirstProject.id());
        var updateFirst = race("cf07-update-before-shrink", () -> status(leader, "PUT",
                "/api/milestones/" + updateFirstId, changeDeadline(0, "2026-12-15")),
            "cf07-shrink-after-update", () -> status(leader, "PUT", "/api/projects/" + updateFirstProject.id(),
                projectUpdate(updateFirstProject, "2026-12-01", 0)));
        assertThat(updateFirst.first()).isEqualTo(200);
        assertThat(updateFirst.second()).isEqualTo(409);
        assertThat(jdbc.queryForObject("select deadline from cf_milestone where id=?", java.sql.Date.class,
            updateFirstId).toString()).isEqualTo("2026-12-15");
        assertThat(jdbc.queryForObject("select deadline from cf_project where id=?", java.sql.Date.class,
            updateFirstProject.id()).toString()).isEqualTo("2026-12-31");
        assertThat(historyCount(updateFirstId, "UPDATED")).isEqualTo(1);
        assertThat(projectEventCount(updateFirstProject.id(), "UPDATED")).isZero();
    }

    @Test void realInitialSubmitSerializesWithStageCreateEditAndDeleteInBothOrders() throws Exception {
        var leader = f.session("ROLE_USER");
        for (String operation : new String[] {"create", "edit", "delete"}) {
            var submitFirstProject = f.project(leader, null, "DRAFT", "2026-12-31");
            long submitFirstId = operation.equals("create") ? 0 : create(leader, submitFirstProject.id());
            var submitFirst = race("cf07-submit-first-" + operation, () -> status(leader, "POST",
                    "/api/projects/" + submitFirstProject.id() + "/actions/submit", Map.of("expectedVersion", 0)),
                "cf07-child-after-submit-" + operation,
                () -> childWrite(leader, submitFirstProject.id(), submitFirstId, operation));
            assertThat(submitFirst.first()).as(operation).isEqualTo(200);
            assertThat(submitFirst.second()).as(operation).isEqualTo(409);
            assertThat(jdbc.queryForObject("select status from cf_project where id=?", String.class,
                submitFirstProject.id())).isEqualTo("SUBMITTED");
            if (!operation.equals("create")) assertThat(jdbc.queryForObject(
                "select title from cf_milestone where id=?", String.class, submitFirstId)).isEqualTo("Concurrent stage");
            assertThat(stageEventCount(submitFirstProject.id(), operation.equals("create") ? "CREATED" :
                operation.equals("edit") ? "UPDATED" : "DELETED"))
                .as("losing " + operation + " has no milestone event")
                .isZero();
            assertThat(stageEventCount(submitFirstProject.id(), "CREATED"))
                .isEqualTo(operation.equals("create") ? 0 : 1);
            assertThat(projectEventCount(submitFirstProject.id(), "SUBMITTED")).isEqualTo(1);

            var childFirstProject = f.project(leader, null, "DRAFT", "2026-12-31");
            long childFirstId = operation.equals("create") ? 0 : create(leader, childFirstProject.id());
            var childFirst = race("cf07-child-first-" + operation,
                () -> childWrite(leader, childFirstProject.id(), childFirstId, operation),
                "cf07-submit-after-child-" + operation, () -> status(leader, "POST",
                    "/api/projects/" + childFirstProject.id() + "/actions/submit", Map.of("expectedVersion", 0)));
            assertThat(childFirst.first()).as(operation).isEqualTo(operation.equals("create") ? 201 :
                operation.equals("edit") ? 200 : 204);
            assertThat(childFirst.second()).as(operation).isEqualTo(200);
            assertThat(jdbc.queryForObject("select status from cf_project where id=?", String.class,
                childFirstProject.id())).isEqualTo("SUBMITTED");
            if (operation.equals("create")) assertThat(jdbc.queryForObject(
                "select count(*) from cf_milestone where project_id=? and deleted_at is null", Integer.class,
                childFirstProject.id())).isEqualTo(1);
            if (operation.equals("edit")) assertThat(jdbc.queryForObject(
                "select title from cf_milestone where id=?", String.class, childFirstId)).isEqualTo("Changed");
            if (operation.equals("delete")) assertThat(jdbc.queryForObject(
                "select deleted_at is not null from cf_milestone where id=?", Boolean.class, childFirstId)).isTrue();
            assertThat(stageEventCount(childFirstProject.id(), operation.equals("create") ? "CREATED" :
                operation.equals("edit") ? "UPDATED" : "DELETED")).as("winning " + operation + " event")
                .isEqualTo(1);
            assertThat(projectEventCount(childFirstProject.id(), "SUBMITTED")).isEqualTo(1);
        }
    }

    private long create(MilestoneTestSupport.Session leader, long projectId) throws Exception {
        MockHttpServletResponse response = send(leader, "POST", "/api/milestones", draft(projectId, "2026-12-01"));
        assertThat(response.getStatus()).isEqualTo(201);
        return json.readTree(response.getContentAsString()).path("id").asLong();
    }
    private long completed(MilestoneTestSupport.Session leader, long projectId) throws Exception {
        long id = create(leader, projectId);
        assertThat(status(leader, "POST", "/api/milestones/" + id + "/actions/start", action(0, "Start"))).isEqualTo(200);
        assertThat(status(leader, "POST", "/api/milestones/" + id + "/actions/complete", action(1, "Complete"))).isEqualTo(200);
        return id;
    }
    private static Map<String, Object> draft(long projectId, String deadline) {
        return Map.of("projectId", projectId, "title", "Concurrent stage", "description", "Description", "deadline", deadline);
    }
    private static Map<String, Object> action(long version, String reason) {
        return Map.of("expectedVersion", version, "reason", reason);
    }
    private static Map<String, Object> check(long version, String remarks) {
        return Map.of("expectedVersion", version, "remarks", remarks);
    }
    private static Map<String, Object> change(long version, String reason) {
        return Map.of("title", "Changed", "description", "Description", "deadline", "2026-12-01",
            "reason", reason, "expectedVersion", version);
    }
    private static Map<String, Object> changeDeadline(long version, String deadline) {
        return Map.of("title", "Changed", "description", "Description", "deadline", deadline,
            "reason", "Rescheduled", "expectedVersion", version);
    }
    private static Map<String, Object> projectUpdate(MilestoneTestSupport.Project project, String deadline,
                                                      long version) {
        return Map.of("title", "Stage project", "description", "Description", "categoryId", project.categoryId(),
            "startDate", "2026-01-01", "deadline", deadline, "expectedVersion", version);
    }
    private Map<String, Object> adminBlock(long userId) {
        String email = jdbc.queryForObject("select email from jhi_user where id=?", String.class, userId);
        return Map.of("firstName", "Stage", "lastName", "Tester", "email", email, "role", "STUDENT",
            "preferredLocale", "en", "enabled", false, "expectedVersion", 0);
    }
    private int childWrite(MilestoneTestSupport.Session leader, long projectId, long milestoneId, String operation) {
        return switch (operation) {
            case "create" -> status(leader, "POST", "/api/milestones", draft(projectId, "2026-12-01"));
            case "edit" -> status(leader, "PUT", "/api/milestones/" + milestoneId, change(0, "Update"));
            case "delete" -> status(leader, "DELETE", "/api/milestones/" + milestoneId + "?expectedVersion=0", null);
            default -> throw new AssertionError(operation);
        };
    }
    private record RaceResult(int first, int second) {}
    private RaceResult race(String firstName, Callable<Integer> firstWrite,
                            String secondName, Callable<Integer> secondWrite) throws Exception {
        try (ExecutorService workers = Executors.newVirtualThreadPerTaskExecutor()) {
            CountDownLatch firstDone = new CountDownLatch(1), release = new CountDownLatch(1);
            Future<Integer> first = workers.submit(() -> tx.execute(s -> {
                jdbc.execute("set local application_name='" + firstName + "'");
                int result = invoke(firstWrite);
                firstDone.countDown(); await(release);
                return result;
            }));
            assertThat(firstDone.await(10, TimeUnit.SECONDS)).isTrue();
            Future<Integer> second = workers.submit(() -> tx.execute(s -> {
                jdbc.execute("set local application_name='" + secondName + "'");
                return observed(s, invoke(secondWrite));
            }));
            awaitBlocked(secondName, second);
            release.countDown();
            return new RaceResult(first.get(10, TimeUnit.SECONDS), second.get(10, TimeUnit.SECONDS));
        }
    }
    private static int invoke(Callable<Integer> write) {
        try { return write.call(); }
        catch (Exception error) { throw new AssertionError(error); }
    }
    private static int observed(org.springframework.transaction.TransactionStatus transaction, int httpStatus) {
        // A handled 4xx still marks the joined service transaction rollback-only. Complete the loser by
        // explicitly rolling it back, so the HTTP result can be asserted after the winner commits.
        if (httpStatus >= 400) transaction.setRollbackOnly();
        return httpStatus;
    }
    private int status(MilestoneTestSupport.Session user, String method, String path, Object payload) {
        try { return send(user, method, path, payload).getStatus(); }
        catch (Exception error) { throw new AssertionError(error); }
    }
    private MockHttpServletResponse send(MilestoneTestSupport.Session user, String method, String path, Object payload)
        throws Exception {
        var request = org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request(HttpMethod.valueOf(method), path)
            .header("Authorization", user.authorization());
        if (payload != null) request.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(payload));
        return mvc.perform(request).andReturn().getResponse();
    }
    private int historyCount(long id, String event) {
        return jdbc.queryForObject("select count(*) from cf_milestone_history where milestone_id=? and event_type=?",
            Integer.class, id, event);
    }
    private int stageEventCount(long projectId, String event) {
        return jdbc.queryForObject("select count(*) from cf_milestone_history where project_id=? and event_type=?",
            Integer.class, projectId, event);
    }
    private int projectEventCount(long projectId, String event) {
        return jdbc.queryForObject("select count(*) from cf_project_history where project_id=? and event_type=?",
            Integer.class, projectId, event);
    }
    private void awaitBlocked(String name, Future<?> operation) throws Exception {
        long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (System.nanoTime() < until) {
            Boolean waiting = jdbc.queryForObject("select exists(select 1 from pg_stat_activity " +
                "where application_name=? and wait_event_type='Lock')", Boolean.class, name);
            if (Boolean.TRUE.equals(waiting)) return;
            if (operation.isDone()) {
                operation.get(1, TimeUnit.SECONDS);
                fail("Expected database lock wait: " + name);
            }
            Thread.sleep(25);
        }
        fail("Database lock wait not observed: " + name);
    }
    private static void await(CountDownLatch latch) {
        try { if (!latch.await(10, TimeUnit.SECONDS)) throw new AssertionError("barrier timeout"); }
        catch (InterruptedException error) { Thread.currentThread().interrupt(); throw new AssertionError(error); }
    }
}
