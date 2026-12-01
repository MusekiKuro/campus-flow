package com.campusflow.project;

import com.campusflow.access.Actor;
import com.campusflow.access.ProjectAccessPolicy;
import com.campusflow.domain.enumeration.ProjectStatus;
import com.campusflow.shared.ApiException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ProjectQueryService {

    private static final Map<String, String> SORT_FIELDS = Map.of(
        "id",
        "p.id",
        "title",
        "p.title",
        "createdAt",
        "p.created_at",
        "updatedAt",
        "p.updated_at",
        "deadline",
        "p.deadline"
    );
    private final JdbcTemplate jdbc;
    private final ProjectWriteGuard guard;
    private final ProjectAccessPolicy access;

    public ProjectQueryService(JdbcTemplate jdbc, ProjectWriteGuard guard, ProjectAccessPolicy access) {
        this.jdbc = jdbc;
        this.guard = guard;
        this.access = access;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public PageProjectSummaryDTO search(
        Actor actor,
        int page,
        int size,
        String sort,
        String search,
        ProjectStatus status,
        Long categoryId,
        Long mentorId,
        Boolean mentorAssigned,
        Long teamId
    ) {
        guard.requireCurrent(actor);
        if (
            page < 0 ||
            size < 1 ||
            size > 100 ||
            (search != null && search.length() > 200) ||
            (categoryId != null && categoryId <= 0) ||
            (mentorId != null && mentorId <= 0) ||
            (teamId != null && teamId <= 0)
        ) throw bad();
        String[] ordering = sort.split(",", -1);
        if (
            ordering.length != 2 ||
            !SORT_FIELDS.containsKey(ordering[0]) ||
            !(ordering[1].equalsIgnoreCase("asc") || ordering[1].equalsIgnoreCase("desc"))
        ) throw bad();
        if (Boolean.FALSE.equals(mentorAssigned) && mentorId != null) return new PageProjectSummaryDTO(List.of(), page, size, 0, 0);
        List<Object> args = new ArrayList<>();
        StringBuilder where = new StringBuilder(" from cf_project p join cf_team t on t.id=p.team_id where p.deleted_at is null");
        switch (actor.role()) {
            case ADMIN, HEAD -> {
            }
            case MENTOR -> {
                where.append(" and p.mentor_id=?");
                args.add(actor.userId());
            }
            case STUDENT -> {
                where.append(
                    " and t.deleted_at is null and t.closed_at is null and (" +
                        "exists(select 1 from cf_team_member tm where tm.team_id=p.team_id and tm.user_id=? " +
                        "and tm.role='LEADER' and tm.left_at is null) or exists(select 1 from cf_team_member tm " +
                        "join cf_project_member pm on pm.user_id=tm.user_id and pm.project_id=p.id and pm.left_at is null " +
                        "where tm.team_id=p.team_id and tm.user_id=? and tm.left_at is null))"
                );
                args.add(actor.userId());
                args.add(actor.userId());
            }
        }
        if (status != null) {
            where.append(" and p.status=?");
            args.add(status.name());
        }
        if (categoryId != null) {
            where.append(" and p.category_id=?");
            args.add(categoryId);
        }
        if (mentorId != null) {
            where.append(" and p.mentor_id=?");
            args.add(mentorId);
        }
        if (mentorAssigned != null) where.append(mentorAssigned ? " and p.mentor_id is not null" : " and p.mentor_id is null");
        if (teamId != null) {
            where.append(" and p.team_id=?");
            args.add(teamId);
        }
        if (search != null && !search.isBlank()) {
            String pattern =
                "%" + search.strip().toLowerCase(Locale.ROOT).replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
            where.append(
                " and (lower(p.title) like ? escape '\\' or lower(p.description) like ? escape '\\' " +
                    "or lower(t.name) like ? escape '\\' or exists(select 1 from jhi_user u where u.id=p.mentor_id " +
                    "and lower(concat_ws(' ',u.first_name,u.last_name)) like ? escape '\\') " +
                    "or exists(select 1 from cf_team_member tm join jhi_user u on u.id=tm.user_id " +
                    "left join cf_project_member pm on pm.user_id=tm.user_id and pm.project_id=p.id and pm.left_at is null " +
                    "where tm.team_id=p.team_id and tm.left_at is null and (tm.role='LEADER' or pm.id is not null) " +
                    "and lower(concat_ws(' ',u.first_name,u.last_name)) like ? escape '\\'))"
            );
            for (int i = 0; i < 5; i++) args.add(pattern);
        }
        long total = jdbc.queryForObject("select count(*)" + where, Long.class, args.toArray());
        long offset = (long) page * size;
        if (offset > Integer.MAX_VALUE) return new PageProjectSummaryDTO(List.of(), page, size, total, pages(total, size));
        String direction = ordering[1].equalsIgnoreCase("desc") ? "desc" : "asc";
        String order = SORT_FIELDS.get(ordering[0]) + " " + direction;
        if (!ordering[0].equals("id")) order += ", p.id asc";
        List<Object> pageArgs = new ArrayList<>(args);
        pageArgs.add(size);
        pageArgs.add(offset);
        List<Long> ids = jdbc.queryForList(
            "select p.id" + where + " order by " + order + " limit ? offset ?",
            Long.class,
            pageArgs.toArray()
        );
        return new PageProjectSummaryDTO(ids.stream().map(this::summary).toList(), page, size, total, pages(total, size));
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public ProjectSummaryDTO getSummary(Actor actor, long id) {
        access.requireRead(actor, id);
        return summary(id);
    }

    private ProjectSummaryDTO summary(long id) {
        return jdbc.query(
            "select p.id,p.team_id,t.name team_name,p.category_id,p.title,p.status,p.deadline,p.version," +
                "u.id mentor_id,u.first_name,u.last_name," +
                "coalesce((select round(100.0*count(*) filter (where task.status='DONE')/nullif(count(*),0))::integer " +
                "from cf_task task where task.project_id=p.id and task.deleted_at is null),0) progress " +
                "from cf_project p join cf_team t on t.id=p.team_id left join jhi_user u on u.id=p.mentor_id where p.id=?",
            rs -> {
                if (!rs.next()) throw ApiException.notFound();
                Long mentorId = (Long) rs.getObject("mentor_id");
                return new ProjectSummaryDTO(
                    rs.getLong("id"),
                    rs.getLong("team_id"),
                    rs.getString("team_name"),
                    rs.getLong("category_id"),
                    rs.getString("title"),
                    ProjectStatus.valueOf(rs.getString("status")),
                    mentorId == null
                        ? null
                        : new UserSummaryDTO(
                              mentorId,
                              ProjectService.safe(rs.getString("first_name")),
                              ProjectService.safe(rs.getString("last_name"))
                          ),
                    rs.getDate("deadline").toLocalDate(),
                    rs.getInt("progress"),
                    rs.getLong("version")
                );
            },
            id
        );
    }

    private static int pages(long total, int size) {
        return (int) ((total + size - 1) / size);
    }

    private static ApiException bad() {
        return new ApiException(HttpStatus.BAD_REQUEST, "request.invalid");
    }
}
