package com.campusflow.assistant;

import com.campusflow.access.Actor;
import com.campusflow.access.ProjectAccessPolicy;
import com.campusflow.analytics.AnalyticsDtos.ParticipantContributionDTO;
import com.campusflow.analytics.AnalyticsDtos.ProjectContributionsDTO;
import com.campusflow.analytics.ProjectContributionsService;
import com.campusflow.domain.SessionRecord;
import com.campusflow.domain.enumeration.GlobalRole;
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

/** Builds the bounded, read-only reviewer snapshot for the mentor brief. Only the assigned MENTOR or an ADMIN may read it. */
@Service
class MentorBriefContextService {

    private static final int MAX_CONTEXT_CHARS = 32000;
    private final JdbcTemplate jdbc;
    private final ProjectAccessPolicy access;
    private final ProjectContributionsService contributions;
    private final Clock clock;
    private final ObjectMapper mapper;
    private final SessionRecordRepository sessions;

    MentorBriefContextService(
        JdbcTemplate jdbc,
        ProjectAccessPolicy access,
        ProjectContributionsService contributions,
        Clock clock,
        ObjectMapper mapper,
        SessionRecordRepository sessions
    ) {
        this.jdbc = jdbc;
        this.access = access;
        this.contributions = contributions;
        this.clock = clock;
        this.mapper = mapper;
        this.sessions = sessions;
    }

    @Transactional(readOnly = true)
    void recheck(Actor actor, long projectId) {
        requireSession(actor);
        access.requireRead(actor, projectId);
        if (actor.role() != GlobalRole.MENTOR && actor.role() != GlobalRole.ADMIN) throw ApiException.forbidden();
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    AssistantSnapshot snapshot(Actor actor, long projectId) {
        recheck(actor, projectId);
        Instant asOf = clock.instant();
        Map<String, Object> project = jdbc.queryForMap(
            "select id,title,description,status,start_date,deadline from cf_project where id=? and deleted_at is null",
            projectId
        );
        String title = safe(project.get("title"));
        boolean[] cut = { false };
        Map<String, Object> projectInfo = new LinkedHashMap<>();
        projectInfo.put("sourceId", "project:" + projectId);
        projectInfo.put("title", title);
        projectInfo.put("description", bound(safe(project.get("description")), 2000, cut));
        projectInfo.put("status", project.get("status"));
        projectInfo.put("startDate", project.get("start_date"));
        projectInfo.put("deadline", project.get("deadline"));
        Map<String, Object> counts = jdbc.queryForMap(
            "select count(*) total, count(*) filter(where status='TODO') todo, " +
                "count(*) filter(where status='IN_PROGRESS') in_progress, count(*) filter(where status='REVIEW') review, " +
                "count(*) filter(where status='DONE') done from cf_task where project_id=? and deleted_at is null",
            projectId
        );
        List<Map<String, Object>> tasks = jdbc.query(
            "select id,title,description,status,deadline from cf_task " +
                "where project_id=? and deleted_at is null order by (status='DONE'),deadline,id limit 40",
            (rs, row) -> {
                Map<String, Object> item = new LinkedHashMap<>();
                long id = rs.getLong("id");
                item.put("sourceId", "task:" + id);
                item.put("title", bound(safe(rs.getString("title")), 200, cut));
                item.put("description", bound(safe(rs.getString("description")), 300, cut));
                item.put("status", rs.getString("status"));
                item.put("deadline", rs.getDate("deadline").toLocalDate());
                return item;
            },
            projectId
        );
        List<Map<String, Object>> milestones = jdbc.query(
            "select id,title,description,status,deadline,check_remarks,reopen_reason,checked_at " +
                "from cf_milestone where project_id=? and deleted_at is null order by deadline,id limit 30",
            (rs, row) -> {
                Map<String, Object> item = new LinkedHashMap<>();
                long id = rs.getLong("id");
                item.put("sourceId", "milestone:" + id);
                item.put("title", bound(safe(rs.getString("title")), 200, cut));
                item.put("description", bound(safe(rs.getString("description")), 300, cut));
                item.put("status", rs.getString("status"));
                item.put("deadline", rs.getDate("deadline").toLocalDate());
                item.put("checked", rs.getTimestamp("checked_at") != null);
                item.put("checkRemarks", bound(safe(rs.getString("check_remarks")), 300, cut));
                item.put("reopenReason", bound(safe(rs.getString("reopen_reason")), 300, cut));
                return item;
            },
            projectId
        );
        long taskTotal = ((Number) counts.get("total")).longValue();
        long milestoneTotal = jdbc.queryForObject(
            "select count(*) from cf_milestone where project_id=? and deleted_at is null",
            Long.class,
            projectId
        );
        List<Map<String, Object>> projectHistory = jdbc.query(
            "select event_type,previous_status,new_status,reason,occurred_at from cf_project_history " +
                "where project_id=? order by occurred_at desc,id desc limit 15",
            (rs, row) -> {
                Map<String, Object> item = new LinkedHashMap<>();
                item.put("event", rs.getString("event_type"));
                item.put("from", rs.getString("previous_status"));
                item.put("to", rs.getString("new_status"));
                item.put("reason", bound(safe(rs.getString("reason")), 300, cut));
                item.put("at", rs.getTimestamp("occurred_at").toInstant());
                return item;
            },
            projectId
        );
        List<Map<String, Object>> taskReturns = jdbc.query(
            "select th.task_id,th.reason,th.occurred_at from cf_task_history th " +
                "join cf_task t on t.id=th.task_id where t.project_id=? and t.deleted_at is null and th.previous_status='REVIEW' " +
                "and th.new_status='IN_PROGRESS' order by th.occurred_at desc,th.id desc limit 15",
            (rs, row) -> {
                Map<String, Object> item = new LinkedHashMap<>();
                item.put("sourceId", "task:" + rs.getLong("task_id"));
                item.put("reason", bound(safe(rs.getString("reason")), 300, cut));
                item.put("at", rs.getTimestamp("occurred_at").toInstant());
                return item;
            },
            projectId
        );
        List<Map<String, Object>> feedback = jdbc.query(
            "select text,created_at from cf_mentor_feedback where project_id=? " + "order by created_at desc,id desc limit 5",
            (rs, row) -> {
                Map<String, Object> item = new LinkedHashMap<>();
                item.put("text", bound(safe(rs.getString("text")), 400, cut));
                item.put("at", rs.getTimestamp("created_at").toInstant());
                return item;
            },
            projectId
        );
        Map<String, Object> contribution = contributionAggregate(actor, projectId);
        boolean limited = cut[0] || tasks.size() < taskTotal || milestones.size() < milestoneTotal;
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("asOf", asOf.toString());
        payload.put("project", projectInfo);
        payload.put("taskCounts", counts);
        payload.put("milestones", milestones);
        payload.put("tasks", tasks);
        payload.put("projectHistory", projectHistory);
        payload.put("taskReturnsFromReview", taskReturns);
        payload.put("teamContribution", contribution);
        payload.put("mentorFeedback", feedback);
        String context = serialize(payload);
        for (List<Map<String, Object>> trim : List.<List<Map<String, Object>>>of(
            feedback,
            taskReturns,
            projectHistory,
            tasks,
            milestones
        )) {
            while (context.length() > MAX_CONTEXT_CHARS && !trim.isEmpty()) {
                trim.remove(trim.size() - 1);
                limited = true;
                context = serialize(payload);
            }
        }
        if (context.length() > MAX_CONTEXT_CHARS) throw new ApiException(HttpStatus.BAD_GATEWAY, "assistant.providerError");
        Map<String, AssistantSourceDTO> sources = new LinkedHashMap<>();
        sources.put(
            "project:" + projectId,
            new AssistantSourceDTO("project:" + projectId, "PROJECT", title, "/projects/" + projectId + "/overview")
        );
        for (Map<String, Object> item : tasks) {
            String id = (String) item.get("sourceId");
            sources.put(
                id,
                new AssistantSourceDTO(id, "TASK", (String) item.get("title"), "/projects/" + projectId + "/tasks?task=" + id.substring(5))
            );
        }
        for (Map<String, Object> item : milestones) {
            String id = (String) item.get("sourceId");
            sources.put(
                id,
                new AssistantSourceDTO(
                    id,
                    "MILESTONE",
                    (String) item.get("title"),
                    "/projects/" + projectId + "/milestones?milestoneId=" + id.substring(10)
                )
            );
        }
        return new AssistantSnapshot(projectId, asOf, context, limited, Map.copyOf(sources));
    }

    /** Anonymised per-participant counts from the FEAT-02 contribution analytics: ordinals instead of names or contacts. */
    private Map<String, Object> contributionAggregate(Actor actor, long projectId) {
        ProjectContributionsDTO dto = contributions.contributions(actor, projectId);
        List<Map<String, Object>> participants = new ArrayList<>();
        int ordinal = 1;
        for (ParticipantContributionDTO p : dto.participants()) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("participant", "P" + ordinal++);
            item.put("teamRole", p.teamRole());
            item.put("activeMember", p.activeMember());
            item.put("todo", p.todoCount());
            item.put("inProgress", p.inProgressCount());
            item.put("review", p.reviewCount());
            item.put("done", p.doneCount());
            item.put("overdue", p.overdueTaskCount());
            item.put("returnedFromReview", p.returnedFromReviewCount());
            item.put("comments", p.commentCount());
            item.put("attachments", p.attachmentCount());
            item.put("lastActivityAt", p.lastActivityAt());
            item.put("flags", p.flags());
            participants.add(item);
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("totalDoneTasks", dto.totalDoneTasks());
        result.put("participants", participants);
        return result;
    }

    private void requireSession(Actor actor) {
        SessionRecord session = sessions.findBySessionId(actor.sessionId()).orElseThrow(ApiException::unauthorized);
        if (
            !session.getUserId().equals(actor.userId()) ||
            session.getRevokedAt() != null ||
            !clock.instant().isBefore(session.getExpiresAt())
        ) throw ApiException.unauthorized();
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

    private static String bound(String value, int limit, boolean[] cut) {
        if (value.length() <= limit) return value;
        cut[0] = true;
        return value.substring(0, limit);
    }
}
