package com.campusflow.task;

import com.campusflow.access.Actor;
import com.campusflow.domain.enumeration.GlobalRole;
import com.campusflow.domain.enumeration.TaskPriority;
import com.campusflow.domain.enumeration.TaskStatus;
import com.campusflow.project.ProjectWriteGuard;
import com.campusflow.shared.ApiException;
import com.campusflow.shared.DeadlinePolicy;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class TaskQueryService {

    private static final Map<String, String> SORT_FIELDS = Map.of(
        "id",
        "t.id",
        "title",
        "t.title",
        "createdAt",
        "t.created_at",
        "updatedAt",
        "t.updated_at",
        "deadline",
        "t.deadline",
        "status",
        "t.status",
        "priority",
        "t.priority"
    );

    private final JdbcTemplate jdbc;
    private final ProjectWriteGuard guard;
    private final DeadlinePolicy deadlines;
    private final Clock clock;

    public TaskQueryService(JdbcTemplate jdbc, ProjectWriteGuard guard, DeadlinePolicy deadlines, Clock clock) {
        this.jdbc = jdbc;
        this.guard = guard;
        this.deadlines = deadlines;
        this.clock = clock;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public PageTaskDTO myTasks(
        Actor actor,
        int page,
        int size,
        String sort,
        Long projectId,
        Long teamId,
        TaskStatus status,
        TaskPriority priority,
        LocalDate deadlineFrom,
        LocalDate deadlineTo
    ) {
        guard.requireCurrent(actor);
        SortSpec ordering = validate(page, size, sort);
        if ((projectId != null && projectId <= 0) || (teamId != null && teamId <= 0)) throw bad();

        List<Object> args = new ArrayList<>();
        StringBuilder where = new StringBuilder(
            " from cf_task t join jhi_user u on u.id=t.assignee_id join cf_project p on p.id=t.project_id " +
                "join cf_team te on te.id=p.team_id " +
                "where t.assignee_id=? and t.deleted_at is null and p.deleted_at is null"
        );
        args.add(actor.userId());
        switch (actor.role()) {
            case ADMIN, HEAD -> {
            }
            case MENTOR -> {
                where.append(" and p.mentor_id=?");
                args.add(actor.userId());
            }
            case STUDENT -> {
                where.append(
                    " and te.deleted_at is null and te.closed_at is null and (" +
                        "exists(select 1 from cf_team_member leader where leader.team_id=te.id and leader.user_id=? " +
                        "and leader.role='LEADER' and leader.left_at is null) or exists(" +
                        "select 1 from cf_team_member member join cf_project_member pm on pm.project_id=p.id " +
                        "and pm.user_id=member.user_id and pm.left_at is null where member.team_id=te.id " +
                        "and member.user_id=? and member.left_at is null))"
                );
                args.add(actor.userId());
                args.add(actor.userId());
            }
        }
        if (projectId != null) {
            where.append(" and p.id=?");
            args.add(projectId);
        }
        if (teamId != null) {
            where.append(" and p.team_id=?");
            args.add(teamId);
        }
        if (status != null) {
            where.append(" and t.status=?");
            args.add(status.name());
        }
        if (priority != null) {
            where.append(" and t.priority=?");
            args.add(priority.name());
        }
        if (deadlineFrom != null) {
            where.append(" and t.deadline>=?");
            args.add(deadlineFrom);
        }
        if (deadlineTo != null) {
            where.append(" and t.deadline<=?");
            args.add(deadlineTo);
        }
        return page(where, args, page, size, ordering);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public PageTaskDTO leaderTaskReviews(Actor actor, int page, int size, String sort) {
        guard.requireCurrent(actor);
        SortSpec ordering = validate(page, size, sort);
        if (actor.role() != GlobalRole.STUDENT) throw ApiException.forbidden();

        List<Object> args = new ArrayList<>();
        args.add(actor.userId());
        StringBuilder where = new StringBuilder(
            " from cf_task t join jhi_user u on u.id=t.assignee_id join cf_project p on p.id=t.project_id " +
                "join cf_team te on te.id=p.team_id " +
                "where t.status='REVIEW' and t.deleted_at is null and p.deleted_at is null " +
                "and te.deleted_at is null and te.closed_at is null and exists(" +
                "select 1 from cf_team_member leader where leader.team_id=te.id and leader.user_id=? " +
                "and leader.role='LEADER' and leader.left_at is null)"
        );
        return page(where, args, page, size, ordering);
    }

    private PageTaskDTO page(StringBuilder where, List<Object> args, int page, int size, SortSpec ordering) {
        long total = jdbc.queryForObject("select count(*)" + where, Long.class, args.toArray());
        long offset = (long) page * size;
        int totalPages = (int) ((total + size - 1) / size);
        if (offset > Integer.MAX_VALUE) return new PageTaskDTO(List.of(), page, size, total, totalPages);

        String order = SORT_FIELDS.get(ordering.field()) + (ordering.descending() ? " desc" : " asc");
        if (!ordering.field().equals("id")) order += ", t.id asc";
        List<Object> queryArgs = new ArrayList<>(args);
        queryArgs.add(size);
        queryArgs.add(offset);
        List<TaskDTO> tasks = jdbc.query(
            "select t.id,t.project_id,t.title,t.description,t.assignee_id,t.status,t.priority,t.deadline," +
                "t.created_by_user_id,t.version,t.created_at,t.updated_at,u.first_name,u.last_name" +
                where +
                " order by " +
                order +
                " limit ? offset ?",
            this::mapTask,
            queryArgs.toArray()
        );
        return new PageTaskDTO(tasks, page, size, total, totalPages);
    }

    private TaskDTO mapTask(ResultSet rs, int row) throws SQLException {
        TaskStatus status = TaskStatus.valueOf(rs.getString("status"));
        LocalDate deadline = rs.getDate("deadline").toLocalDate();
        return new TaskDTO(
            rs.getLong("id"),
            rs.getLong("project_id"),
            rs.getString("title"),
            rs.getString("description"),
            new TaskUserSummaryDTO(rs.getLong("assignee_id"), safe(rs.getString("first_name")), safe(rs.getString("last_name"))),
            status,
            TaskPriority.valueOf(rs.getString("priority")),
            deadline,
            rs.getLong("created_by_user_id"),
            status != TaskStatus.DONE && deadlines.isOverdue(deadline, clock.instant()),
            rs.getLong("version"),
            rs.getTimestamp("created_at").toInstant(),
            rs.getTimestamp("updated_at").toInstant()
        );
    }

    private static SortSpec validate(int page, int size, String sort) {
        if (page < 0 || size < 1 || size > 100) throw bad();
        String[] parts = sort.split(",", -1);
        if (
            parts.length != 2 ||
            !SORT_FIELDS.containsKey(parts[0]) ||
            !(parts[1].equalsIgnoreCase("asc") || parts[1].equalsIgnoreCase("desc"))
        ) throw bad();
        return new SortSpec(parts[0], parts[1].equalsIgnoreCase("desc"));
    }

    private record SortSpec(String field, boolean descending) {}

    private static String safe(String value) {
        return value == null ? "" : value;
    }

    private static ApiException bad() {
        return new ApiException(HttpStatus.BAD_REQUEST, "request.invalid");
    }
}
