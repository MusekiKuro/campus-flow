package com.campusflow.project;

import com.campusflow.access.Actor;
import com.campusflow.domain.enumeration.GlobalRole;
import com.campusflow.domain.enumeration.ProjectEventType;
import com.campusflow.domain.enumeration.ProjectStatus;
import com.campusflow.notification.BusinessEvent;
import com.campusflow.notification.DomainEvents;
import com.campusflow.shared.ApiException;
import java.time.Clock;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class InitialReviewService {
    private final JdbcTemplate jdbc;
    private final ProjectWriteGuard guard;
    private final ProjectService projects;
    private final DomainEvents events;
    private final Clock clock;
    public InitialReviewService(JdbcTemplate jdbc, ProjectWriteGuard guard, ProjectService projects,
                                DomainEvents events, Clock clock) {
        this.jdbc = jdbc; this.guard = guard; this.projects = projects; this.events = events; this.clock = clock;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ProjectDTO transition(Actor actor, long projectId, InitialAction action, long expectedVersion, String reason) {
        var p = guard.lockProject(projectId);
        guard.lockUsers(actor.userId());
        guard.requireRead(actor, p);
        boolean mentorAction = action == InitialAction.APPROVE || action == InitialAction.REJECT;
        if (mentorAction) {
            if (actor.role() != GlobalRole.MENTOR || p.mentorId() == null || p.mentorId() != actor.userId())
                throw ApiException.forbidden();
        } else guard.requireLeader(actor, p);
        guard.requireVersion(p, expectedVersion);
        ProjectStatus from = p.status();
        ProjectStatus to;
        ProjectEventType event;
        switch (action) {
            case SUBMIT -> { requireStatus(from, ProjectStatus.DRAFT); to = ProjectStatus.SUBMITTED; event = ProjectEventType.SUBMITTED; }
            case WITHDRAW -> { requireStatus(from, ProjectStatus.SUBMITTED); to = ProjectStatus.DRAFT; event = ProjectEventType.WITHDRAWN; }
            case APPROVE -> { requireStatus(from, ProjectStatus.SUBMITTED); to = ProjectStatus.APPROVED; event = ProjectEventType.APPROVED; }
            case REJECT -> { requireStatus(from, ProjectStatus.SUBMITTED); to = ProjectStatus.REJECTED; event = ProjectEventType.REJECTED; reason = ProjectService.text(reason, 10000); }
            case REVISE -> { requireStatus(from, ProjectStatus.REJECTED); to = ProjectStatus.DRAFT; event = ProjectEventType.REVISED; }
            case START -> { requireStatus(from, ProjectStatus.APPROVED); to = ProjectStatus.IN_PROGRESS; event = ProjectEventType.STARTED; }
            default -> throw ApiException.conflict("state.conflict");
        }
        jdbc.update("update cf_project set status=?,version=version+1,updated_at=now(),updated_by_user_id=? where id=?",
            to.name(), actor.userId(), projectId);
        long historyId = projects.historyEvent(projectId, event, actor.userId(), from, to, reason);
        if (action == InitialAction.APPROVE || action == InitialAction.REJECT)
            record(projectId, historyId, action == InitialAction.APPROVE ? "PROJECT_APPROVED" : "PROJECT_REJECTED",
                actor.userId(), null, action == InitialAction.APPROVE ? "project.approved" : "project.rejected", "decision");
        return projects.raw(projectId);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ProjectDTO assignMentor(Actor actor, long projectId, MentorAssignmentRequest request) {
        var p = guard.lockProject(projectId);
        // Role changes lock the target User, but never go back to Team/Project.
        boolean candidateExists = guard.lockActorAndCandidate(actor.userId(), request.mentorId());
        guard.requireRead(actor, p);
        if (actor.role() != GlobalRole.ADMIN) throw ApiException.forbidden();
        guard.requireVersion(p, request.expectedVersion());
        if (p.status() == ProjectStatus.COMPLETED) throw ApiException.conflict("state.conflict");
        if (!candidateExists) throw ApiException.conflict("state.conflict");
        Boolean valid = jdbc.queryForObject("select exists(select 1 from jhi_user u where u.id=? and u.activated " +
            "and u.deleted_at is null and cf_is_mentor(u.id) and not exists(" +
            "select 1 from jhi_user_authority a where a.user_id=u.id and a.authority_name='ROLE_ADMIN'))",
            Boolean.class, request.mentorId());
        if (!Boolean.TRUE.equals(valid)) throw ApiException.conflict("state.conflict");
        if (request.mentorId().equals(p.mentorId())) return projects.raw(projectId);
        jdbc.update("update cf_project set mentor_id=?,version=version+1,updated_at=now(),updated_by_user_id=? where id=?",
            request.mentorId(), actor.userId(), projectId);
        long historyId = projects.historyEvent(projectId, ProjectEventType.MENTOR_ASSIGNED, actor.userId(), p.status(), p.status(), null);
        if (p.mentorId() != null)
            record(projectId, historyId, "MENTOR_ASSIGNED", actor.userId(), p.mentorId(), "mentor.assignmentEnded", "mentor-released");
        record(projectId, historyId, "MENTOR_ASSIGNED", actor.userId(), request.mentorId(), "mentor.assigned", "mentor-assigned");
        return projects.raw(projectId);
    }

    private void record(long projectId, long historyId, String type, long actorId, Long subjectId, String detail, String suffix) {
        events.record(BusinessEvent.create("project:" + projectId + ":history:" + historyId + ":" + suffix,
            type, historyId, projectId, new BusinessEvent.Payload(actorId, subjectId, detail), clock));
    }

    private static void requireStatus(ProjectStatus actual, ProjectStatus expected) {
        if (actual != expected) throw ApiException.conflict("state.conflict");
    }
}
