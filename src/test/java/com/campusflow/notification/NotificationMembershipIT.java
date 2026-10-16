package com.campusflow.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.campusflow.domain.enumeration.GlobalRole;
import java.sql.Connection;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;

@TestPropertySource(properties = "spring.datasource.hikari.maximum-pool-size=8")
class NotificationMembershipIT extends NotificationTestSupport {
    @Autowired DataSource dataSource;

    @Test
    void committedJoinRequestNotifiesOnlyTheCurrentLeaderWithItsRequestTarget() throws Exception {
        Fixture f = fixture("DRAFT");
        long requestId = requestJoin(f.outsider(), f.teamId());

        assertMembershipEvent(requestId, "JOIN_REQUEST", 0);
        assertThat(pollWorker()).isEqualTo(1);

        var leaderPage = body(list(f.leader(), 0, 20, false));
        assertThat(leaderPage.path("totalElements").asLong()).isEqualTo(1);
        var notice = leaderPage.path("content").get(0);
        assertThat(notice.path("type").asText()).isEqualTo("JOIN_REQUEST");
        assertThat(notice.path("targetType").asText()).isEqualTo("MEMBERSHIP_REQUEST");
        assertThat(notice.path("targetId").asLong()).isEqualTo(requestId);
        assertThat(notice.path("body").asText()).doesNotContain("Private project description", "eventKey", "CF12 project");
        assertThat(body(list(f.outsider(), 0, 20, false)).path("totalElements").asLong()).isZero();
        assertThat(jdbc.queryForObject("select project_id is null from cf_notification where recipient_id=? and object_id=?",
            Boolean.class, f.leader().id(), requestId)).isTrue();
    }

    @Test
    void invitationIsVisibleToItsNonmemberInviteeThroughScopedRequestResolverOnly() throws Exception {
        Fixture f = fixture("DRAFT");
        Session invitee = session(GlobalRole.STUDENT);
        long requestId = invite(f.leader(), f.teamId(), invitee.id());
        assertMembershipEvent(requestId, "INVITATION", 0);
        assertThat(pollWorker()).isEqualTo(1);

        var invitationList = body(list(invitee, 0, 20, false));
        assertThat(invitationList.path("totalElements").asLong()).isEqualTo(1);
        var invitation = invitationList.path("content").get(0);
        assertThat(invitation.path("type").asText()).isEqualTo("INVITATION");
        assertThat(invitation.path("targetType").asText()).isEqualTo("MEMBERSHIP_REQUEST");
        assertThat(invitation.path("targetId").asLong()).isEqualTo(requestId);
        assertThat(invitation.path("body").asText()).doesNotContain("Private project description", "CF12 project");
        assertThat(mvc.perform(get("/api/teams/{id}", f.teamId()).header("Authorization", invitee.bearer()))
            .andReturn().getResponse().getStatus()).isEqualTo(404);
        var requests = body(mvc.perform(get("/api/membership-requests").header("Authorization", invitee.bearer())).andReturn());
        assertThat(requests.toString()).contains("\"id\":" + requestId);
        assertThat(body(list(f.unselected(), 0, 20, false)).path("totalElements").asLong()).isZero();
        assertThat(read(f.leader(), invitation.path("id").asLong(), 0).getResponse().getStatus()).isEqualTo(404);

        setLocale(invitee.id(), "ru");
        assertThat(body(list(invitee, 0, 20, false)).path("content").get(0).path("title").asText()).contains("Приглаш");
        var read = read(invitee, invitation.path("id").asLong(), 0);
        assertThat(read.getResponse().getStatus()).isEqualTo(200);
        assertThat(body(read).path("version").asLong()).isEqualTo(1);
    }

    @Test
    void decisionsNotifyCurrentInitiatorAndStudentOnceAndHideObsoletePendingNotices() throws Exception {
        Fixture f = fixture("DRAFT");
        Session invitee = session(GlobalRole.STUDENT);
        long inviteId = invite(f.leader(), f.teamId(), invitee.id());
        assertThat(pollWorker()).isEqualTo(1);
        assertThat(decide(invitee, inviteId, "ACCEPT", 0).path("status").asText()).isEqualTo("ACCEPTED");
        assertMembershipEvent(inviteId, "MEMBERSHIP_DECIDED", 1);
        assertThat(pollWorker()).isEqualTo(1);

        assertThat(body(list(f.leader(), 0, 20, false)).path("totalElements").asLong()).isEqualTo(1);
        var studentPage = body(list(invitee, 0, 20, false));
        assertThat(studentPage.path("totalElements").asLong()).isEqualTo(1);
        var decision = studentPage.path("content").get(0);
        assertThat(decision.path("type").asText()).isEqualTo("MEMBERSHIP_DECIDED");
        assertThat(decision.path("targetType").asText()).isEqualTo("MEMBERSHIP_REQUEST");
        assertThat(decision.path("targetId").asLong()).isEqualTo(inviteId);
        assertThat(decision.path("body").asText()).doesNotContain("Private project description", "CF12 project");
        assertThat(jdbc.queryForObject("select count(*) from cf_notification where object_id=? and template_key='MEMBERSHIP_DECIDED'",
            Integer.class, inviteId)).isEqualTo(2);
        assertThat(jdbc.queryForObject("select count(distinct recipient_id) from cf_notification where object_id=? " +
            "and template_key='MEMBERSHIP_DECIDED'", Integer.class, inviteId)).isEqualTo(2);

        Session joinStudent = session(GlobalRole.STUDENT);
        long joinId = requestJoin(joinStudent, f.teamId());
        assertThat(pollWorker()).isEqualTo(1);
        assertThat(decide(f.leader(), joinId, "REJECT", 0).path("status").asText()).isEqualTo("REJECTED");
        assertThat(pollWorker()).isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from cf_notification where object_id=? " +
            "and template_key='MEMBERSHIP_DECIDED'", Integer.class, joinId)).isEqualTo(1);
        assertThat(body(list(joinStudent, 0, 20, false)).path("totalElements").asLong()).isEqualTo(1);
        assertThat(body(list(f.leader(), 0, 20, false)).path("totalElements").asLong()).isEqualTo(1);
        assertThat(body(list(f.leader(), 0, 20, false)).path("content").toString()).doesNotContain("JOIN_REQUEST");
    }

    @Test
    void concurrentDecisionSerializesOnTeamAndRecordsOnlyTheActualTransition() throws Exception {
        Fixture f = fixture("DRAFT");
        Session invitee = session(GlobalRole.STUDENT);
        long requestId = invite(f.leader(), f.teamId(), invitee.id());

        Connection blocker = dataSource.getConnection();
        blocker.setAutoCommit(false);
        try (var statement = blocker.prepareStatement("select id from cf_team where id=? for update")) {
            statement.setLong(1, f.teamId());
            statement.executeQuery().close();
        }
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> decideStatus(ready, start, invitee, requestId));
            var second = executor.submit(() -> decideStatus(ready, start, invitee, requestId));
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            awaitTeamWaiters(2);
            blocker.commit();
            assertThat(java.util.List.of(first.get(15, TimeUnit.SECONDS), second.get(15, TimeUnit.SECONDS)))
                .containsExactlyInAnyOrder(200, 409);
        } finally {
            blocker.rollback();
            blocker.close();
        }

        assertMembershipEvent(requestId, "MEMBERSHIP_DECIDED", 1);
        assertThat(jdbc.queryForObject("select event_key from cf_outbox_event where object_id=? " +
            "and event_type='MEMBERSHIP_DECIDED'", String.class, requestId)).endsWith("v1:ACCEPTED");
        assertThat(jdbc.queryForObject("select count(*) from cf_outbox_event where object_id=? " +
            "and event_type='MEMBERSHIP_DECIDED'", Integer.class, requestId)).isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from cf_team_member where team_id=? and user_id=? and left_at is null",
            Integer.class, f.teamId(), invitee.id())).isEqualTo(1);
        assertThat(pollWorker()).isEqualTo(2);
        assertThat(jdbc.queryForObject("select count(*) from cf_notification where object_id=? " +
            "and template_key='MEMBERSHIP_DECIDED'", Integer.class, requestId)).isEqualTo(2);
        assertThat(jdbc.queryForObject("select count(*) from cf_notification where object_id=? " +
            "and template_key='INVITATION'", Integer.class, requestId)).isZero();
    }

    @Test
    void rollbackCurrentLeaderChangeClosedTeamAndBlockedInviteeFilterDeliveryAndReads() throws Exception {
        Fixture f = fixture("DRAFT");
        long[] rolledBackRequestId = {0};
        assertThatThrownBy(() -> tx.executeWithoutResult(status -> {
            try {
                rolledBackRequestId[0] = requestJoin(f.outsider(), f.teamId());
            } catch (Exception failure) {
                throw new IllegalStateException(failure);
            }
            assertThat(pollWorker()).isZero();
            throw new AbortTransaction();
        })).isInstanceOf(AbortTransaction.class);
        assertThat(rolledBackRequestId[0]).isPositive();
        assertThat(jdbc.queryForObject("select count(*) from cf_outbox_event where event_type='JOIN_REQUEST' and object_id=? " +
            "and project_id is null", Integer.class, rolledBackRequestId[0])).isZero();
        assertThat(jdbc.queryForObject("select count(*) from cf_notification where template_key='JOIN_REQUEST' and object_id=?",
            Integer.class, rolledBackRequestId[0])).isZero();

        long requestId = requestJoin(f.outsider(), f.teamId());
        assertThat(pollWorker()).isEqualTo(1);
        assertThat(body(list(f.leader(), 0, 20, false)).path("totalElements").asLong()).isEqualTo(1);
        mvc.perform(post("/api/teams/{id}/transfer-leadership", f.teamId()).header("Authorization", f.leader().bearer())
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of(
                "successorId", f.member().id(), "expectedVersion", 0)))).andReturn();
        assertThat(body(list(f.leader(), 0, 20, false)).path("totalElements").asLong()).isZero();
        assertThat(body(list(f.member(), 0, 20, false)).path("totalElements").asLong()).isZero();

        long closedTeamId = createTeam(f.leader());
        long closedRequestId = requestJoin(f.outsider(), closedTeamId);
        assertThat(pollWorker()).isEqualTo(1);
        var closedNoticeId = jdbc.queryForObject("select id from cf_notification where recipient_id=? and object_id=? " +
            "and template_key='JOIN_REQUEST'", Long.class, f.leader().id(), closedRequestId);
        var close = mvc.perform(post("/api/admin/teams/{id}/close", closedTeamId).header("Authorization", f.admin().bearer())
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of("expectedVersion", 0)))).andReturn();
        assertThat(close.getResponse().getStatus()).isEqualTo(200);
        assertThat(read(f.leader(), closedNoticeId, 0).getResponse().getStatus()).isEqualTo(404);

        Session blockedInvitee = session(GlobalRole.STUDENT);
        long inviteRequestId = invite(f.member(), f.teamId(), blockedInvitee.id());
        assertThat(pollWorker()).isEqualTo(1);
        long inviteNoticeId = jdbc.queryForObject("select id from cf_notification where recipient_id=? and object_id=? " +
            "and template_key='INVITATION'", Long.class, blockedInvitee.id(), inviteRequestId);
        tx.executeWithoutResult(s -> jdbc.update("update jhi_user set activated=false where id=?", blockedInvitee.id()));
        assertThat(read(blockedInvitee, inviteNoticeId, 0).getResponse().getStatus()).isIn(401, 404);
        assertThat(jdbc.queryForObject("select count(*) from cf_notification_delivery where notification_id=? and channel='IN_APP'",
            Integer.class, inviteNoticeId)).isEqualTo(1);
        assertThat(requestId).isPositive();
    }

    private long requestJoin(Session student, long teamId) throws Exception {
        var response = mvc.perform(post("/api/teams/{teamId}/join-requests", teamId)
            .header("Authorization", student.bearer())).andReturn();
        assertThat(response.getResponse().getStatus()).isEqualTo(201);
        return body(response).path("id").asLong();
    }

    private long invite(Session leader, long teamId, long studentId) throws Exception {
        var response = mvc.perform(post("/api/teams/{teamId}/invitations", teamId)
            .header("Authorization", leader.bearer()).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsBytes(Map.of("userId", studentId)))).andReturn();
        assertThat(response.getResponse().getStatus()).isEqualTo(201);
        return body(response).path("id").asLong();
    }

    private tools.jackson.databind.JsonNode decide(Session actor, long requestId, String decision, long expectedVersion) throws Exception {
        var response = mvc.perform(post("/api/membership-requests/{id}/decision", requestId)
            .header("Authorization", actor.bearer()).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsBytes(Map.of("decision", decision, "expectedVersion", expectedVersion)))).andReturn();
        assertThat(response.getResponse().getStatus()).isEqualTo(200);
        return body(response);
    }

    private int decideStatus(CountDownLatch ready, CountDownLatch start, Session actor, long requestId) throws Exception {
        ready.countDown();
        if (!start.await(5, TimeUnit.SECONDS)) throw new IllegalStateException("Concurrent decisions were not released");
        return mvc.perform(post("/api/membership-requests/{id}/decision", requestId)
            .header("Authorization", actor.bearer()).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsBytes(Map.of("decision", "ACCEPT", "expectedVersion", 0))))
            .andReturn().getResponse().getStatus();
    }

    private void awaitTeamWaiters(int expected) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(8);
        while (System.nanoTime() < deadline) {
            int waiting = jdbc.queryForObject("select count(*) from pg_stat_activity where datname=current_database() " +
                "and wait_event_type='Lock' and query like '%cf_team%'", Integer.class);
            if (waiting >= expected) return;
            Thread.sleep(25);
        }
        throw new AssertionError("Expected " + expected + " real PostgreSQL Team lock waiters");
    }

    private long createTeam(Session leader) throws Exception {
        var response = mvc.perform(post("/api/teams").header("Authorization", leader.bearer())
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of(
                "name", "Closed notification team " + UUID.randomUUID(), "description", "Private fixture")))).andReturn();
        assertThat(response.getResponse().getStatus()).isEqualTo(201);
        return body(response).path("id").asLong();
    }

    private void assertMembershipEvent(long requestId, String type, long version) {
        assertThat(jdbc.queryForObject("select count(*) from cf_outbox_event where event_type=? and object_id=? " +
            "and project_id is null", Integer.class, type, requestId)).isEqualTo(1);
        assertThat(jdbc.queryForObject("select event_key from cf_outbox_event where event_type=? and object_id=?",
            String.class, type, requestId)).contains("membership-request", Long.toString(requestId), "v" + version);
    }

    private void setLocale(long userId, String locale) {
        tx.executeWithoutResult(s -> jdbc.update("update jhi_user set lang_key=? where id=?", locale, userId));
    }

    private static final class AbortTransaction extends RuntimeException {}
}
