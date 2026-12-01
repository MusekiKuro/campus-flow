package com.campusflow.showcase;

import com.campusflow.shared.ApiException;
import com.campusflow.shared.DeadlinePolicy;
import com.campusflow.showcase.ShowcaseDtos.PageShowcaseProjectDTO;
import com.campusflow.showcase.ShowcaseDtos.ShowcaseCategoryDTO;
import com.campusflow.showcase.ShowcaseDtos.ShowcaseProjectDTO;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Anonymous read model. It reads ONLY the showcase row, the project title/category/team/mentor names, and the frozen
 * submission member snapshot; it never touches tasks, comments, evaluations, attachments or e-mail columns.
 */
@Service
public class ShowcasePublicService {

    static final int MAX_PAGE_SIZE = 24;
    private static final String VISIBLE = "s.state = 'PUBLISHED' and p.status = 'COMPLETED' and p.deleted_at is null";
    private static final String SELECT = """
    select p.id, p.title, p.updated_at, s.public_summary, s.external_demo_url,
           c.id as category_id, c.name_kk, c.name_ru, c.name_en,
           t.name as team_name, m.first_name as mentor_first, m.last_name as mentor_last,
           (select max(ph.occurred_at) from cf_project_history ph where ph.project_id = p.id and ph.event_type = 'COMPLETED') as completed_at
    from cf_project_showcase s
    join cf_project p on p.id = s.project_id
    join cf_team t on t.id = p.team_id
    join cf_category c on c.id = p.category_id
    left join jhi_user m on m.id = p.mentor_id
    """;

    private final JdbcTemplate jdbc;

    public ShowcasePublicService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional(readOnly = true)
    public PageShowcaseProjectDTO list(int page, int size, Long categoryId, String query) {
        if (page < 0 || size < 1 || size > MAX_PAGE_SIZE) throw new ApiException(
            org.springframework.http.HttpStatus.BAD_REQUEST,
            "request.invalid"
        );
        StringBuilder where = new StringBuilder(" where ").append(VISIBLE);
        List<Object> args = new ArrayList<>();
        if (categoryId != null) {
            where.append(" and p.category_id = ?");
            args.add(categoryId);
        }
        String needle = query == null ? "" : query.trim();
        if (!needle.isEmpty()) {
            where.append(" and lower(p.title) like ? escape '\\'");
            args.add("%" + escapeLike(needle.toLowerCase(java.util.Locale.ROOT)) + "%");
        }
        Long total = jdbc.queryForObject(
            "select count(*) from cf_project_showcase s join cf_project p on p.id = s.project_id" + where,
            Long.class,
            args.toArray()
        );
        long totalElements = total == null ? 0 : total;
        List<Object> pageArgs = new ArrayList<>(args);
        pageArgs.add(size);
        pageArgs.add((long) page * size);
        List<Row> rows = jdbc.query(
            SELECT + where + " order by s.published_at desc, p.id desc limit ? offset ?",
            (rs, n) -> row(rs),
            pageArgs.toArray()
        );
        Map<Long, List<String>> members = members(rows.stream().map(Row::id).toList());
        List<ShowcaseProjectDTO> content = rows
            .stream()
            .map(row -> dto(row, members.getOrDefault(row.id(), List.of())))
            .toList();
        return new PageShowcaseProjectDTO(content, page, size, totalElements, (int) ((totalElements + size - 1) / size));
    }

    @Transactional(readOnly = true)
    public ShowcaseProjectDTO get(long projectId) {
        List<Row> rows = jdbc.query(SELECT + " where " + VISIBLE + " and p.id = ?", (rs, n) -> row(rs), projectId);
        if (rows.isEmpty()) throw ApiException.notFound();
        Row row = rows.get(0);
        return dto(row, members(List.of(row.id())).getOrDefault(row.id(), List.of()));
    }

    /** Categories that currently have at least one published project, for the public filter. */
    @Transactional(readOnly = true)
    public List<ShowcaseCategoryDTO> categories() {
        return jdbc.query(
            """
            select distinct c.id, c.name_kk, c.name_ru, c.name_en
            from cf_project_showcase s
            join cf_project p on p.id = s.project_id
            join cf_category c on c.id = p.category_id
            where
            """ +
                VISIBLE +
                " order by c.name_en, c.id",
            (rs, n) -> new ShowcaseCategoryDTO(rs.getLong("id"), rs.getString("name_kk"), rs.getString("name_ru"), rs.getString("name_en"))
        );
    }

    private Map<Long, List<String>> members(List<Long> projectIds) {
        Map<Long, List<String>> result = new LinkedHashMap<>();
        if (projectIds.isEmpty()) return result;
        String placeholders = String.join(",", java.util.Collections.nCopies(projectIds.size(), "?"));
        Map<Long, Set<Long>> seen = new LinkedHashMap<>();
        jdbc.query(
            """
            select snap.project_id, snap.user_id, u.first_name, u.last_name
            from cf_submission_member_snapshot snap
            join cf_project p on p.id = snap.project_id and snap.submission_number = p.submission_number
            join jhi_user u on u.id = snap.user_id
            where snap.project_id in (
            """ +
                placeholders +
                ") order by snap.project_id, u.last_name, u.first_name, u.id",
            rs -> {
                long projectId = rs.getLong("project_id");
                if (!seen.computeIfAbsent(projectId, k -> new LinkedHashSet<>()).add(rs.getLong("user_id"))) return;
                String name = fullName(rs.getString("first_name"), rs.getString("last_name"));
                if (!name.isEmpty()) result.computeIfAbsent(projectId, k -> new ArrayList<>()).add(name);
            },
            projectIds.toArray()
        );
        return result;
    }

    private static Row row(java.sql.ResultSet rs) throws java.sql.SQLException {
        Timestamp completed = rs.getTimestamp("completed_at");
        Timestamp updated = rs.getTimestamp("updated_at");
        Instant when = completed != null ? completed.toInstant() : updated.toInstant();
        String mentor = fullName(rs.getString("mentor_first"), rs.getString("mentor_last"));
        return new Row(
            rs.getLong("id"),
            rs.getString("title"),
            rs.getString("public_summary"),
            rs.getString("external_demo_url"),
            new ShowcaseCategoryDTO(rs.getLong("category_id"), rs.getString("name_kk"), rs.getString("name_ru"), rs.getString("name_en")),
            rs.getString("team_name"),
            mentor.isEmpty() ? null : mentor,
            LocalDate.ofInstant(when, DeadlinePolicy.ALMATY)
        );
    }

    private static ShowcaseProjectDTO dto(Row row, List<String> members) {
        String demo = ShowcaseUrlPolicy.isSafe(row.demoUrl()) ? row.demoUrl() : null;
        return new ShowcaseProjectDTO(
            row.id(),
            row.title(),
            row.summary(),
            row.category(),
            row.teamName(),
            members,
            row.mentor(),
            row.completedOn(),
            demo
        );
    }

    private static String fullName(String first, String last) {
        return ((first == null ? "" : first.trim()) + " " + (last == null ? "" : last.trim())).trim();
    }

    private static String escapeLike(String value) {
        return value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }

    private record Row(
        long id,
        String title,
        String summary,
        String demoUrl,
        ShowcaseCategoryDTO category,
        String teamName,
        String mentor,
        LocalDate completedOn
    ) {}
}
