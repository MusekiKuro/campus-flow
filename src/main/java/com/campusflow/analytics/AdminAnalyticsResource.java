package com.campusflow.analytics;

import com.campusflow.account.SessionGuard;
import com.campusflow.analytics.AdminAnalyticsDtos.AdminMentorAnalyticsDTO;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class AdminAnalyticsResource {

    private final AdminMentorAnalyticsService analytics;
    private final SessionGuard sessions;

    public AdminAnalyticsResource(AdminMentorAnalyticsService analytics, SessionGuard sessions) {
        this.analytics = analytics;
        this.sessions = sessions;
    }

    @GetMapping("/api/admin/analytics/mentors")
    @PreAuthorize("hasAnyAuthority('ROLE_ADMIN','ROLE_HEAD')")
    public AdminMentorAnalyticsDTO getAdminMentorAnalytics() {
        return analytics.mentors(sessions.currentActor());
    }
}
