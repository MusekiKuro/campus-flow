package com.campusflow.project;

import com.campusflow.access.Actor;
import com.campusflow.discussion.ProblemFlagRequest;
import com.campusflow.domain.enumeration.GlobalRole;
import com.campusflow.domain.enumeration.ProjectStatus;
import com.campusflow.shared.ApiException;
import java.sql.Timestamp;
import java.time.Clock;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ProjectProblemFlagService {
    private final JdbcTemplate jdbc;
    private final ProjectWriteGuard writes;
    private final ProjectService projects;
    private final Clock clock;

    public ProjectProblemFlagService(JdbcTemplate jdbc, ProjectWriteGuard writes, ProjectService projects, Clock clock) {
        this.jdbc = jdbc;
        this.writes = writes;
        this.projects = projects;
        this.clock = clock;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ProjectDTO set(Actor actor, long projectId, ProblemFlagRequest request) {
        ProjectWriteGuard.LockedProject project = writes.lockProject(projectId);
        writes.lockUsers(actor.userId());
        writes.requireRead(actor, project);
        if (project.status() == ProjectStatus.COMPLETED) throw ApiException.conflict("state.conflict");
        if (actor.role() != GlobalRole.MENTOR || !Long.valueOf(actor.userId()).equals(project.mentorId()))
            throw ApiException.forbidden();
        writes.requireVersion(project, request.expectedVersion());

        String reason = request.flagged() ? text(request.reason()) : null;
        Timestamp now = Timestamp.from(clock.instant());
        jdbc.update("update cf_project set problem_flag=?,problem_reason=?,problem_by_user_id=?,problem_at=?," +
                "version=version+1,updated_at=?,updated_by_user_id=? where id=?",
            request.flagged(), reason, request.flagged() ? actor.userId() : null, request.flagged() ? now : null,
            now, actor.userId(), projectId);
        return projects.raw(projectId);
    }

    private static String text(String value) {
        if (value == null || value.isBlank() || value.strip().length() > 10000)
            throw new ApiException(HttpStatus.BAD_REQUEST, "request.validation");
        return value.strip();
    }
}
