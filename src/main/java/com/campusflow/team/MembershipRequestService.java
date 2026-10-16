package com.campusflow.team;

import com.campusflow.access.Actor;
import com.campusflow.domain.enumeration.MembershipRequestKind;
import com.campusflow.domain.enumeration.MembershipRequestStatus;
import com.campusflow.notification.BusinessEvent;
import com.campusflow.notification.DomainEvents;
import com.campusflow.shared.ApiException;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class MembershipRequestService {
    private final JdbcTemplate jdbc;
    private final TeamService teams;
    private final DomainEvents events;
    private final Clock clock;

    public MembershipRequestService(JdbcTemplate jdbc, TeamService teams, DomainEvents events, Clock clock) {
        this.jdbc = jdbc; this.teams = teams; this.events = events; this.clock = clock;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public MembershipRequestDTO requestJoin(Actor actor, long teamId) {
        teams.lockOpenTeam(teamId);
        teams.lockUsers(actor.userId());
        teams.requireStudent(actor);
        return create(teamId, actor.userId(), actor.userId(), MembershipRequestKind.JOIN_REQUEST);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public MembershipRequestDTO invite(Actor actor, long teamId, long userId) {
        teams.lockOpenTeam(teamId);
        teams.lockUsers(actor.userId(), userId);
        teams.requireStudent(actor);
        teams.requireLeader(teamId, actor.userId());
        requireInvitedStudent(userId);
        return create(teamId, userId, actor.userId(), MembershipRequestKind.INVITATION);
    }

    private MembershipRequestDTO create(long teamId, long userId, long initiatorId, MembershipRequestKind kind) {
        if (isMember(teamId, userId)) throw ApiException.conflict("membership.alreadyMember");
        if (pending(teamId, userId)) throw ApiException.conflict("membership.pending");
        long id = jdbc.queryForObject(
            "insert into cf_team_membership_request(team_id,user_id,initiated_by_user_id,kind,status,created_by_user_id) " +
                "values (?,?,?,?,'PENDING',?) returning id", Long.class,
            teamId, userId, initiatorId, kind.name(), initiatorId
        );
        recordEvent(id, "v0:" + kind.name(), kind.name(), initiatorId, userId, kind.name());
        return raw(id);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public MembershipRequestDTO decide(Actor actor, long requestId, RequestDecision decision, long expectedVersion) {
        if (decision == null) throw new ApiException(HttpStatus.BAD_REQUEST, "request.invalid");
        RequestState initial = state(requestId);
        teams.lockOpenTeam(initial.teamId());
        teams.lockUsers(actor.userId(), initial.userId(), initial.initiatorId());
        teams.requireCurrent(actor);
        RequestState current = state(requestId);
        requireVisible(actor, current);
        if (current.kind() == MembershipRequestKind.JOIN_REQUEST) {
            if (!leader(current.teamId(), actor.userId())) throw ApiException.forbidden();
        } else {
            if (actor.userId() != current.userId()) throw ApiException.forbidden();
            // An invitation from a former leader cannot silently bind the new leader's team.
            if (decision == RequestDecision.ACCEPT && !leader(current.teamId(), current.initiatorId()))
                throw ApiException.conflict("membership.invitationExpired");
        }
        if (current.version() != expectedVersion) throw ApiException.conflict("version.conflict");
        if (current.status() != MembershipRequestStatus.PENDING) throw ApiException.conflict("membership.notPending");
        if (isMember(current.teamId(), current.userId())) throw ApiException.conflict("membership.alreadyMember");
        if (decision == RequestDecision.ACCEPT) {
            requireInvitedStudent(current.userId());
            jdbc.update("insert into cf_team_member(team_id,user_id,role,joined_at,created_by_user_id) values (?,?,'MEMBER',now(),?)",
                current.teamId(), current.userId(), actor.userId());
        }
        String status = decision == RequestDecision.ACCEPT ? "ACCEPTED" : "REJECTED";
        jdbc.update("update cf_team_membership_request set status=?,decided_by_user_id=?,decided_at=now()," +
                "updated_by_user_id=?,updated_at=now(),version=version+1 where id=?",
            status, actor.userId(), actor.userId(), requestId);
        recordEvent(requestId, "v" + (current.version() + 1) + ":" + status, "MEMBERSHIP_DECIDED",
            actor.userId(), current.userId(), status);
        return raw(requestId);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public MembershipRequestDTO cancel(Actor actor, long requestId, long expectedVersion) {
        RequestState initial = state(requestId);
        teams.lockOpenTeam(initial.teamId());
        teams.lockUsers(actor.userId(), initial.userId(), initial.initiatorId());
        teams.requireCurrent(actor);
        RequestState current = state(requestId);
        requireVisible(actor, current);
        if (current.initiatorId() != actor.userId()) throw ApiException.forbidden();
        if (current.version() != expectedVersion) throw ApiException.conflict("version.conflict");
        if (current.status() != MembershipRequestStatus.PENDING) throw ApiException.conflict("membership.notPending");
        jdbc.update("update cf_team_membership_request set status='CANCELLED',decided_by_user_id=?,decided_at=now()," +
                "updated_by_user_id=?,updated_at=now(),version=version+1 where id=?",
            actor.userId(), actor.userId(), requestId);
        return raw(requestId);
    }

    @Transactional(readOnly = true)
    public List<MembershipRequestDTO> list(Actor actor, MembershipRequestStatus status, Long teamId) {
        teams.requireCurrent(actor);
        StringBuilder sql = new StringBuilder(
            "select r.id from cf_team_membership_request r join cf_team t on t.id=r.team_id " +
                "where t.deleted_at is null and (r.user_id=? or r.initiated_by_user_id=? or exists(" +
                "select 1 from cf_team_member m where m.team_id=r.team_id and m.user_id=? and m.role='LEADER' and m.left_at is null))"
        );
        List<Object> args = new ArrayList<>(List.of(actor.userId(), actor.userId(), actor.userId()));
        if (status != null) { sql.append(" and r.status=?"); args.add(status.name()); }
        if (teamId != null) { sql.append(" and r.team_id=?"); args.add(teamId); }
        sql.append(" order by r.id");
        return jdbc.queryForList(sql.toString(), Long.class, args.toArray()).stream().map(this::raw).toList();
    }

    private boolean pending(long teamId, long userId) {
        return Boolean.TRUE.equals(jdbc.queryForObject(
            "select exists(select 1 from cf_team_membership_request where team_id=? and user_id=? and status='PENDING')",
            Boolean.class, teamId, userId));
    }

    private void recordEvent(long requestId, String transitionKey, String eventType, long actorId, long subjectUserId,
                             String detailCode) {
        events.record(BusinessEvent.create("membership-request:" + requestId + ":" + transitionKey, eventType,
            requestId, null, new BusinessEvent.Payload(actorId, subjectUserId, detailCode), clock));
    }

    private boolean isMember(long teamId, long userId) {
        return Boolean.TRUE.equals(jdbc.queryForObject(
            "select exists(select 1 from cf_team_member where team_id=? and user_id=? and left_at is null)",
            Boolean.class, teamId, userId));
    }

    private boolean leader(long teamId, long userId) {
        return Boolean.TRUE.equals(jdbc.queryForObject(
            "select exists(select 1 from cf_team_member where team_id=? and user_id=? and role='LEADER' and left_at is null)",
            Boolean.class, teamId, userId));
    }

    private void requireVisible(Actor actor, RequestState request) {
        if (actor.userId() != request.userId() && actor.userId() != request.initiatorId() &&
            !leader(request.teamId(), actor.userId())) throw ApiException.notFound();
    }

    private void requireInvitedStudent(long userId) {
        Boolean valid = jdbc.queryForObject(
            "select exists(select 1 from jhi_user u where u.id=? and u.activated and u.deleted_at is null and cf_is_student(u.id))",
            Boolean.class, userId);
        if (!Boolean.TRUE.equals(valid)) throw ApiException.conflict("membership.studentUnavailable");
    }

    private RequestState state(long requestId) {
        RequestState state = jdbc.query("select team_id,user_id,initiated_by_user_id,kind,status,version " +
                "from cf_team_membership_request where id=?", rs -> rs.next() ? new RequestState(
                rs.getLong("team_id"), rs.getLong("user_id"), rs.getLong("initiated_by_user_id"),
                MembershipRequestKind.valueOf(rs.getString("kind")), MembershipRequestStatus.valueOf(rs.getString("status")),
                rs.getLong("version")) : null, requestId);
        if (state == null) throw ApiException.notFound();
        return state;
    }

    private MembershipRequestDTO raw(long requestId) {
        return jdbc.query(
            "select r.*,u.first_name student_first,u.last_name student_last," +
                "i.first_name initiator_first,i.last_name initiator_last " +
                "from cf_team_membership_request r join jhi_user u on u.id=r.user_id " +
                "join jhi_user i on i.id=r.initiated_by_user_id where r.id=?",
            rs -> rs.next() ? map(rs) : null, requestId);
    }

    private MembershipRequestDTO map(ResultSet rs) throws SQLException {
        return new MembershipRequestDTO(rs.getLong("id"), rs.getLong("team_id"),
            new UserSummaryDTO(rs.getLong("user_id"), TeamService.safe(rs.getString("student_first")), TeamService.safe(rs.getString("student_last"))),
            new UserSummaryDTO(rs.getLong("initiated_by_user_id"), TeamService.safe(rs.getString("initiator_first")), TeamService.safe(rs.getString("initiator_last"))),
            MembershipRequestKind.valueOf(rs.getString("kind")), MembershipRequestStatus.valueOf(rs.getString("status")),
            TeamService.instant(rs, "created_at"), TeamService.instant(rs, "decided_at"), rs.getLong("version"));
    }

    private record RequestState(long teamId, long userId, long initiatorId, MembershipRequestKind kind,
                                MembershipRequestStatus status, long version) {}
}
