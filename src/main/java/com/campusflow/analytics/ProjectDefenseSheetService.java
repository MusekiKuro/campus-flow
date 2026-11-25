package com.campusflow.analytics;

import com.campusflow.access.Actor;
import com.campusflow.access.GlobalRoleResolver;
import com.campusflow.access.ProjectAccessPolicy;
import com.campusflow.analytics.AnalyticsDtos.AnalyticsUserSummaryDTO;
import com.campusflow.analytics.AnalyticsDtos.DefenseSheetAttachmentDTO;
import com.campusflow.analytics.AnalyticsDtos.DefenseSheetCategoryDTO;
import com.campusflow.analytics.AnalyticsDtos.DefenseSheetEvaluationDTO;
import com.campusflow.analytics.AnalyticsDtos.DefenseSheetMemberDTO;
import com.campusflow.analytics.AnalyticsDtos.DefenseSheetMilestoneDTO;
import com.campusflow.analytics.AnalyticsDtos.ProjectDefenseSheetDTO;
import com.campusflow.domain.Project;
import com.campusflow.domain.enumeration.ProjectStatus;
import com.campusflow.domain.enumeration.TeamRole;
import com.campusflow.shared.DeadlinePolicy;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** Aggregates printable project defense sheet data in a single read-only transaction. */
@Service
public class ProjectDefenseSheetService {

    private final JdbcTemplate jdbc;
    private final GlobalRoleResolver roles;
    private final ProjectAccessPolicy projectAccess;
    private final Clock clock;

    public ProjectDefenseSheetService(JdbcTemplate jdbc, GlobalRoleResolver roles, ProjectAccessPolicy projectAccess, Clock clock) {
        this.jdbc = jdbc;
        this.roles = roles;
        this.projectAccess = projectAccess;
        this.clock = clock;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public ProjectDefenseSheetDTO defenseSheet(Actor actor, long projectId) {
        roles.requireCurrent(actor);
        Project project = projectAccess.requireRead(actor, projectId);
        Instant now = clock.instant();
        LocalDate today = LocalDate.ofInstant(now, DeadlinePolicy.ALMATY);

        ProjectHeader header = loadHeader(projectId);
        TaskTotals taskTotals = loadTaskTotals(projectId);
        int progressPercent =
            taskTotals.total() == 0 ? 0 : (int) Math.min(100, Math.round((taskTotals.done() * 100.0) / taskTotals.total()));

        List<DefenseSheetMemberDTO> members = loadMembers(project, now);
        List<DefenseSheetMilestoneDTO> completedMilestones = loadCompletedMilestones(projectId, today);
        List<DefenseSheetAttachmentDTO> attachments = loadAttachments(projectId);
        DefenseSheetEvaluationDTO evaluation = loadEvaluation(projectId);

        return new ProjectDefenseSheetDTO(
            project.getId(),
            project.getTitle(),
            project.getDescription(),
            project.getStatus(),
            header.teamName(),
            header.category(),
            header.mentor(),
            project.getStartDate(),
            project.getDeadline(),
            progressPercent,
            taskTotals.total(),
            taskTotals.done(),
            header.completedAt(),
            now,
            members,
            completedMilestones,
            attachments,
            evaluation
        );
    }

    private ProjectHeader loadHeader(long projectId) {
        return jdbc.queryForObject(
            """
            select te.name as team_name,
                   c.id as cat_id, c.name_kk, c.name_ru, c.name_en,
                   c.description_kk, c.description_ru, c.description_en, c.active, c.version as cat_version,
                   m.id as mentor_id, m.first_name as mentor_first, m.last_name as mentor_last,
                   (select max(ph.occurred_at) from cf_project_history ph where ph.project_id = p.id and ph.event_type = 'COMPLETED') as completed_at
            from cf_project p
            join cf_team te on te.id = p.team_id
            join cf_category c on c.id = p.category_id
            left join jhi_user m on m.id = p.mentor_id
            where p.id = ?
            """,
            (rs, rowNum) -> {
                DefenseSheetCategoryDTO category = new DefenseSheetCategoryDTO(
                    rs.getLong("cat_id"),
                    rs.getString("name_kk"),
                    rs.getString("name_ru"),
                    rs.getString("name_en"),
                    rs.getString("description_kk"),
                    rs.getString("description_ru"),
                    rs.getString("description_en"),
                    rs.getBoolean("active"),
                    rs.getLong("cat_version")
                );
                Long mentorId = (Long) rs.getObject("mentor_id");
                AnalyticsUserSummaryDTO mentor =
                    mentorId == null
                        ? null
                        : new AnalyticsUserSummaryDTO(mentorId, safe(rs.getString("mentor_first")), safe(rs.getString("mentor_last")));
                Timestamp completedTs = rs.getTimestamp("completed_at");
                return new ProjectHeader(rs.getString("team_name"), category, mentor, completedTs == null ? null : completedTs.toInstant());
            },
            projectId
        );
    }

    private TaskTotals loadTaskTotals(long projectId) {
        return jdbc.queryForObject(
            """
            select count(*)::integer as total_cnt,
                   count(*) filter (where status = 'DONE')::integer as done_cnt
            from cf_task
            where project_id = ? and deleted_at is null
            """,
            (rs, rowNum) -> new TaskTotals(rs.getInt("total_cnt"), rs.getInt("done_cnt")),
            projectId
        );
    }

    private List<DefenseSheetMemberDTO> loadMembers(Project project, Instant fallbackJoinedAt) {
        Map<Long, MemberIdentity> roster = new LinkedHashMap<>();
        jdbc.query(
            """
            select u.id, u.first_name, u.last_name, tm.role, coalesce(pm.joined_at, tm.joined_at) as joined_at
            from cf_team_member tm
            join jhi_user u on u.id = tm.user_id
            left join cf_project_member pm on pm.project_id = ? and pm.user_id = tm.user_id and pm.left_at is null
            where tm.team_id = ?
              and tm.left_at is null
              and u.deleted_at is null
              and (tm.role = 'LEADER' or pm.id is not null)
            order by case when tm.role = 'LEADER' then 0 else 1 end, u.id asc
            """,
            (RowCallbackHandler) rs -> {
                long userId = rs.getLong("id");
                Timestamp joinedTs = rs.getTimestamp("joined_at");
                roster.put(
                    userId,
                    new MemberIdentity(
                        new AnalyticsUserSummaryDTO(userId, safe(rs.getString("first_name")), safe(rs.getString("last_name"))),
                        TeamRole.valueOf(rs.getString("role")),
                        joinedTs == null ? fallbackJoinedAt : joinedTs.toInstant()
                    )
                );
            },
            project.getId(),
            project.getTeamId()
        );

        if (project.getStatus() == ProjectStatus.COMPLETED) {
            jdbc.query(
                """
                select distinct on (s.user_id) s.user_id, s.source, s.captured_at, u.first_name, u.last_name
                from cf_submission_member_snapshot s
                join jhi_user u on u.id = s.user_id
                where s.project_id = ?
                order by s.user_id, s.submission_number desc, s.id desc
                """,
                (RowCallbackHandler) rs -> {
                    long userId = rs.getLong("user_id");
                    Timestamp capturedTs = rs.getTimestamp("captured_at");
                    roster.putIfAbsent(
                        userId,
                        new MemberIdentity(
                            new AnalyticsUserSummaryDTO(userId, safe(rs.getString("first_name")), safe(rs.getString("last_name"))),
                            "LEADER".equals(rs.getString("source")) ? TeamRole.LEADER : TeamRole.MEMBER,
                            capturedTs == null ? fallbackJoinedAt : capturedTs.toInstant()
                        )
                    );
                },
                project.getId()
            );
        }

        Map<Long, int[]> taskCounts = new HashMap<>();
        jdbc.query(
            """
            select assignee_id,
                   count(*) filter (where status = 'DONE')::integer as done_cnt,
                   count(*)::integer as total_cnt
            from cf_task
            where project_id = ? and deleted_at is null and assignee_id is not null
            group by assignee_id
            """,
            (RowCallbackHandler) rs ->
                taskCounts.put(rs.getLong("assignee_id"), new int[] { rs.getInt("done_cnt"), rs.getInt("total_cnt") }),
            project.getId()
        );

        Map<Long, Integer> commentCounts = new HashMap<>();
        jdbc.query(
            "select author_id, count(*)::integer as cnt from cf_comment where project_id = ? and deleted_at is null group by author_id",
            (RowCallbackHandler) rs -> commentCounts.put(rs.getLong("author_id"), rs.getInt("cnt")),
            project.getId()
        );

        Map<Long, Integer> attachmentCounts = new HashMap<>();
        jdbc.query(
            "select uploaded_by_user_id, count(*)::integer as cnt from cf_file_attachment where project_id = ? and deleted_at is null group by uploaded_by_user_id",
            (RowCallbackHandler) rs -> attachmentCounts.put(rs.getLong("uploaded_by_user_id"), rs.getInt("cnt")),
            project.getId()
        );

        List<DefenseSheetMemberDTO> result = new ArrayList<>(roster.size());
        for (MemberIdentity identity : roster.values()) {
            long userId = identity.user().id();
            int[] tc = taskCounts.getOrDefault(userId, new int[] { 0, 0 });
            result.add(
                new DefenseSheetMemberDTO(
                    identity.user(),
                    identity.teamRole(),
                    identity.joinedAt(),
                    tc[0],
                    tc[1],
                    commentCounts.getOrDefault(userId, 0),
                    attachmentCounts.getOrDefault(userId, 0)
                )
            );
        }
        return result;
    }

    private List<DefenseSheetMilestoneDTO> loadCompletedMilestones(long projectId, LocalDate today) {
        return jdbc.query(
            """
            select m.id, m.project_id, m.title, m.description, m.deadline, m.status,
                   m.completed_at, m.completed_by_user_id, cu.first_name as c_first, cu.last_name as c_last,
                   m.checked_at, m.checked_by_user_id, chu.first_name as ch_first, chu.last_name as ch_last,
                   m.check_remarks, m.version, m.created_at, m.updated_at
            from cf_milestone m
            left join jhi_user cu on cu.id = m.completed_by_user_id
            left join jhi_user chu on chu.id = m.checked_by_user_id
            where m.project_id = ?
              and m.deleted_at is null
              and m.status = 'COMPLETED'
            order by m.deadline asc, m.id asc
            """,
            (rs, rowNum) -> {
                LocalDate deadline = rs.getDate("deadline").toLocalDate();
                Long completedById = (Long) rs.getObject("completed_by_user_id");
                AnalyticsUserSummaryDTO completedBy =
                    completedById == null
                        ? null
                        : new AnalyticsUserSummaryDTO(completedById, safe(rs.getString("c_first")), safe(rs.getString("c_last")));
                Long checkedById = (Long) rs.getObject("checked_by_user_id");
                AnalyticsUserSummaryDTO checkedBy =
                    checkedById == null
                        ? null
                        : new AnalyticsUserSummaryDTO(checkedById, safe(rs.getString("ch_first")), safe(rs.getString("ch_last")));
                return new DefenseSheetMilestoneDTO(
                    rs.getLong("id"),
                    rs.getLong("project_id"),
                    rs.getString("title"),
                    rs.getString("description"),
                    deadline,
                    rs.getString("status"),
                    false,
                    toInstant(rs.getTimestamp("completed_at")),
                    completedBy,
                    toInstant(rs.getTimestamp("checked_at")),
                    checkedBy,
                    rs.getString("check_remarks"),
                    rs.getLong("version"),
                    rs.getTimestamp("created_at").toInstant(),
                    rs.getTimestamp("updated_at").toInstant()
                );
            },
            projectId
        );
    }

    private List<DefenseSheetAttachmentDTO> loadAttachments(long projectId) {
        return jdbc.query(
            """
            select f.id, f.project_id, f.task_id, f.original_filename, f.media_type, f.size_bytes,
                   f.uploaded_by_user_id, u.first_name, u.last_name, f.uploaded_at, f.version
            from cf_file_attachment f
            join jhi_user u on u.id = f.uploaded_by_user_id
            where f.project_id = ?
              and f.deleted_at is null
            order by f.uploaded_at desc, f.id desc
            """,
            (rs, rowNum) ->
                new DefenseSheetAttachmentDTO(
                    rs.getLong("id"),
                    rs.getLong("project_id"),
                    (Long) rs.getObject("task_id"),
                    rs.getString("original_filename"),
                    rs.getString("media_type"),
                    rs.getLong("size_bytes"),
                    new AnalyticsUserSummaryDTO(
                        rs.getLong("uploaded_by_user_id"),
                        safe(rs.getString("first_name")),
                        safe(rs.getString("last_name"))
                    ),
                    rs.getTimestamp("uploaded_at").toInstant(),
                    rs.getLong("version")
                ),
            projectId
        );
    }

    private DefenseSheetEvaluationDTO loadEvaluation(long projectId) {
        List<DefenseSheetEvaluationDTO> list = jdbc.query(
            """
            select e.id, e.project_id, e.mentor_id, u.first_name, u.last_name,
                   e.idea_score, e.implementation_score, e.task_score, e.technical_score, e.presentation_score, e.total_score,
                   e.feedback, e.created_at, e.updated_at, e.version
            from cf_evaluation e
            join jhi_user u on u.id = e.mentor_id
            where e.project_id = ?
            order by e.id desc
            limit 1
            """,
            (rs, rowNum) ->
                new DefenseSheetEvaluationDTO(
                    rs.getLong("id"),
                    rs.getLong("project_id"),
                    new AnalyticsUserSummaryDTO(rs.getLong("mentor_id"), safe(rs.getString("first_name")), safe(rs.getString("last_name"))),
                    rs.getInt("idea_score"),
                    rs.getInt("implementation_score"),
                    rs.getInt("task_score"),
                    rs.getInt("technical_score"),
                    rs.getInt("presentation_score"),
                    rs.getInt("total_score"),
                    rs.getString("feedback"),
                    rs.getTimestamp("created_at").toInstant(),
                    rs.getTimestamp("updated_at").toInstant(),
                    rs.getLong("version")
                ),
            projectId
        );
        return list.isEmpty() ? null : list.get(0);
    }

    private static Instant toInstant(Timestamp ts) {
        return ts == null ? null : ts.toInstant();
    }

    private static String safe(String value) {
        return value == null ? "" : value;
    }

    private record ProjectHeader(String teamName, DefenseSheetCategoryDTO category, AnalyticsUserSummaryDTO mentor, Instant completedAt) {}

    private record TaskTotals(int total, int done) {}

    private record MemberIdentity(AnalyticsUserSummaryDTO user, TeamRole teamRole, Instant joinedAt) {}
}
