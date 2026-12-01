package com.campusflow.analytics;

import com.campusflow.access.Actor;
import com.campusflow.access.GlobalRoleResolver;
import com.campusflow.domain.enumeration.GlobalRole;
import com.campusflow.domain.enumeration.ProjectStatus;
import com.campusflow.shared.ApiException;
import com.campusflow.shared.DeadlinePolicy;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** Exports localized UTF-8 BOM CSV gradebooks with CSV formula-injection neutralization. */
@Service
public class GradeExportService {

    static final String UTF8_BOM = "\uFEFF";
    private static final DateTimeFormatter COMPLETED_AT_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(
        DeadlinePolicy.ALMATY
    );

    private static final List<String> HEADERS_EN = List.of(
        "Project ID",
        "Title",
        "Category",
        "Team",
        "Leader",
        "Project Members",
        "Mentor",
        "Status",
        "Progress %",
        "Idea (15)",
        "Implementation (30)",
        "Tasks (20)",
        "Technical (20)",
        "Presentation (15)",
        "Total (100)",
        "Completed At"
    );

    private static final List<String> HEADERS_RU = List.of(
        "ID проекта",
        "Название",
        "Категория",
        "Команда",
        "Лидер",
        "Участники проекта",
        "Наставник",
        "Статус",
        "Прогресс %",
        "Идея (15)",
        "Реализация (30)",
        "Задачи (20)",
        "Техника (20)",
        "Презентация (15)",
        "Итог (100)",
        "Дата завершения"
    );

    private static final List<String> HEADERS_KK = List.of(
        "Жоба ID",
        "Атауы",
        "Санат",
        "Топ",
        "Көшбасшы",
        "Жоба қатысушылары",
        "Тәлімгер",
        "Мәртебе",
        "Үлгерім %",
        "Идея (15)",
        "Іске асыру (30)",
        "Тапсырмалар (20)",
        "Техникалық (20)",
        "Таныстырылым (15)",
        "Қорытынды (100)",
        "Аяқталған күні"
    );

    private final JdbcTemplate jdbc;
    private final GlobalRoleResolver roles;

    public GradeExportService(JdbcTemplate jdbc, GlobalRoleResolver roles) {
        this.jdbc = jdbc;
        this.roles = roles;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public byte[] exportMentorGradesCsv(Actor actor, String lang) {
        roles.requireCurrent(actor);
        if (actor.role() != GlobalRole.MENTOR) {
            throw ApiException.forbidden();
        }
        String normalizedLang = normalizeLang(lang);
        return buildCsv(null, null, actor.userId(), normalizedLang);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public byte[] exportAdminGradesCsv(Actor actor, ProjectStatus status, Long categoryId, Long mentorId, String lang) {
        roles.requireCurrent(actor);
        if (!actor.role().isDepartmentViewer()) {
            throw ApiException.forbidden();
        }
        String normalizedLang = normalizeLang(lang);
        return buildCsv(status, categoryId, mentorId, normalizedLang);
    }

    private byte[] buildCsv(ProjectStatus status, Long categoryId, Long mentorId, String lang) {
        StringBuilder sql = new StringBuilder(
            """
            select p.id, p.title, p.team_id, p.status,
                   c.name_kk, c.name_ru, c.name_en,
                   te.name as team_name,
                   m.first_name as mentor_first, m.last_name as mentor_last,
                   (select count(*) from cf_task t where t.project_id = p.id and t.deleted_at is null) as total_tasks,
                   (select count(*) from cf_task t where t.project_id = p.id and t.deleted_at is null and t.status = 'DONE') as done_tasks,
                   e.idea_score, e.implementation_score, e.task_score, e.technical_score, e.presentation_score, e.total_score,
                   (select max(ph.occurred_at) from cf_project_history ph where ph.project_id = p.id and ph.event_type = 'COMPLETED') as completed_at
            from cf_project p
            join cf_category c on c.id = p.category_id
            join cf_team te on te.id = p.team_id
            left join jhi_user m on m.id = p.mentor_id
            left join cf_evaluation e on e.project_id = p.id
            where p.deleted_at is null
              and te.deleted_at is null
            """
        );

        List<Object> params = new ArrayList<>();
        if (status != null) {
            sql.append(" and p.status = ?");
            params.add(status.name());
        }
        if (categoryId != null) {
            sql.append(" and p.category_id = ?");
            params.add(categoryId);
        }
        if (mentorId != null) {
            sql.append(" and p.mentor_id = ?");
            params.add(mentorId);
        }
        sql.append(" order by p.id asc");

        List<GradeRow> rows = jdbc.query(
            sql.toString(),
            (rs, rowNum) -> {
                long totalTasks = rs.getLong("total_tasks");
                long doneTasks = rs.getLong("done_tasks");
                int progress = totalTasks == 0 ? 0 : (int) Math.min(100, Math.round((doneTasks * 100.0) / totalTasks));
                String category = switch (lang) {
                    case "kk" -> rs.getString("name_kk");
                    case "ru" -> rs.getString("name_ru");
                    default -> rs.getString("name_en");
                };
                String mentorName = fullName(rs.getString("mentor_first"), rs.getString("mentor_last"));
                Timestamp completedTs = rs.getTimestamp("completed_at");
                String completedAt = completedTs == null ? "" : COMPLETED_AT_FMT.format(completedTs.toInstant());
                return new GradeRow(
                    rs.getLong("id"),
                    rs.getString("title"),
                    category,
                    rs.getString("team_name"),
                    mentorName,
                    rs.getString("status"),
                    progress,
                    (Integer) rs.getObject("idea_score"),
                    (Integer) rs.getObject("implementation_score"),
                    (Integer) rs.getObject("task_score"),
                    (Integer) rs.getObject("technical_score"),
                    (Integer) rs.getObject("presentation_score"),
                    (Integer) rs.getObject("total_score"),
                    completedAt
                );
            },
            params.toArray()
        );

        Map<Long, String> leaders = loadLeaders();
        Map<Long, String> membersByProject = loadProjectMembers();

        List<String> headers = switch (lang) {
            case "kk" -> HEADERS_KK;
            case "ru" -> HEADERS_RU;
            default -> HEADERS_EN;
        };

        StringBuilder csv = new StringBuilder();
        csv.append(UTF8_BOM);
        appendRow(csv, headers);

        for (GradeRow row : rows) {
            List<String> cells = List.of(
                String.valueOf(row.projectId()),
                safe(row.title()),
                safe(row.category()),
                safe(row.teamName()),
                leaders.getOrDefault(row.projectId(), ""),
                membersByProject.getOrDefault(row.projectId(), ""),
                safe(row.mentorName()),
                safe(row.status()),
                String.valueOf(row.progressPercent()),
                scoreStr(row.ideaScore()),
                scoreStr(row.implementationScore()),
                scoreStr(row.taskScore()),
                scoreStr(row.technicalScore()),
                scoreStr(row.presentationScore()),
                scoreStr(row.totalScore()),
                safe(row.completedAt())
            );
            appendRow(csv, cells);
        }

        return csv.toString().getBytes(StandardCharsets.UTF_8);
    }

    private Map<Long, String> loadLeaders() {
        Map<Long, String> leaders = new LinkedHashMap<>();
        jdbc.query(
            """
            select p.id as project_id, u.first_name, u.last_name
            from cf_project p
            join cf_team_member tm on tm.team_id = p.team_id and tm.role = 'LEADER' and tm.left_at is null
            join jhi_user u on u.id = tm.user_id and u.deleted_at is null
            where p.deleted_at is null
            order by p.id asc, tm.id asc
            """,
            (RowCallbackHandler) rs ->
                leaders.putIfAbsent(rs.getLong("project_id"), fullName(rs.getString("first_name"), rs.getString("last_name")))
        );
        return leaders;
    }

    private Map<Long, String> loadProjectMembers() {
        Map<Long, List<String>> grouped = new LinkedHashMap<>();
        jdbc.query(
            """
            select pm.project_id, u.first_name, u.last_name
            from cf_project_member pm
            join jhi_user u on u.id = pm.user_id and u.deleted_at is null
            where pm.left_at is null
            order by pm.project_id asc, u.id asc
            """,
            (RowCallbackHandler) rs -> {
                String name = fullName(rs.getString("first_name"), rs.getString("last_name"));
                if (!name.isEmpty()) {
                    grouped.computeIfAbsent(rs.getLong("project_id"), k -> new ArrayList<>()).add(name);
                }
            }
        );
        Map<Long, String> result = new LinkedHashMap<>();
        grouped.forEach((projectId, names) -> result.put(projectId, String.join("; ", names)));
        return result;
    }

    static String normalizeLang(String lang) {
        if (lang == null || lang.isBlank()) {
            return "en";
        }
        String normalized = lang.trim().toLowerCase(Locale.ROOT);
        return switch (normalized) {
            case "kk", "ru", "en" -> normalized;
            default -> throw new ApiException(HttpStatus.BAD_REQUEST, "analytics.invalidLang");
        };
    }

    /** Neutralizes CSV formula injection (=, +, -, @, \t, \r) and applies RFC 4180 quoting. */
    public static String sanitizeCsvCell(String raw) {
        if (raw == null || raw.isEmpty()) {
            return "";
        }
        char first = raw.charAt(0);
        String safeValue = raw;
        if (first == '=' || first == '+' || first == '-' || first == '@' || first == '\t' || first == '\r') {
            safeValue = "'" + raw;
        }
        boolean needsQuotes =
            safeValue.indexOf(',') >= 0 ||
            safeValue.indexOf('"') >= 0 ||
            safeValue.indexOf('\n') >= 0 ||
            safeValue.indexOf('\r') >= 0 ||
            safeValue.startsWith(" ") ||
            safeValue.endsWith(" ");
        if (!needsQuotes) {
            return safeValue;
        }
        return "\"" + safeValue.replace("\"", "\"\"") + "\"";
    }

    private static void appendRow(StringBuilder sb, List<String> cells) {
        for (int i = 0; i < cells.size(); i++) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append(sanitizeCsvCell(cells.get(i)));
        }
        sb.append("\r\n");
    }

    private static String scoreStr(Integer value) {
        return value == null ? "" : value.toString();
    }

    private static String fullName(String first, String last) {
        String f = safe(first).trim();
        String l = safe(last).trim();
        if (f.isEmpty()) {
            return l;
        }
        if (l.isEmpty()) {
            return f;
        }
        return f + " " + l;
    }

    private static String safe(String value) {
        return value == null ? "" : value;
    }

    private record GradeRow(
        long projectId,
        String title,
        String category,
        String teamName,
        String mentorName,
        String status,
        int progressPercent,
        Integer ideaScore,
        Integer implementationScore,
        Integer taskScore,
        Integer technicalScore,
        Integer presentationScore,
        Integer totalScore,
        String completedAt
    ) {}
}
