package com.campusflow.team;

import static org.assertj.core.api.Assertions.*;

import com.campusflow.IntegrationTest;
import com.campusflow.access.ProjectAccessPolicy;
import com.campusflow.domain.enumeration.MembershipRequestStatus;
import com.campusflow.shared.ApiException;
import java.sql.Connection;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import javax.sql.DataSource;
import org.springframework.dao.DataIntegrityViolationException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.test.context.TestPropertySource;

@IntegrationTest
@TestPropertySource(properties = "spring.datasource.hikari.maximum-pool-size=8")
class MembershipRequestIT {
    @Autowired TeamService teams;
    @Autowired MembershipRequestService requests;
    @Autowired JdbcTemplate jdbc;
    @Autowired TransactionTemplate tx;
    @Autowired ProjectAccessPolicy access;
    @Autowired tools.jackson.databind.ObjectMapper json;
    @Autowired DataSource dataSource;

    @Test
    void invitationRequiresStudentConsentAndDoesNotCreateProjectMember() {
        long leader = tx.execute(s -> TeamTestSupport.student(jdbc, "Invite", "Leader", "en"));
        long student = tx.execute(s -> TeamTestSupport.student(jdbc, "Invite", "Student", "en"));
        TeamDTO team = teams.create(TeamTestSupport.actor(leader), new TeamDraft("Invitation Team", "Description"));
        var invitation = requests.invite(TeamTestSupport.actor(leader), team.id(), student);
        assertThatThrownBy(() -> requests.decide(TeamTestSupport.actor(leader), invitation.id(), RequestDecision.ACCEPT, invitation.version()))
            .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.status().value()).isEqualTo(403));
        var accepted = requests.decide(TeamTestSupport.actor(student), invitation.id(), RequestDecision.ACCEPT, invitation.version());
        assertThat(accepted.status()).isEqualTo(MembershipRequestStatus.ACCEPTED);
        assertThat(jdbc.queryForObject("select count(*) from cf_team_member where team_id=? and user_id=? and left_at is null", Integer.class, team.id(), student)).isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from cf_project_member where user_id=?", Integer.class, student)).isZero();
        assertThatThrownBy(() -> requests.decide(TeamTestSupport.actor(student), invitation.id(), RequestDecision.ACCEPT, invitation.version()))
            .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.status().value()).isEqualTo(409));
    }

    @Test
    void oppositePendingKindAndAlreadyMemberConflict() {
        long leader = tx.execute(s -> TeamTestSupport.student(jdbc, "Join", "Leader", "en"));
        long student = tx.execute(s -> TeamTestSupport.student(jdbc, "Join", "Student", "en"));
        TeamDTO team = teams.create(TeamTestSupport.actor(leader), new TeamDraft("Join Team", "Description"));
        var join = requests.requestJoin(TeamTestSupport.actor(student), team.id());
        assertThatThrownBy(() -> requests.invite(TeamTestSupport.actor(leader), team.id(), student))
            .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.status().value()).isEqualTo(409));
        requests.decide(TeamTestSupport.actor(leader), join.id(), RequestDecision.ACCEPT, join.version());
        assertThatThrownBy(() -> requests.requestJoin(TeamTestSupport.actor(student), team.id()))
            .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.status().value()).isEqualTo(409));
    }

    @Test
    void joinRequestOnlyCurrentLeaderDecidesAndMembershipNeverGrantsProjectAccess() {
        long leader = tx.execute(s -> TeamTestSupport.student(jdbc, "Project", "Leader", "en"));
        long student = tx.execute(s -> TeamTestSupport.student(jdbc, "Project", "Student", "en"));
        TeamDTO team = teams.create(TeamTestSupport.actor(leader), new TeamDraft("Project Team", "Description"));
        long category = tx.execute(s -> jdbc.queryForObject(
            "insert into cf_category(name_kk,name_ru,name_en,active) values (?,?,?,true) returning id", Long.class,
            "K" + java.util.UUID.randomUUID(), "R" + java.util.UUID.randomUUID(), "E" + java.util.UUID.randomUUID()));
        java.util.Map<String, Long> projects = new java.util.LinkedHashMap<>();
        for (String state : new String[] {"SUBMITTED", "REVIEW", "COMPLETED"}) {
            long project = tx.execute(s -> jdbc.queryForObject(
                "insert into cf_project(team_id,category_id,title,description,status,start_date,deadline,submission_number,problem_flag) " +
                    "values (?,?,?,'Description',?,current_date,current_date+10,1,false) returning id",
                Long.class, team.id(), category, "Frozen " + state, state));
            projects.put(state, project);
        }
        var join = requests.requestJoin(TeamTestSupport.actor(student), team.id());
        assertThatThrownBy(() -> requests.decide(TeamTestSupport.actor(student), join.id(), RequestDecision.ACCEPT, join.version()))
            .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.status().value()).isEqualTo(403));
        requests.decide(TeamTestSupport.actor(leader), join.id(), RequestDecision.ACCEPT, join.version());
        for (var entry : projects.entrySet()) {
            long project = entry.getValue();
            assertThat(jdbc.queryForObject("select count(*) from cf_project_member where project_id=? and user_id=?", Integer.class, project, student)).isZero();
            assertThat(jdbc.queryForObject("select status from cf_project where id=?", String.class, project)).isEqualTo(entry.getKey());
            assertThatThrownBy(() -> access.requireRead(TeamTestSupport.actor(student), project))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.status().value()).isEqualTo(404));
        }
    }

    @Test
    void initiatorCanCancelWithStaleVersionRejectedAndHistoryRetained() {
        long leader = tx.execute(s -> TeamTestSupport.student(jdbc, "Cancel", "Leader", "en"));
        long student = tx.execute(s -> TeamTestSupport.student(jdbc, "Cancel", "Student", "en"));
        long other = tx.execute(s -> TeamTestSupport.student(jdbc, "Cancel", "Other", "en"));
        TeamDTO team = teams.create(TeamTestSupport.actor(leader), new TeamDraft("Cancel Team", "Description"));
        var first = requests.requestJoin(TeamTestSupport.actor(student), team.id());
        assertThatThrownBy(() -> requests.cancel(TeamTestSupport.actor(other), first.id(), first.version()))
            .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.status().value()).isEqualTo(404));
        assertThatThrownBy(() -> requests.cancel(TeamTestSupport.actor(student), first.id(), first.version()+1))
            .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.status().value()).isEqualTo(409));
        var cancelled = requests.cancel(TeamTestSupport.actor(student), first.id(), first.version());
        assertThat(cancelled.status()).isEqualTo(MembershipRequestStatus.CANCELLED);
        assertThat(cancelled.version()).isEqualTo(first.version()+1);
        var second = requests.requestJoin(TeamTestSupport.actor(student), team.id());
        assertThat(second.id()).isNotEqualTo(first.id());
        assertThat(requests.list(TeamTestSupport.actor(student), null, team.id())).extracting(MembershipRequestDTO::id)
            .contains(first.id(), second.id());
        assertThat(jdbc.queryForObject("select count(*) from cf_team_membership_request where team_id=? and user_id=?", Integer.class,
            team.id(), student)).isEqualTo(2);
    }

    @Test
    void pendingPairIsUniqueInPostgresqlRegardlessOfKind() {
        long leader = tx.execute(s -> TeamTestSupport.student(jdbc, "Index", "Leader", "en"));
        long student = tx.execute(s -> TeamTestSupport.student(jdbc, "Index", "Student", "en"));
        TeamDTO team = teams.create(TeamTestSupport.actor(leader), new TeamDraft("Index Team", "Description"));
        requests.requestJoin(TeamTestSupport.actor(student), team.id());
        assertThatThrownBy(() -> tx.executeWithoutResult(s -> jdbc.update(
            "insert into cf_team_membership_request(team_id,user_id,initiated_by_user_id,kind,status) " +
                "values (?,?,?,'INVITATION','PENDING')", team.id(), student, leader)))
            .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void changedRoleCanRejectOrCancelButCannotAcceptAndDisabledActorCannotAct() {
        long leader = tx.execute(s -> TeamTestSupport.student(jdbc, "Role", "Leader", "en"));
        long student = tx.execute(s -> TeamTestSupport.student(jdbc, "Role", "Student", "en"));
        TeamDTO team = teams.create(TeamTestSupport.actor(leader), new TeamDraft("Role Team", "Description"));
        var join = requests.requestJoin(TeamTestSupport.actor(student), team.id());
        tx.executeWithoutResult(s -> {
            jdbc.update("delete from jhi_user_authority where user_id=?", student);
            jdbc.update("insert into jhi_user_authority(user_id,authority_name) values (?,'ROLE_MENTOR')", student);
        });
        assertThat(requests.cancel(TeamTestSupport.actor(student, com.campusflow.domain.enumeration.GlobalRole.MENTOR), join.id(), join.version()).status())
            .isEqualTo(MembershipRequestStatus.CANCELLED);
        var invited = requests.invite(TeamTestSupport.actor(leader), team.id(), tx.execute(s -> TeamTestSupport.student(jdbc, "Role", "Recipient", "en")));
        long recipient = invited.student().id();
        tx.executeWithoutResult(s -> {
            jdbc.update("delete from jhi_user_authority where user_id=?", recipient);
            jdbc.update("insert into jhi_user_authority(user_id,authority_name) values (?,'ROLE_MENTOR')", recipient);
        });
        var mentorActor = TeamTestSupport.actor(recipient, com.campusflow.domain.enumeration.GlobalRole.MENTOR);
        assertThatThrownBy(() -> requests.decide(mentorActor, invited.id(), RequestDecision.ACCEPT, invited.version()))
            .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.status().value()).isEqualTo(409));
        assertThat(requests.decide(mentorActor, invited.id(), RequestDecision.REJECT, invited.version()).status())
            .isEqualTo(MembershipRequestStatus.REJECTED);
        tx.executeWithoutResult(s -> jdbc.update("update jhi_user set activated=false where id=?", recipient));
        assertThatThrownBy(() -> requests.list(mentorActor, null, null))
            .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.status().value()).isEqualTo(401));
    }

    @Test
    void requestDtoContainsOnlyCanonicalShallowIdentityFields() throws Exception {
        long leader = tx.execute(s -> TeamTestSupport.student(jdbc, "Shape", "Leader", "en"));
        long student = tx.execute(s -> TeamTestSupport.student(jdbc, "Shape", "Student", "en"));
        TeamDTO team = teams.create(TeamTestSupport.actor(leader), new TeamDraft("Shape Team", "Description"));
        var request = requests.requestJoin(TeamTestSupport.actor(student), team.id());
        var node = json.readTree(json.writeValueAsString(request));
        assertThat(node.properties().stream().map(java.util.Map.Entry::getKey).collect(java.util.stream.Collectors.toSet()))
            .isEqualTo(Set.of("id", "teamId", "student", "initiator", "kind", "status", "createdAt", "version"));
        assertThat(node.path("student").properties().stream().map(java.util.Map.Entry::getKey).collect(java.util.stream.Collectors.toSet()))
            .isEqualTo(Set.of("id", "firstName", "lastName"));
    }

    @Test
    void concurrentDoubleAcceptanceWaitsForActualTeamLockAndCreatesOneMembership() throws Exception {
        long leader = tx.execute(s -> TeamTestSupport.student(jdbc, "Double", "Leader", "en"));
        long student = tx.execute(s -> TeamTestSupport.student(jdbc, "Double", "Student", "en"));
        TeamDTO team = teams.create(TeamTestSupport.actor(leader), new TeamDraft("Double Team", "Description"));
        var join = requests.requestJoin(TeamTestSupport.actor(student), team.id());
        Connection blocker = lockTeam(team.id());
        ExecutorService workers = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            Future<String> first = workers.submit(() -> { start.await(); return attemptAccept(leader, join); });
            Future<String> second = workers.submit(() -> { start.await(); return attemptAccept(leader, join); });
            start.countDown();
            awaitTeamWaiters(2);
            blocker.commit();
            assertThat(List.of(first.get(15, TimeUnit.SECONDS), second.get(15, TimeUnit.SECONDS)))
                .containsExactlyInAnyOrder("ACCEPTED", "409");
            assertThat(jdbc.queryForObject("select count(*) from cf_team_member where team_id=? and user_id=? and left_at is null",
                Integer.class, team.id(), student)).isEqualTo(1);
            assertThat(jdbc.queryForObject("select version from cf_team_membership_request where id=?", Long.class, join.id()))
                .isEqualTo(join.version()+1);
        } finally {
            start.countDown();
            blocker.rollback();
            blocker.close();
            workers.shutdownNow();
        }
    }

    @Test
    void concurrentAcceptAndCancelLeaveOneTerminalState() throws Exception {
        long leader = tx.execute(s -> TeamTestSupport.student(jdbc, "Race", "Leader", "en"));
        long student = tx.execute(s -> TeamTestSupport.student(jdbc, "Race", "Student", "en"));
        TeamDTO team = teams.create(TeamTestSupport.actor(leader), new TeamDraft("Race Team", "Description"));
        var join = requests.requestJoin(TeamTestSupport.actor(student), team.id());
        Connection blocker = lockTeam(team.id());
        ExecutorService workers = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            Future<String> accept = workers.submit(() -> { start.await(); return attemptAccept(leader, join); });
            Future<String> cancel = workers.submit(() -> {
                start.await();
                try { return requests.cancel(TeamTestSupport.actor(student), join.id(), join.version()).status().name(); }
                catch (ApiException conflict) { return Integer.toString(conflict.status().value()); }
            });
            start.countDown();
            awaitTeamWaiters(2);
            blocker.commit();
            var outcomes = List.of(accept.get(15, TimeUnit.SECONDS), cancel.get(15, TimeUnit.SECONDS));
            assertThat(outcomes).contains("409").containsAnyOf("ACCEPTED", "CANCELLED");
            int members = jdbc.queryForObject("select count(*) from cf_team_member where team_id=? and user_id=? and left_at is null",
                Integer.class, team.id(), student);
            assertThat(members).isEqualTo(outcomes.contains("ACCEPTED") ? 1 : 0);
            assertThat(jdbc.queryForObject("select status from cf_team_membership_request where id=?", String.class, join.id()))
                .isIn("ACCEPTED", "CANCELLED");
        } finally {
            start.countDown();
            blocker.rollback();
            blocker.close();
            workers.shutdownNow();
        }
    }

    private String attemptAccept(long leader, MembershipRequestDTO request) {
        try { return requests.decide(TeamTestSupport.actor(leader), request.id(), RequestDecision.ACCEPT, request.version()).status().name(); }
        catch (ApiException conflict) { return Integer.toString(conflict.status().value()); }
    }

    private Connection lockTeam(long teamId) throws Exception {
        Connection connection = dataSource.getConnection();
        connection.setAutoCommit(false);
        try (var statement = connection.prepareStatement("select id from cf_team where id=? for update")) {
            statement.setLong(1, teamId);
            statement.executeQuery().close();
        }
        return connection;
    }

    private void awaitTeamWaiters(int expected) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(8);
        while (System.nanoTime() < deadline) {
            int waiting = jdbc.queryForObject(
                "select count(*) from pg_stat_activity where datname=current_database() and wait_event_type='Lock' " +
                    "and query like '%cf_team%'", Integer.class);
            if (waiting >= expected) return;
            Thread.sleep(25);
        }
        throw new AssertionError("Expected " + expected + " real PostgreSQL Team lock waiters");
    }
}
