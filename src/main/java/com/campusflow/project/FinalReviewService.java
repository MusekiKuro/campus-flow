package com.campusflow.project;

import com.campusflow.access.Actor;
import com.campusflow.access.ProjectAccessPolicy;
import com.campusflow.domain.enumeration.GlobalRole;
import com.campusflow.domain.enumeration.ProjectEventType;
import com.campusflow.domain.enumeration.ProjectStatus;
import com.campusflow.notification.BusinessEvent;
import com.campusflow.notification.DomainEvents;
import com.campusflow.shared.ApiException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class FinalReviewService {
    private final JdbcTemplate jdbc;
    private final ProjectWriteGuard writes;
    private final ProjectAccessPolicy access;
    private final ProjectService projects;
    private final DomainEvents events;
    private final Clock clock;

    public FinalReviewService(JdbcTemplate jdbc, ProjectWriteGuard writes, ProjectAccessPolicy access,
                              ProjectService projects, DomainEvents events, Clock clock) {
        this.jdbc = jdbc;
        this.writes = writes;
        this.access = access;
        this.projects = projects;
        this.events = events;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public SubmissionReadinessDTO readiness(Actor actor, long projectId) {
        access.requireRead(actor, projectId);
        return readiness(projectId);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ProjectDTO submit(Actor actor, long projectId, Long expectedVersion) {
        ProjectWriteGuard.LockedProject project = writes.lockProject(projectId);

        // Lock every linked User before filtering blocked, deleted, or role-changed participants.
        List<Long> linkedUsers = linkedParticipantIds(projectId);
        List<Long> userLocks = new ArrayList<>(linkedUsers.size() + 1);
        userLocks.add(actor.userId());
        userLocks.addAll(linkedUsers);
        writes.lockUsers(userLocks.stream().mapToLong(Long::longValue).toArray());

        writes.requireLeader(actor, project);
        writes.requireVersion(project, expectedVersion);
        requireStatus(project.status(), ProjectStatus.IN_PROGRESS);

        SubmissionReadinessDTO readiness = readiness(projectId);
        if (readiness.taskCount() < 1 || !readiness.allTasksDone() || !readiness.allMilestonesCompleted())
            throw ApiException.conflict("state.conflict");

        // Recompute after the User locks so concurrent account changes have a single ordering with this snapshot.
        List<SubmissionMemberCapture> participants = currentParticipants(projectId);
        Instant submittedAt = clock.instant();
        jdbc.update("update cf_project set status='REVIEW',submission_number=submission_number+1,last_submitted_at=?," +
                "version=version+1,updated_at=?,updated_by_user_id=? where id=?",
            Timestamp.from(submittedAt), Timestamp.from(submittedAt), actor.userId(), projectId);
        projects.historyEvent(projectId, ProjectEventType.FINAL_SUBMITTED, actor.userId(), ProjectStatus.IN_PROGRESS,
            ProjectStatus.REVIEW, null);
        int submissionNumber = projectSubmissionNumber(projectId);
        for (SubmissionMemberCapture participant : participants) {
            jdbc.update("insert into cf_submission_member_snapshot(project_id,submission_number,user_id,source,captured_at," +
                    "created_by_user_id,updated_by_user_id) values (?,?,?,?,?,?,?)",
                projectId, submissionNumber, participant.userId(), participant.source(), Timestamp.from(submittedAt),
                actor.userId(), actor.userId());
        }
        return projects.raw(projectId);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ProjectDTO returnForChanges(Actor actor, long projectId, ReasonedProjectActionRequest request) {
        ProjectWriteGuard.LockedProject project = writes.lockProject(projectId);
        writes.lockUsers(actor.userId());
        requireAssignedMentor(actor, project);
        writes.requireVersion(project, request.expectedVersion());
        requireStatus(project.status(), ProjectStatus.REVIEW);

        String reason = ProjectService.text(request.reason(), 10000);
        jdbc.update("update cf_project set status='IN_PROGRESS',version=version+1,updated_at=?,updated_by_user_id=? where id=?",
            Timestamp.from(clock.instant()), actor.userId(), projectId);
        projects.historyEvent(projectId, ProjectEventType.RETURNED, actor.userId(), ProjectStatus.REVIEW,
            ProjectStatus.IN_PROGRESS, reason);
        return projects.raw(projectId);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public EvaluationDTO accept(Actor actor, long projectId, EvaluationRequest request) {
        ProjectWriteGuard.LockedProject project = writes.lockProject(projectId);
        writes.lockUsers(actor.userId());
        requireAssignedMentor(actor, project);
        writes.requireVersion(project, request.expectedVersion());
        requireStatus(project.status(), ProjectStatus.REVIEW);

        String feedback = ProjectService.text(request.feedback(), 10000);
        int total = request.ideaScore() + request.implementationScore() + request.taskScore() +
            request.technicalScore() + request.presentationScore();
        Long evaluationId = jdbc.queryForObject("insert into cf_evaluation(project_id,mentor_id,idea_score," +
                "implementation_score,task_score,technical_score,presentation_score,total_score,feedback," +
                "created_by_user_id,updated_by_user_id) values (?,?,?,?,?,?,?,?,?,?,?) returning id",
            Long.class, projectId, actor.userId(), request.ideaScore(), request.implementationScore(), request.taskScore(),
            request.technicalScore(), request.presentationScore(), total, feedback, actor.userId(), actor.userId());

        Instant completedAt = clock.instant();
        jdbc.update("update cf_project set status='COMPLETED',version=version+1,updated_at=?,updated_by_user_id=? where id=?",
            Timestamp.from(completedAt), actor.userId(), projectId);
        projects.historyEvent(projectId, ProjectEventType.COMPLETED, actor.userId(), ProjectStatus.REVIEW,
            ProjectStatus.COMPLETED, null);
        events.record(BusinessEvent.create("project:" + projectId + ":evaluation:" + evaluationId + ":received",
            "EVALUATION_RECEIVED", evaluationId, projectId,
            new BusinessEvent.Payload(actor.userId(), null, "evaluation.received"), clock));
        return evaluation(projectId);
    }

    @Transactional(readOnly = true)
    public EvaluationDTO evaluation(Actor actor, long projectId) {
        access.requireRead(actor, projectId);
        return evaluation(projectId);
    }

    @Transactional(readOnly = true)
    public List<SubmissionMemberDTO> submissionMembers(Actor actor, long projectId) {
        access.requireRead(actor, projectId);
        return jdbc.query("select s.submission_number,s.source,u.id,u.first_name,u.last_name " +
                "from cf_submission_member_snapshot s join jhi_user u on u.id=s.user_id " +
                "where s.project_id=? order by s.submission_number,s.id",
            (rs, row) -> new SubmissionMemberDTO(rs.getInt("submission_number"),
                new UserSummaryDTO(rs.getLong("id"), ProjectService.safe(rs.getString("first_name")),
                    ProjectService.safe(rs.getString("last_name"))), "LEADER".equals(rs.getString("source"))), projectId);
    }

    private SubmissionReadinessDTO readiness(long projectId) {
        int[] tasks = jdbc.queryForObject("select count(*)::integer task_count," +
                "count(*) filter(where status='DONE')::integer done_count from cf_task " +
                "where project_id=? and deleted_at is null",
            (rs, row) -> new int[] {rs.getInt("task_count"), rs.getInt("done_count")}, projectId);
        int[] milestones = jdbc.queryForObject("select count(*)::integer total_count," +
                "count(*) filter(where status='COMPLETED')::integer completed_count from cf_milestone " +
                "where project_id=? and deleted_at is null",
            (rs, row) -> new int[] {rs.getInt("total_count"), rs.getInt("completed_count")}, projectId);
        return new SubmissionReadinessDTO(tasks[0], tasks[0] == tasks[1], milestones[0] == milestones[1]);
    }

    private List<Long> linkedParticipantIds(long projectId) {
        return jdbc.queryForList("select distinct tm.user_id from cf_project p " +
                "join cf_team_member tm on tm.team_id=p.team_id and tm.left_at is null " +
                "left join cf_project_member pm on pm.project_id=p.id and pm.user_id=tm.user_id and pm.left_at is null " +
                "where p.id=? and (tm.role='LEADER' or pm.id is not null) order by tm.user_id", Long.class, projectId);
    }

    private List<SubmissionMemberCapture> currentParticipants(long projectId) {
        return jdbc.query("select distinct tm.user_id,case when tm.role='LEADER' then 'LEADER' else 'PROJECT_MEMBER' end source " +
                "from cf_project p join cf_team t on t.id=p.team_id " +
                "join cf_team_member tm on tm.team_id=t.id and tm.left_at is null " +
                "join jhi_user u on u.id=tm.user_id " +
                "left join cf_project_member pm on pm.project_id=p.id and pm.user_id=tm.user_id and pm.left_at is null " +
                "where p.id=? and p.deleted_at is null and t.deleted_at is null and t.closed_at is null " +
                "and u.activated=true and u.deleted_at is null and cf_is_student(u.id) " +
                "and (tm.role='LEADER' or pm.id is not null) order by tm.user_id",
            (rs, row) -> new SubmissionMemberCapture(rs.getLong("user_id"), rs.getString("source")), projectId);
    }

    private int projectSubmissionNumber(long projectId) {
        return jdbc.queryForObject("select submission_number from cf_project where id=?", Integer.class, projectId);
    }

    private EvaluationDTO evaluation(long projectId) {
        return jdbc.query("select e.id,e.project_id,e.idea_score,e.implementation_score,e.task_score,e.technical_score," +
                "e.presentation_score,e.total_score,e.feedback,e.created_at,e.updated_at,e.version," +
                "u.id mentor_id,u.first_name mentor_first_name,u.last_name mentor_last_name " +
                "from cf_evaluation e join jhi_user u on u.id=e.mentor_id where e.project_id=?",
            rs -> {
                if (!rs.next()) throw ApiException.notFound();
                return new EvaluationDTO(rs.getLong("id"), rs.getLong("project_id"),
                    new UserSummaryDTO(rs.getLong("mentor_id"), ProjectService.safe(rs.getString("mentor_first_name")),
                        ProjectService.safe(rs.getString("mentor_last_name"))), rs.getInt("idea_score"),
                    rs.getInt("implementation_score"), rs.getInt("task_score"), rs.getInt("technical_score"),
                    rs.getInt("presentation_score"), rs.getInt("total_score"), rs.getString("feedback"),
                    ProjectService.instant(rs, "created_at"), ProjectService.instant(rs, "updated_at"), rs.getLong("version"));
            }, projectId);
    }

    private void requireAssignedMentor(Actor actor, ProjectWriteGuard.LockedProject project) {
        writes.requireRead(actor, project);
        if (actor.role() != GlobalRole.MENTOR) throw ApiException.forbidden();
        if (!Objects.equals(project.mentorId(), actor.userId())) throw ApiException.notFound();
    }

    private static void requireStatus(ProjectStatus actual, ProjectStatus expected) {
        if (actual != expected) throw ApiException.conflict("state.conflict");
    }

    private record SubmissionMemberCapture(long userId, String source) {}
}
