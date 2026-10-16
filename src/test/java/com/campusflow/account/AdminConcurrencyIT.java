package com.campusflow.account;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import com.campusflow.IntegrationTest;
import com.campusflow.access.Actor;
import com.campusflow.domain.User;
import com.campusflow.domain.enumeration.GlobalRole;
import com.campusflow.repository.AuthorityRepository;
import com.campusflow.repository.UserRepository;
import com.campusflow.shared.ApiException;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

@IntegrationTest
@AutoConfigureMockMvc(print = MockMvcPrint.NONE, printOnlyOnFailure = false)
@TestPropertySource(properties = "spring.datasource.hikari.maximum-pool-size=8")
class AdminConcurrencyIT {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired DataSource dataSource;
    @Autowired TransactionTemplate transactions;
    @Autowired UserRepository users;
    @Autowired AuthorityRepository authorities;
    @Autowired org.springframework.security.crypto.password.PasswordEncoder passwords;
    @Autowired UserAdministrationService administration;

    private final List<Long> priorActiveAdmins = new ArrayList<>();
    private final List<Long> testUserIds = new ArrayList<>();

    @BeforeEach
    void isolateAvailableAdministrators() {
        transactions.executeWithoutResult(status -> {
            priorActiveAdmins.addAll(jdbc.query(
                "select u.id from jhi_user u join jhi_user_authority a on a.user_id=u.id " +
                    "where a.authority_name='ROLE_ADMIN' and u.activated and u.deleted_at is null",
                (rs, row) -> rs.getLong(1)
            ));
            for (Long id : priorActiveAdmins) jdbc.update("update jhi_user set activated=false where id=?", id);
        });
    }

    @AfterEach
    void restoreAdministrators() {
        AccountTestSupport.disableUsers(jdbc, transactions, testUserIds);
        transactions.executeWithoutResult(status -> {
            for (Long id : priorActiveAdmins) jdbc.update("update jhi_user set activated=true where id=? and deleted_at is null", id);
        });
    }

    @Test
    void twoConcurrentSelfDemotionsCannotRemoveTheLastAvailableAdministrator() throws Exception {
        User firstAdmin = newUser(GlobalRole.ADMIN, true, "last-admin-one");
        User secondAdmin = newUser(GlobalRole.ADMIN, true, "last-admin-two");
        String firstToken = login(firstAdmin);
        String secondToken = login(secondAdmin);
        Connection gateHolder = lockAdministrationGate();
        ExecutorService workers = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            Future<HttpResult> first = submitUpdate(workers, ready, start, firstToken, firstAdmin, "STUDENT", true, 0);
            Future<HttpResult> second = submitUpdate(workers, ready, start, secondToken, secondAdmin, "STUDENT", true, 0);
            awaitReady(ready);
            start.countDown();
            awaitGateWaiters(2);
            gateHolder.commit();

            HttpResult firstResult = first.get(20, TimeUnit.SECONDS);
            HttpResult secondResult = second.get(20, TimeUnit.SECONDS);
            long successes = List.of(firstResult, secondResult).stream().filter(result -> result.status() == 200).count();
            long lastAdminConflicts = List.of(firstResult, secondResult).stream()
                .filter(result -> result.status() == 409 && "admin.lastAvailable".equals(result.code())).count();
            if (successes != 1 || lastAdminConflicts != 1) {
                throw new AssertionError("Concurrent self-demotion did not preserve one available administrator: " + firstResult + ", " + secondResult);
            }
            int available = jdbc.queryForObject(
                "select count(*) from jhi_user u join jhi_user_authority a on a.user_id=u.id " +
                    "where a.authority_name='ROLE_ADMIN' and u.activated and u.deleted_at is null",
                Integer.class
            );
            if (available != 1) throw new AssertionError("Expected exactly one available administrator after concurrent demotions");
        } finally {
            start.countDown();
            closeGate(gateHolder);
            workers.shutdownNow();
        }
    }

    @Test
    void actorRevokedWhileWaitingAtTheAdminGateCannotMutateAnotherUser() throws Exception {
        User actorAdmin = newUser(GlobalRole.ADMIN, true, "revoked-actor");
        newUser(GlobalRole.ADMIN, true, "revocation-survivor");
        User target = newUser(GlobalRole.STUDENT, true, "revoked-target");
        String actorToken = login(actorAdmin);
        Connection gateHolder = lockAdministrationGate();
        ExecutorService workers = Executors.newFixedThreadPool(2);
        CountDownLatch firstReady = new CountDownLatch(1);
        CountDownLatch firstStart = new CountDownLatch(1);
        CountDownLatch secondReady = new CountDownLatch(1);
        CountDownLatch secondStart = new CountDownLatch(1);
        try {
            Future<HttpResult> selfDemotion = submitUpdate(workers, firstReady, firstStart, actorToken, actorAdmin, "STUDENT", true, 0);
            awaitReady(firstReady);
            firstStart.countDown();
            awaitGateWaiters(1);
            Future<HttpResult> updateOther = submitUpdate(workers, secondReady, secondStart, actorToken, target, "MENTOR", true, 0);
            awaitReady(secondReady);
            secondStart.countDown();
            awaitGateWaiters(2);
            gateHolder.commit();

            HttpResult firstResult = selfDemotion.get(20, TimeUnit.SECONDS);
            HttpResult secondResult = updateOther.get(20, TimeUnit.SECONDS);
            if (firstResult.status() != 200 || secondResult.status() != 401 || !"session.invalid".equals(secondResult.code())) {
                throw new AssertionError("Actor authorization was not rechecked after waiting on the admin gate: " + firstResult + ", " + secondResult);
            }
            String role = jdbc.queryForObject(
                "select a.authority_name from jhi_user_authority a where a.user_id=?", String.class, target.getId()
            );
            if (!"ROLE_USER".equals(role)) throw new AssertionError("Revoked actor changed another account after losing ADMIN");
        } finally {
            firstStart.countDown();
            secondStart.countDown();
            closeGate(gateHolder);
            workers.shutdownNow();
        }
    }

    @Test
    void disabledAdministratorCanChangeRoleWithoutCountingAsAnAvailableAdmin() throws Exception {
        User currentAdmin = newUser(GlobalRole.ADMIN, true, "disabled-admin-actor");
        User disabledAdmin = newUser(GlobalRole.ADMIN, false, "disabled-admin-target");
        HttpResult result = performUpdate(login(currentAdmin), disabledAdmin, "STUDENT", false, 0);
        if (result.status() != 200) throw new AssertionError("Disabled ADMIN role change was incorrectly rejected: " + result);
        String role = jdbc.queryForObject(
            "select a.authority_name from jhi_user_authority a where a.user_id=?", String.class, disabledAdmin.getId()
        );
        if (!"ROLE_USER".equals(role)) throw new AssertionError("Disabled administrator role was not updated");
    }

    @Test
    void deletingLastAdministratorIsRejectedAndBlockingThatAdminInvalidatesItsSession() throws Exception {
        User onlyAdmin = newUser(GlobalRole.ADMIN, true, "last-admin-delete");
        String token = login(onlyAdmin);
        var deletion = mvc.perform(delete("/api/admin/users/{id}", onlyAdmin.getId())
                .header("Authorization", bearer(token)).param("expectedVersion", "0"))
            .andReturn().getResponse();
        if (deletion.getStatus() != 409 || !"admin.lastAvailable".equals(json.readTree(deletion.getContentAsString()).path("code").asString())) {
            throw new AssertionError("Deleting the last available administrator was not rejected with the canonical conflict");
        }
        var stillCurrent = mvc.perform(get("/api/account").header("Authorization", bearer(token))).andReturn().getResponse();
        if (stillCurrent.getStatus() != 200) throw new AssertionError("Rejected last-admin deletion unexpectedly invalidated its session");

        HttpResult disableLastAdmin = performUpdate(token, onlyAdmin, "ADMIN", false, 0);
        boolean remainsEnabled = Boolean.TRUE.equals(jdbc.queryForObject("select activated from jhi_user where id=?", Boolean.class, onlyAdmin.getId()));
        if (disableLastAdmin.status() != 409 || !"admin.lastAvailable".equals(disableLastAdmin.code()) || !remainsEnabled) {
            throw new AssertionError("Disabling the last available administrator was not rejected with its account still enabled");
        }

        transactions.executeWithoutResult(status -> jdbc.update("update jhi_user set activated=false where id=?", onlyAdmin.getId()));
        var blocked = mvc.perform(get("/api/account").header("Authorization", bearer(token))).andReturn().getResponse();
        if (blocked.getStatus() != 401 || !"session.invalid".equals(json.readTree(blocked.getContentAsString()).path("code").asString())) {
            throw new AssertionError("A blocked ADMIN account kept access through its existing session");
        }
    }

    @Test
    void loadedTargetVersionAndAuthoritiesAreRefreshedAfterAnotherAdminCommits() throws Exception {
        User firstAdmin = newUser(GlobalRole.ADMIN, true, "stale-version-actor");
        User secondAdmin = newUser(GlobalRole.ADMIN, true, "stale-version-writer");
        User target = newUser(GlobalRole.STUDENT, true, "stale-version-target");
        String writerToken = login(secondAdmin);
        CountDownLatch targetLoaded = new CountDownLatch(1);
        CountDownLatch continueStaleTransaction = new CountDownLatch(1);
        ExecutorService worker = Executors.newSingleThreadExecutor();
        try {
            Future<String> staleAttempt = worker.submit(() -> {
                try {
                    transactions.executeWithoutResult(status -> {
                        User warmed = users.findOneWithAuthoritiesById(target.getId()).orElseThrow();
                        if (warmed.getVersion() != 0 || !"ROLE_USER".equals(warmed.getAuthorities().iterator().next().getName())) {
                            throw new AssertionError("Expected an initial STUDENT target at version zero");
                        }
                        targetLoaded.countDown();
                        await(continueStaleTransaction);
                        if (warmed.getVersion() != 0 || !"ROLE_USER".equals(warmed.getAuthorities().iterator().next().getName())) {
                            throw new AssertionError("Persistence context was unexpectedly refreshed before the administration call");
                        }
                        administration.update(actor(firstAdmin), target.getId(), updateRequest(target, "STUDENT", true, 0));
                    });
                    return "updated";
                } catch (ApiException exception) {
                    return exception.code();
                }
            });
            awaitReady(targetLoaded);
            HttpResult writer = performUpdate(writerToken, target, "MENTOR", true, 0);
            if (writer.status() != 200) throw new AssertionError("Concurrent writer failed to update the target: " + writer);
            continueStaleTransaction.countDown();
            String staleResult = staleAttempt.get(20, TimeUnit.SECONDS);
            if (!"version.conflict".equals(staleResult)) {
                throw new AssertionError("A stale preloaded target was not rejected after the concurrent update: " + staleResult);
            }
            String authority = jdbc.queryForObject("select authority_name from jhi_user_authority where user_id=?", String.class, target.getId());
            if (!"ROLE_MENTOR".equals(authority)) throw new AssertionError("Stale JPA mutation overwrote the concurrent authority change");
        } finally {
            continueStaleTransaction.countDown();
            worker.shutdownNow();
        }
    }

    private Future<HttpResult> submitUpdate(ExecutorService workers, CountDownLatch ready, CountDownLatch start,
            String token, User target, String role, boolean enabled, long expectedVersion) {
        return workers.submit(() -> {
            ready.countDown();
            if (!start.await(10, TimeUnit.SECONDS)) throw new AssertionError("Admin request start barrier timed out");
            return performUpdate(token, target, role, enabled, expectedVersion);
        });
    }

    private HttpResult performUpdate(String token, User target, String role, boolean enabled, long expectedVersion) throws Exception {
        var response = mvc.perform(put("/api/admin/users/{id}", target.getId())
                .header("Authorization", bearer(token)).contentType(MediaType.APPLICATION_JSON)
                .content(AccountTestSupport.userUpdateJson(json, role, enabled, expectedVersion, target.getEmail())))
            .andReturn().getResponse();
        String code = response.getContentAsString().isBlank() ? "" : json.readTree(response.getContentAsString()).path("code").asString();
        return new HttpResult(response.getStatus(), code);
    }

    private static AdminUserUpdateRequest updateRequest(User target, String role, boolean enabled, long expectedVersion) {
        return new AdminUserUpdateRequest("CF-03", "Changed", target.getEmail(), GlobalRole.valueOf(role), "en", enabled, expectedVersion);
    }

    private static Actor actor(User user) {
        return new Actor(user.getId(), GlobalRole.ADMIN, UUID.randomUUID());
    }

    private static void await(CountDownLatch latch) {
        try {
            if (!latch.await(15, TimeUnit.SECONDS)) throw new AssertionError("Admin concurrency barrier timed out");
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new AssertionError("Admin concurrency test was interrupted", exception);
        }
    }

    private Connection lockAdministrationGate() throws Exception {
        Connection connection = dataSource.getConnection();
        try (PreparedStatement statement = connection.prepareStatement(
                "select name from jhi_authority where name='ROLE_ADMIN' for update");
             ResultSet rows = statement.executeQuery()) {
            if (!rows.next()) throw new AssertionError("ROLE_ADMIN gate row is missing");
        } catch (Exception exception) {
            connection.close();
            throw exception;
        }
        return connection;
    }

    private void awaitGateWaiters(int expected) throws Exception {
        long deadline = System.nanoTime() + Duration.ofSeconds(10).toNanos();
        int count = 0;
        while (System.nanoTime() < deadline) {
            count = jdbc.queryForObject(
                "select count(*) from pg_stat_activity where datname=current_database() and wait_event_type='Lock' " +
                    "and lower(query) like '%jhi_authority%' and lower(query) like '%for update%'",
                Integer.class
            );
            if (count >= expected) return;
            Thread.sleep(25);
        }
        throw new AssertionError("Expected " + expected + " requests waiting on ROLE_ADMIN gate; observed " + count);
    }

    private static void awaitReady(CountDownLatch ready) throws InterruptedException {
        if (!ready.await(10, TimeUnit.SECONDS)) throw new AssertionError("Concurrent requests did not reach the start barrier");
    }

    private static void closeGate(Connection connection) {
        try {
            if (!connection.isClosed()) connection.rollback();
            connection.close();
        } catch (Exception ignored) {
            // The test assertion and request futures carry the relevant outcome.
        }
    }

    private User newUser(GlobalRole role, boolean enabled, String label) {
        User user = AccountTestSupport.createUser(users, authorities, passwords,
            "cf03-" + label + "-" + UUID.randomUUID() + "@example.org", role, enabled);
        testUserIds.add(user.getId());
        return user;
    }

    private String login(User user) throws Exception {
        return AccountTestSupport.login(mvc, json, user.getEmail(), AccountTestSupport.ADMIN_PASSWORD);
    }

    private static String bearer(String token) { return "Bearer " + token; }

    private record HttpResult(int status, String code) {}
}
