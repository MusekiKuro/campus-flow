package com.campusflow.assistant;

import com.campusflow.access.Actor;
import com.campusflow.access.ProjectAccessPolicy;
import com.campusflow.domain.SessionRecord;
import com.campusflow.repository.SessionRecordRepository;
import com.campusflow.shared.ApiException;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

@Service
class AssistantContextService {

    private static final int MAX_CONTEXT_CHARS = 32000;
    private final JdbcTemplate jdbc;
    private final ProjectAccessPolicy access;
    private final Clock clock;
    private final ObjectMapper mapper;
    private final SessionRecordRepository sessions;

    AssistantContextService(
        JdbcTemplate jdbc,
        ProjectAccessPolicy access,
        Clock clock,
        ObjectMapper mapper,
        SessionRecordRepository sessions
    ) {
        this.jdbc = jdbc;
        this.access = access;
        this.clock = clock;
        this.mapper = mapper;
        this.sessions = sessions;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    AssistantSnapshot snapshot(Actor actor, long projectId, AssistantChatRequest request) {
        requireSession(actor);
        access.requireContentRead(actor, projectId);
        Instant asOf = clock.instant();
        Map<String, Object> project = jdbc.queryForMap(
            "select id,title,description,status,start_date,deadline from cf_project where id=? and deleted_at is null",
            projectId
        );
        String title = safe(project.get("title"));
        String rawDescription = safe(project.get("description"));
        String description = truncate(rawDescription, 2000);
        Map<String, Object> projectInfo = new LinkedHashMap<>();
        projectInfo.put("id", projectId);
        projectInfo.put("sourceId", "project:" + projectId);
        projectInfo.put("title", title);
        projectInfo.put("description", description);
        projectInfo.put("status", project.get("status"));
        projectInfo.put("startDate", project.get("start_date"));
        projectInfo.put("deadline", project.get("deadline"));
        Map<String, Object> counts = jdbc.queryForMap(
            "select count(*) total, count(*) filter(where status='TODO') todo, " +
                "count(*) filter(where status='IN_PROGRESS') in_progress, count(*) filter(where status='REVIEW') review, " +
                "count(*) filter(where status='DONE') done from cf_task where project_id=? and deleted_at is null",
            projectId
        );
        boolean[] textTruncated = { rawDescription.length() > description.length() };
        List<Map<String, Object>> tasks = jdbc.query(
            "select id,title,description,status,deadline from cf_task " +
                "where project_id=? and deleted_at is null order by (status='DONE'),deadline,id limit 50",
            (rs, row) -> {
                long id = rs.getLong("id");
                String taskTitle = safe(rs.getString("title"));
                String taskDescription = safe(rs.getString("description"));
                String boundedTitle = truncate(taskTitle, 200);
                String boundedDescription = truncate(taskDescription, 400);
                textTruncated[0] |= taskTitle.length() > boundedTitle.length() || taskDescription.length() > boundedDescription.length();
                Map<String, Object> item = new LinkedHashMap<>();
                item.put("id", id);
                item.put("sourceId", "task:" + id);
                item.put("title", boundedTitle);
                item.put("description", boundedDescription);
                item.put("status", rs.getString("status"));
                item.put("deadline", rs.getDate("deadline").toLocalDate());
                return item;
            },
            projectId
        );
        long taskTotal = ((Number) counts.get("total")).longValue();
        List<Map<String, Object>> milestones = jdbc.query(
            "select id,title,description,status,deadline from cf_milestone " +
                "where project_id=? and deleted_at is null order by deadline,id limit 30",
            (rs, row) -> {
                long id = rs.getLong("id");
                String milestoneTitle = safe(rs.getString("title"));
                String milestoneDescription = safe(rs.getString("description"));
                String boundedTitle = truncate(milestoneTitle, 200);
                String boundedDescription = truncate(milestoneDescription, 400);
                textTruncated[0] |=
                    milestoneTitle.length() > boundedTitle.length() || milestoneDescription.length() > boundedDescription.length();
                Map<String, Object> item = new LinkedHashMap<>();
                item.put("id", id);
                item.put("sourceId", "milestone:" + id);
                item.put("title", boundedTitle);
                item.put("description", boundedDescription);
                item.put("status", rs.getString("status"));
                item.put("deadline", rs.getDate("deadline").toLocalDate());
                return item;
            },
            projectId
        );
        long milestoneTotal = jdbc.queryForObject(
            "select count(*) from cf_milestone where project_id=? and deleted_at is null",
            Long.class,
            projectId
        );
        boolean limited = textTruncated[0] || tasks.size() < taskTotal || milestones.size() < milestoneTotal;
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("asOf", asOf.toString());
        payload.put("project", projectInfo);
        payload.put("taskCounts", counts);
        payload.put("tasks", tasks);
        payload.put("milestones", milestones);
        String context = serialize(payload);
        while (context.length() > MAX_CONTEXT_CHARS && !milestones.isEmpty()) {
            milestones.remove(milestones.size() - 1);
            limited = true;
            context = serialize(payload);
        }
        while (context.length() > MAX_CONTEXT_CHARS && !tasks.isEmpty()) {
            tasks.remove(tasks.size() - 1);
            limited = true;
            context = serialize(payload);
        }
        if (context.length() > MAX_CONTEXT_CHARS) throw new ApiException(HttpStatus.BAD_GATEWAY, "assistant.providerError");
        Map<String, AssistantSourceDTO> sources = new LinkedHashMap<>();
        addSource(sources, new AssistantSourceDTO("project:" + projectId, "PROJECT", title, "/projects/" + projectId + "/overview"));
        tasks.forEach(item -> {
            long id = ((Number) item.get("id")).longValue();
            addSource(
                sources,
                new AssistantSourceDTO("task:" + id, "TASK", (String) item.get("title"), "/projects/" + projectId + "/tasks?task=" + id)
            );
        });
        milestones.forEach(item -> {
            long id = ((Number) item.get("id")).longValue();
            addSource(
                sources,
                new AssistantSourceDTO(
                    "milestone:" + id,
                    "MILESTONE",
                    (String) item.get("title"),
                    "/projects/" + projectId + "/milestones?milestoneId=" + id
                )
            );
        });
        return new AssistantSnapshot(projectId, asOf, context, limited, Map.copyOf(sources));
    }

    @Transactional(readOnly = true)
    void recheck(Actor actor, long projectId) {
        requireSession(actor);
        access.requireContentRead(actor, projectId);
    }

    private void requireSession(Actor actor) {
        SessionRecord session = sessions.findBySessionId(actor.sessionId()).orElseThrow(com.campusflow.shared.ApiException::unauthorized);
        if (
            !session.getUserId().equals(actor.userId()) ||
            session.getRevokedAt() != null ||
            !clock.instant().isBefore(session.getExpiresAt())
        ) throw com.campusflow.shared.ApiException.unauthorized();
    }

    private String serialize(Object value) {
        try {
            return mapper.writeValueAsString(value);
        } catch (tools.jackson.core.JacksonException exception) {
            throw new IllegalStateException("Unable to serialize assistant context");
        }
    }

    private static String safe(Object value) {
        return value == null ? "" : value.toString();
    }

    private static String truncate(String value, int limit) {
        return value.length() <= limit ? value : value.substring(0, limit);
    }

    private static void addSource(Map<String, AssistantSourceDTO> sources, AssistantSourceDTO source) {
        sources.put(source.id(), source);
    }
}
