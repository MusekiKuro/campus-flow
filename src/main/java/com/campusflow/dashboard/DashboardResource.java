package com.campusflow.dashboard;

import com.campusflow.account.SessionGuard;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class DashboardResource {
    private final DashboardService dashboards;
    private final SessionGuard sessions;

    public DashboardResource(DashboardService dashboards, SessionGuard sessions) {
        this.dashboards = dashboards;
        this.sessions = sessions;
    }

    @GetMapping("/api/dashboard")
    public Object getDashboard() { return dashboards.get(sessions.currentActor()); }
}
