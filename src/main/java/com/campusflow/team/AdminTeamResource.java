package com.campusflow.team;

import com.campusflow.account.SessionGuard;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class AdminTeamResource {
    private final TeamService teams;
    private final SessionGuard sessions;

    public AdminTeamResource(TeamService teams, SessionGuard sessions) {
        this.teams = teams;
        this.sessions = sessions;
    }

    @GetMapping("/api/admin/teams")
    public List<TeamDTO> list(@RequestParam(required = false) String search) {
        return teams.adminList(sessions.currentActor(), search);
    }
}
