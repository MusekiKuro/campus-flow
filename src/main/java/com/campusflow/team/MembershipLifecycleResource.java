package com.campusflow.team;

import com.campusflow.account.SessionGuard;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
public class MembershipLifecycleResource {
    private final MembershipLifecycleService lifecycle;
    private final TeamArchiveService archive;
    private final SessionGuard sessions;

    public MembershipLifecycleResource(MembershipLifecycleService lifecycle, TeamArchiveService archive,
                                       SessionGuard sessions) {
        this.lifecycle = lifecycle;
        this.archive = archive;
        this.sessions = sessions;
    }

    @DeleteMapping("/api/projects/{projectId}/members/{userId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void leaveProject(@PathVariable @Min(1) long projectId, @PathVariable @Min(1) long userId,
                             @RequestParam @Min(0) long expectedVersion) {
        lifecycle.leaveProject(sessions.currentActor(), projectId, userId, expectedVersion);
    }

    @DeleteMapping("/api/teams/{teamId}/members/{userId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void leaveTeam(@PathVariable @Min(1) long teamId, @PathVariable @Min(1) long userId,
                          @RequestParam @Min(0) long expectedVersion) {
        lifecycle.leaveTeam(sessions.currentActor(), teamId, userId, expectedVersion);
    }

    @PostMapping("/api/teams/{teamId}/transfer-leadership")
    public TeamDTO transferLeadership(@PathVariable @Min(1) long teamId,
                                      @Valid @RequestBody LeadershipTransferRequest request) {
        return lifecycle.transferLeadership(sessions.currentActor(), teamId, request.successorId(), request.expectedVersion());
    }

    @PostMapping("/api/admin/teams/{teamId}/close")
    public ClosedTeamDTO closeTeam(@PathVariable @Min(1) long teamId, @Valid @RequestBody TeamClosureRequest request) {
        return ClosedTeamDTO.from(archive.closeTeam(sessions.currentActor(), teamId, request.expectedVersion()));
    }
}
