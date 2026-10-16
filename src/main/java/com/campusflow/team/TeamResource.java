package com.campusflow.team;

import com.campusflow.account.SessionGuard;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
public class TeamResource {
    private final TeamService teams;
    private final MembershipRequestService requests;
    private final SessionGuard guard;

    public TeamResource(TeamService teams, MembershipRequestService requests, SessionGuard guard) {
        this.teams = teams; this.requests = requests; this.guard = guard;
    }

    @GetMapping("/api/teams")
    public List<TeamDTO> list() { return teams.list(guard.currentActor()); }

    @PostMapping("/api/teams")
    @ResponseStatus(HttpStatus.CREATED)
    public TeamDTO create(@Valid @RequestBody TeamDraft draft) { return teams.create(guard.currentActor(), draft); }

    @GetMapping("/api/teams/{id}")
    public TeamDTO get(@PathVariable @Min(1) long id) { return teams.get(guard.currentActor(), id); }

    @PutMapping("/api/teams/{id}")
    public TeamDTO update(@PathVariable @Min(1) long id, @Valid @RequestBody TeamUpdateRequest change) {
        return teams.update(guard.currentActor(), id, change);
    }

    @GetMapping("/api/team-catalog")
    public PageTeamCardDTO catalog(@RequestParam(defaultValue = "0") int page,
                                   @RequestParam(defaultValue = "20") int size,
                                   @RequestParam(required = false) String search) {
        return teams.catalog(guard.currentActor(), page, size, search);
    }

    @GetMapping("/api/teams/{teamId}/members")
    public List<TeamMemberDTO> members(@PathVariable @Min(1) long teamId) {
        return teams.members(guard.currentActor(), teamId);
    }

    @PostMapping("/api/teams/{teamId}/join-requests")
    @ResponseStatus(HttpStatus.CREATED)
    public MembershipRequestDTO requestJoin(@PathVariable @Min(1) long teamId) {
        return requests.requestJoin(guard.currentActor(), teamId);
    }

    @PostMapping("/api/teams/{teamId}/invitations")
    @ResponseStatus(HttpStatus.CREATED)
    public MembershipRequestDTO invite(@PathVariable @Min(1) long teamId, @Valid @RequestBody InviteRequest invite) {
        return requests.invite(guard.currentActor(), teamId, invite.userId());
    }
}
