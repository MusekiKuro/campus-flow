package com.campusflow.discussion;

import com.campusflow.access.Actor;
import com.campusflow.access.ProjectAccessPolicy;
import com.campusflow.domain.enumeration.GlobalRole;
import com.campusflow.domain.enumeration.ProjectStatus;
import com.campusflow.notification.BusinessEvent;
import com.campusflow.notification.DomainEvents;
import com.campusflow.project.ProjectWriteGuard;
import com.campusflow.shared.ApiException;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class MentorFeedbackService {

    private final JdbcTemplate jdbc;
    private final ProjectWriteGuard writes;
    private final ProjectAccessPolicy access;
    private final DomainEvents events;
    private final Clock clock;

    public MentorFeedbackService(
        JdbcTemplate jdbc,
        ProjectWriteGuard writes,
        ProjectAccessPolicy access,
        DomainEvents events,
        Clock clock
    ) {
        this.jdbc = jdbc;
        this.writes = writes;
        this.access = access;
        this.events = events;
        this.clock = clock;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public List<MentorFeedbackDTO> list(Actor actor, long projectId) {
        access.requireContentRead(actor, projectId);
        return jdbc.query(
            "select f.id,f.project_id,f.text,f.created_at,u.id mentor_id,u.first_name,u.last_name " +
                "from cf_mentor_feedback f join jhi_user u on u.id=f.mentor_id where f.project_id=? " +
                "order by f.created_at,f.id",
            (rs, row) -> map(rs),
            projectId
        );
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public MentorFeedbackDTO create(Actor actor, long projectId, FeedbackRequest request) {
        ProjectWriteGuard.LockedProject project = writes.lockProject(projectId);
        writes.lockUsers(actor.userId());
        writes.requireRead(actor, project);
        if (project.status() == ProjectStatus.COMPLETED) throw ApiException.conflict("state.conflict");
        if (actor.role() != GlobalRole.MENTOR) throw ApiException.forbidden();
        if (!Objects.equals(project.mentorId(), actor.userId())) throw ApiException.notFound();
        String text = text(request.text());
        Instant now = clock.instant();
        long id = jdbc.queryForObject(
            "insert into cf_mentor_feedback(project_id,mentor_id,text,created_by_user_id," +
                "updated_by_user_id,created_at,updated_at) values (?,?,?,?,?,?,?) returning id",
            Long.class,
            projectId,
            actor.userId(),
            text,
            actor.userId(),
            actor.userId(),
            Timestamp.from(now),
            Timestamp.from(now)
        );
        events.record(
            BusinessEvent.create(
                "project:" + projectId + ":feedback:" + id + ":new",
                "NEW_FEEDBACK",
                id,
                projectId,
                new BusinessEvent.Payload(actor.userId(), null, "feedback.new"),
                clock
            )
        );
        return feedback(projectId, id);
    }

    private MentorFeedbackDTO feedback(long projectId, long id) {
        return jdbc.query(
            "select f.id,f.project_id,f.text,f.created_at,u.id mentor_id,u.first_name,u.last_name " +
                "from cf_mentor_feedback f join jhi_user u on u.id=f.mentor_id where f.id=? and f.project_id=?",
            rs -> {
                if (!rs.next()) throw ApiException.notFound();
                return map(rs);
            },
            id,
            projectId
        );
    }

    private static MentorFeedbackDTO map(ResultSet rs) throws SQLException {
        Timestamp createdAt = rs.getTimestamp("created_at");
        return new MentorFeedbackDTO(
            rs.getLong("id"),
            rs.getLong("project_id"),
            new DiscussionUserDTO(rs.getLong("mentor_id"), safe(rs.getString("first_name")), safe(rs.getString("last_name"))),
            rs.getString("text"),
            createdAt == null ? null : createdAt.toInstant()
        );
    }

    private static String text(String value) {
        if (value == null || value.isBlank() || value.strip().length() > 10000) throw new ApiException(
            HttpStatus.BAD_REQUEST,
            "request.validation"
        );
        return value.strip();
    }

    private static String safe(String value) {
        return value == null ? "" : value;
    }
}
