package com.campusflow.project;

import com.campusflow.account.SessionGuard;
import com.campusflow.discussion.ProblemFlagRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class ProjectProblemFlagResource {
    private final ProjectProblemFlagService flags;
    private final SessionGuard sessions;

    public ProjectProblemFlagResource(ProjectProblemFlagService flags, SessionGuard sessions) {
        this.flags = flags;
        this.sessions = sessions;
    }

    @PutMapping("/api/projects/{projectId}/problem-flag")
    public ProjectDTO set(@PathVariable @Min(1) long projectId, @Valid @RequestBody ProblemFlagRequest request) {
        return flags.set(sessions.currentActor(), projectId, request);
    }
}
