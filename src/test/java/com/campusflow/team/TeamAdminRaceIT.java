package com.campusflow.team;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import com.campusflow.IntegrationTest;
import com.campusflow.domain.enumeration.GlobalRole;
import com.campusflow.shared.ApiException;
import com.campusflow.repository.UserRepository;
import java.sql.Connection;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

@IntegrationTest
@AutoConfigureMockMvc(print = MockMvcPrint.NONE, printOnlyOnFailure = false)
@TestPropertySource(properties = "spring.datasource.hikari.maximum-pool-size=8")
class TeamAdminRaceIT {
    @Autowired TeamService teams;
    @Autowired MembershipRequestService requests;
    @Autowired JdbcTemplate jdbc;
    @Autowired TransactionTemplate tx;
    @Autowired DataSource dataSource;
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired PasswordEncoder passwords;
    @Autowired UserRepository users;

    @Test
    void adminRoleChangeFirstMakesWaitingAcceptanceRejectCurrentNonStudent() throws Exception {
        Setup setup = setup();
        Connection blocker = lock("select id from cf_team where id=? for update", setup.teamId());
        ExecutorService workers = Executors.newSingleThreadExecutor();
        try {
            Future<String> acceptance = workers.submit(() -> accept(setup));
            awaitWaiter("cf_team");
            assertThat(updateRole(setup, "MENTOR")).isEqualTo(200);
            blocker.commit();
            assertThat(acceptance.get(15, TimeUnit.SECONDS)).isEqualTo("409");
            assertThat(memberCount(setup)).isZero();
        } finally {
            blocker.rollback(); blocker.close(); workers.shutdownNow();
        }
    }

    @Test
    void acceptanceFirstMakesWaitingAdminRoleChangeRejectLinkedStudent() throws Exception {
        Setup setup = setup();
        Connection blocker = lock("select id from jhi_user where id=? for update", setup.studentId());
        ExecutorService workers = Executors.newFixedThreadPool(2);
        try {
            Future<String> acceptance = workers.submit(() -> accept(setup));
            awaitWaiter("jhi_user");
            Future<Integer> admin = workers.submit(() -> updateRole(setup, "MENTOR"));
            awaitWaiter("jhi_user", 2);
            blocker.commit();
            assertThat(acceptance.get(15, TimeUnit.SECONDS)).isEqualTo("ACCEPTED");
            assertThat(admin.get(15, TimeUnit.SECONDS)).isEqualTo(409);
            assertThat(memberCount(setup)).isEqualTo(1);
            assertThat(jdbc.queryForObject("select authority_name from jhi_user_authority where user_id=?", String.class,
                setup.studentId())).isEqualTo("ROLE_USER");
        } finally {
            blocker.rollback(); blocker.close(); workers.shutdownNow();
        }
    }

    @Test
    void adminRoleChangeFirstMakesWaitingTeamCreationRollBack() throws Exception {
        Setup setup = setup();
        long before = jdbc.queryForObject("select count(*) from cf_team", Long.class);
        Connection blocker = lock("select id from jhi_user where id=? for update", setup.studentId());
        ExecutorService workers = Executors.newFixedThreadPool(2);
        try {
            Future<Integer> admin = workers.submit(() -> updateRole(setup, "MENTOR"));
            awaitWaiter("jhi_user");
            Future<String> create = workers.submit(() -> createTeam(setup.studentId()));
            awaitWaiter("jhi_user", 2);
            blocker.commit();
            assertThat(admin.get(15, TimeUnit.SECONDS)).isEqualTo(200);
            assertThat(create.get(15, TimeUnit.SECONDS)).isEqualTo("401");
            assertThat(jdbc.queryForObject("select count(*) from cf_team", Long.class)).isEqualTo(before);
        } finally {
            blocker.rollback(); blocker.close(); workers.shutdownNow();
        }
    }

    @Test
    void teamCreationFirstMakesWaitingAdminRoleChangeRejectLinkedStudent() throws Exception {
        Setup setup = setup();
        long before = jdbc.queryForObject("select count(*) from cf_team", Long.class);
        Connection blocker = lock("select id from jhi_user where id=? for update", setup.studentId());
        ExecutorService workers = Executors.newFixedThreadPool(2);
        try {
            Future<String> create = workers.submit(() -> createTeam(setup.studentId()));
            awaitWaiter("jhi_user");
            Future<Integer> admin = workers.submit(() -> updateRole(setup, "MENTOR"));
            awaitWaiter("jhi_user", 2);
            blocker.commit();
            assertThat(create.get(15, TimeUnit.SECONDS)).isEqualTo("CREATED");
            assertThat(admin.get(15, TimeUnit.SECONDS)).isEqualTo(409);
            assertThat(jdbc.queryForObject("select count(*) from cf_team", Long.class)).isEqualTo(before+1);
            assertThat(jdbc.queryForObject("select count(*) from cf_team_member where user_id=? and role='LEADER' and left_at is null",
                Integer.class, setup.studentId())).isEqualTo(1);
        } finally {
            blocker.rollback(); blocker.close(); workers.shutdownNow();
        }
    }

    @Test
    void warmedJpaUserDoesNotOverrideFreshRoleCheckInTeamCreate() throws Exception {
        long outsider = tx.execute(s -> TeamTestSupport.student(jdbc, "Warm", "Student", "en"));
        var actor = TeamTestSupport.actor(outsider);
        long before = jdbc.queryForObject("select count(*) from cf_team", Long.class);
        assertThatThrownBy(() -> tx.executeWithoutResult(status -> {
            // Warm an entity in this transaction's persistence context before an external role change.
            var user = users.findOneWithAuthoritiesById(outsider).orElseThrow();
            assertThat(user.getAuthorities()).hasSize(1);
            ExecutorService worker = Executors.newSingleThreadExecutor();
            try {
                worker.submit(() -> {
                    tx.executeWithoutResult(s -> {
                        jdbc.update("delete from jhi_user_authority where user_id=?", outsider);
                        jdbc.update("insert into jhi_user_authority(user_id,authority_name) values (?,'ROLE_MENTOR')", outsider);
                    });
                }).get(10, TimeUnit.SECONDS);
                teams.create(actor, new TeamDraft("Should Roll Back", "Description"));
            } catch (java.util.concurrent.ExecutionException | java.util.concurrent.TimeoutException | InterruptedException error) {
                throw new RuntimeException(error);
            } finally { worker.shutdownNow(); }
        })).isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.status().value()).isEqualTo(401));
        assertThat(jdbc.queryForObject("select count(*) from cf_team", Long.class)).isEqualTo(before);
    }

    private Setup setup() throws Exception {
        long leader = tx.execute(s -> TeamTestSupport.student(jdbc, "AdminRace", "Leader", "en"));
        long student = tx.execute(s -> TeamTestSupport.student(jdbc, "AdminRace", "Student", "en"));
        TeamDTO team = teams.create(TeamTestSupport.actor(leader), new TeamDraft("Admin Race " + UUID.randomUUID(), "Description"));
        var join = requests.requestJoin(TeamTestSupport.actor(student), team.id());
        String adminEmail = "cf04-admin-" + UUID.randomUUID() + "@example.test";
        long admin = tx.execute(s -> {
            long id = jdbc.queryForObject(
                "insert into jhi_user(id,login,password_hash,first_name,last_name,email,activated,lang_key,created_by,created_date) " +
                    "values (nextval('sequence_generator'),?,?,?,?,?,true,'en','system',now()) returning id",
                Long.class, "cf-" + UUID.randomUUID(), passwords.encode("cf04-test-password"), "Admin", "Actor", adminEmail);
            jdbc.update("insert into jhi_user_authority(user_id,authority_name) values (?,'ROLE_ADMIN')", id);
            return id;
        });
        var login = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsBytes(Map.of("email", adminEmail, "password", "cf04-test-password")))).andReturn().getResponse();
        assertThat(login.getStatus()).isEqualTo(200);
        String token = json.readTree(login.getContentAsString()).path("token").asText();
        return new Setup(team.id(), leader, student, join.id(), join.version(), token);
    }

    private String accept(Setup setup) {
        try {
            return requests.decide(TeamTestSupport.actor(setup.leaderId()), setup.requestId(), RequestDecision.ACCEPT,
                setup.requestVersion()).status().name();
        } catch (ApiException error) { return Integer.toString(error.status().value()); }
    }

    private String createTeam(long studentId) {
        try {
            teams.create(TeamTestSupport.actor(studentId), new TeamDraft("Creation Race " + UUID.randomUUID(), "Description"));
            return "CREATED";
        } catch (ApiException error) { return Integer.toString(error.status().value()); }
    }

    private int updateRole(Setup setup, String role) throws Exception {
        var response = mvc.perform(put("/api/admin/users/{id}", setup.studentId())
            .header("Authorization", "Bearer " + setup.adminToken()).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsBytes(Map.of("firstName", "AdminRace", "lastName", "Student",
                "email", "race-" + setup.studentId() + "@example.test", "preferredLocale", "en",
                "role", role, "enabled", true, "expectedVersion", 0)))).andReturn().getResponse();
        return response.getStatus();
    }

    private int memberCount(Setup setup) {
        return jdbc.queryForObject("select count(*) from cf_team_member where team_id=? and user_id=? and left_at is null",
            Integer.class, setup.teamId(), setup.studentId());
    }

    private Connection lock(String sql, long id) throws Exception {
        Connection connection = dataSource.getConnection();
        connection.setAutoCommit(false);
        try (var statement = connection.prepareStatement(sql)) {
            statement.setLong(1, id); statement.executeQuery().close();
        }
        return connection;
    }

    private void awaitWaiter(String table) throws InterruptedException { awaitWaiter(table, 1); }
    private void awaitWaiter(String table, int expected) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(8);
        while (System.nanoTime() < deadline) {
            int waiting = jdbc.queryForObject("select count(*) from pg_stat_activity where datname=current_database() " +
                "and wait_event_type='Lock' and query like ?", Integer.class, "%" + table + "%");
            if (waiting >= expected) return;
            Thread.sleep(25);
        }
        throw new AssertionError("Expected actual PostgreSQL lock waiters for " + table);
    }

    private record Setup(long teamId, long leaderId, long studentId, long requestId, long requestVersion,
                         String adminToken) {}
}
