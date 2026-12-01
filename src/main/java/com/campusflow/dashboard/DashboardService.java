package com.campusflow.dashboard;

import com.campusflow.access.Actor;
import com.campusflow.access.ProjectAccessPolicy;
import com.campusflow.domain.enumeration.GlobalRole;
import com.campusflow.domain.enumeration.TaskPriority;
import com.campusflow.domain.enumeration.TaskStatus;
import com.campusflow.project.ProjectWriteGuard;
import com.campusflow.shared.DeadlinePolicy;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class DashboardService {

    private static final int DUE_SOON_LIMIT = 10;
    private static final int RECENT_FEEDBACK_LIMIT = 5;
    private static final String CURRENT_STUDENT_PROJECT_SCOPE =
        "te.deleted_at is null and te.closed_at is null and (" +
        "exists(select 1 from cf_team_member leader where leader.team_id=te.id and leader.user_id=? " +
        "and leader.role='LEADER' and leader.left_at is null) or exists(" +
        "select 1 from cf_team_member member join cf_project_member pm on pm.project_id=p.id " +
        "and pm.user_id=member.user_id and pm.left_at is null " +
        "where member.team_id=te.id and member.user_id=? and member.left_at is null))";

    private final JdbcTemplate jdbc;
    private final ProjectWriteGuard guard;
    private final ProjectAccessPolicy projectAccess;
    private final DeadlinePolicy deadlines;
    private final Clock clock;

    public DashboardService(
        JdbcTemplate jdbc,
        ProjectWriteGuard guard,
        ProjectAccessPolicy projectAccess,
        DeadlinePolicy deadlines,
        Clock clock
    ) {
        this.jdbc = jdbc;
        this.guard = guard;
        this.projectAccess = projectAccess;
        this.deadlines = deadlines;
        this.clock = clock;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Object get(Actor actor) {
        guard.requireCurrent(actor);
        return switch (actor.role()) {
            case STUDENT -> student(actor);
            case MENTOR -> mentor(actor);
            case ADMIN -> admin();
            case HEAD -> head();
        };
    }

    private StudentDashboardDTO student(Actor actor) {
        long projectCount = projectAccess.countVisible(actor);
        long taskCount = jdbc.queryForObject(
            "select count(*) from cf_task t join cf_project p on p.id=t.project_id " +
                "join cf_team te on te.id=p.team_id where t.assignee_id=? and t.deleted_at is null " +
                "and p.deleted_at is null and " +
                CURRENT_STUDENT_PROJECT_SCOPE,
            Long.class,
            actor.userId(),
            actor.userId(),
            actor.userId()
        );
        return new StudentDashboardDTO(
            GlobalRole.STUDENT,
            projectCount,
            taskCount,
            dueSoonTasks(actor),
            recentFeedback(actor),
            leaderReviewCount(actor)
        );
    }

    private List<DashboardTaskDTO> dueSoonTasks(Actor actor) {
        LocalDate today = todayAlmaty();
        return jdbc.query(
            "select t.id,t.project_id,t.title,t.description,t.assignee_id,t.status,t.priority,t.deadline," +
                "t.created_by_user_id,t.version,t.created_at,t.updated_at,u.first_name,u.last_name " +
                "from cf_task t join cf_project p on p.id=t.project_id join cf_team te on te.id=p.team_id " +
                "join jhi_user u on u.id=t.assignee_id where t.assignee_id=? and t.deleted_at is null " +
                "and p.deleted_at is null and " +
                CURRENT_STUDENT_PROJECT_SCOPE +
                " and t.status<>'DONE' and t.deadline>=? order by t.deadline asc,t.id asc limit ?",
            this::mapTask,
            actor.userId(),
            actor.userId(),
            actor.userId(),
            today,
            DUE_SOON_LIMIT
        );
    }

    private List<DashboardFeedbackDTO> recentFeedback(Actor actor) {
        return jdbc.query(
            "select f.id,f.project_id,f.text,f.created_at,u.id mentor_id,u.first_name,u.last_name " +
                "from cf_mentor_feedback f join cf_project p on p.id=f.project_id " +
                "join cf_team te on te.id=p.team_id join jhi_user u on u.id=f.mentor_id " +
                "where p.deleted_at is null and " +
                CURRENT_STUDENT_PROJECT_SCOPE +
                " order by f.created_at desc,f.id desc limit ?",
            DashboardService::mapFeedback,
            actor.userId(),
            actor.userId(),
            RECENT_FEEDBACK_LIMIT
        );
    }

    private long leaderReviewCount(Actor actor) {
        Long count = jdbc.queryForObject(
            "select count(*) from cf_task t join cf_project p on p.id=t.project_id " +
                "join cf_team te on te.id=p.team_id where t.status='REVIEW' and t.deleted_at is null " +
                "and p.deleted_at is null and te.deleted_at is null and te.closed_at is null " +
                "and exists(select 1 from cf_team_member leader where leader.team_id=te.id " +
                "and leader.user_id=? and leader.role='LEADER' and leader.left_at is null)",
            Long.class,
            actor.userId()
        );
        return count == null ? 0 : count;
    }

    private MentorDashboardDTO mentor(Actor actor) {
        LocalDate today = todayAlmaty();
        return jdbc.query(
            "select count(*) assigned_count," +
                "count(*) filter (where p.status in ('APPROVED','IN_PROGRESS')) active_count," +
                "count(*) filter (where p.status='SUBMITTED') submitted_count," +
                "count(*) filter (where p.status='REVIEW') review_count," +
                "count(*) filter (where p.status='COMPLETED') completed_count," +
                "count(*) filter (where p.problem_flag) problem_count," +
                "count(*) filter (where p.status<>'COMPLETED' and p.deadline < ?) overdue_count " +
                "from cf_project p where p.deleted_at is null and p.mentor_id=?",
            rs -> {
                if (!rs.next()) throw new IllegalStateException("Project aggregate returned no row");
                return new MentorDashboardDTO(
                    GlobalRole.MENTOR,
                    rs.getLong("assigned_count"),
                    rs.getLong("active_count"),
                    rs.getLong("submitted_count"),
                    rs.getLong("review_count"),
                    rs.getLong("completed_count"),
                    rs.getLong("problem_count"),
                    rs.getLong("overdue_count")
                );
            },
            today,
            actor.userId()
        );
    }

    /** Read-only department overview: project counters only, no user administration figures. */
    private HeadDashboardDTO head() {
        LocalDate today = todayAlmaty();
        return jdbc.query(
            "select count(*) filter (where p.status='DRAFT') draft_count," +
                "count(*) filter (where p.status='SUBMITTED') submitted_count," +
                "count(*) filter (where p.status='APPROVED') approved_count," +
                "count(*) filter (where p.status='REJECTED') rejected_count," +
                "count(*) filter (where p.status='IN_PROGRESS') in_progress_count," +
                "count(*) filter (where p.status='REVIEW') review_count," +
                "count(*) filter (where p.status='COMPLETED') completed_count," +
                "count(*) filter (where p.problem_flag and p.status<>'COMPLETED') problem_count," +
                "count(*) filter (where p.status<>'COMPLETED' and p.deadline < ?) overdue_count " +
                "from cf_project p where p.deleted_at is null",
            rs -> {
                if (!rs.next()) throw new IllegalStateException("Project aggregate returned no row");
                return new HeadDashboardDTO(
                    GlobalRole.HEAD,
                    Map.of(
                        "DRAFT",
                        rs.getLong("draft_count"),
                        "SUBMITTED",
                        rs.getLong("submitted_count"),
                        "APPROVED",
                        rs.getLong("approved_count"),
                        "REJECTED",
                        rs.getLong("rejected_count"),
                        "IN_PROGRESS",
                        rs.getLong("in_progress_count"),
                        "REVIEW",
                        rs.getLong("review_count"),
                        "COMPLETED",
                        rs.getLong("completed_count")
                    ),
                    rs.getLong("problem_count"),
                    rs.getLong("overdue_count")
                );
            },
            today
        );
    }

    private AdminDashboardDTO admin() {
        AdminUserCounts users = jdbc.query(
            "select count(*) filter (where exists(select 1 from jhi_user_authority a where a.user_id=u.id " +
                "and a.authority_name='ROLE_ADMIN')) admin_count," +
                "count(*) filter (where not exists(select 1 from jhi_user_authority a where a.user_id=u.id " +
                "and a.authority_name='ROLE_ADMIN') and exists(select 1 from jhi_user_authority a " +
                "where a.user_id=u.id and a.authority_name='ROLE_MENTOR')) mentor_count," +
                "count(*) filter (where not exists(select 1 from jhi_user_authority a where a.user_id=u.id " +
                "and a.authority_name in ('ROLE_ADMIN','ROLE_MENTOR')) and exists(select 1 from jhi_user_authority a " +
                "where a.user_id=u.id and a.authority_name='ROLE_USER')) student_count," +
                "count(*) filter (where not u.activated) blocked_count " +
                "from jhi_user u where u.deleted_at is null",
            rs -> {
                if (!rs.next()) throw new IllegalStateException("User aggregate returned no row");
                return new AdminUserCounts(
                    rs.getLong("student_count"),
                    rs.getLong("mentor_count"),
                    rs.getLong("admin_count"),
                    rs.getLong("blocked_count")
                );
            }
        );

        ProjectCounts projects = jdbc.query(
            "select count(*) filter (where p.status='DRAFT') draft_count," +
                "count(*) filter (where p.status='SUBMITTED') submitted_count," +
                "count(*) filter (where p.status='APPROVED') approved_count," +
                "count(*) filter (where p.status='REJECTED') rejected_count," +
                "count(*) filter (where p.status='IN_PROGRESS') in_progress_count," +
                "count(*) filter (where p.status='REVIEW') review_count," +
                "count(*) filter (where p.status='COMPLETED') completed_count," +
                "count(*) filter (where p.status='SUBMITTED' and p.mentor_id is null) unassigned_count " +
                "from cf_project p where p.deleted_at is null",
            rs -> {
                if (!rs.next()) throw new IllegalStateException("Project aggregate returned no row");
                return new ProjectCounts(
                    rs.getLong("draft_count"),
                    rs.getLong("submitted_count"),
                    rs.getLong("approved_count"),
                    rs.getLong("rejected_count"),
                    rs.getLong("in_progress_count"),
                    rs.getLong("review_count"),
                    rs.getLong("completed_count"),
                    rs.getLong("unassigned_count")
                );
            }
        );

        return new AdminDashboardDTO(
            GlobalRole.ADMIN,
            Map.of("STUDENT", users.students(), "MENTOR", users.mentors(), "ADMIN", users.admins()),
            users.blocked(),
            Map.of(
                "DRAFT",
                projects.draft(),
                "SUBMITTED",
                projects.submitted(),
                "APPROVED",
                projects.approved(),
                "REJECTED",
                projects.rejected(),
                "IN_PROGRESS",
                projects.inProgress(),
                "REVIEW",
                projects.review(),
                "COMPLETED",
                projects.completed()
            ),
            projects.unassigned()
        );
    }

    private DashboardTaskDTO mapTask(ResultSet rs, int row) throws SQLException {
        LocalDate deadline = rs.getDate("deadline").toLocalDate();
        return new DashboardTaskDTO(
            rs.getLong("id"),
            rs.getLong("project_id"),
            rs.getString("title"),
            rs.getString("description"),
            new DashboardTaskUserDTO(rs.getLong("assignee_id"), safe(rs.getString("first_name")), safe(rs.getString("last_name"))),
            TaskStatus.valueOf(rs.getString("status")),
            TaskPriority.valueOf(rs.getString("priority")),
            deadline,
            rs.getLong("created_by_user_id"),
            deadlines.isOverdue(deadline, clock.instant()),
            rs.getLong("version"),
            rs.getTimestamp("created_at").toInstant(),
            rs.getTimestamp("updated_at").toInstant()
        );
    }

    private static DashboardFeedbackDTO mapFeedback(ResultSet rs, int row) throws SQLException {
        Timestamp createdAt = rs.getTimestamp("created_at");
        return new DashboardFeedbackDTO(
            rs.getLong("id"),
            rs.getLong("project_id"),
            new DashboardFeedbackUserDTO(rs.getLong("mentor_id"), safe(rs.getString("first_name")), safe(rs.getString("last_name"))),
            rs.getString("text"),
            createdAt == null ? null : createdAt.toInstant()
        );
    }

    private LocalDate todayAlmaty() {
        return LocalDate.ofInstant(clock.instant(), DeadlinePolicy.ALMATY);
    }

    private static String safe(String value) {
        return value == null ? "" : value;
    }

    private record AdminUserCounts(long students, long mentors, long admins, long blocked) {}

    private record ProjectCounts(
        long draft,
        long submitted,
        long approved,
        long rejected,
        long inProgress,
        long review,
        long completed,
        long unassigned
    ) {}
}
