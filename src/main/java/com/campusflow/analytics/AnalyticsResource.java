package com.campusflow.analytics;

import com.campusflow.account.SessionGuard;
import com.campusflow.analytics.AnalyticsDtos.MentorAnalyticsOverviewDTO;
import com.campusflow.analytics.AnalyticsDtos.MentorPipelineAnalyticsDTO;
import com.campusflow.analytics.AnalyticsDtos.ProjectContributionsDTO;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class AnalyticsResource {

    private final MentorAnalyticsService mentorAnalytics;
    private final ProjectContributionsService projectContributions;
    private final SessionGuard sessions;

    public AnalyticsResource(
        MentorAnalyticsService mentorAnalytics,
        ProjectContributionsService projectContributions,
        SessionGuard sessions
    ) {
        this.mentorAnalytics = mentorAnalytics;
        this.projectContributions = projectContributions;
        this.sessions = sessions;
    }

    @GetMapping("/api/mentor/analytics/overview")
    public MentorAnalyticsOverviewDTO getMentorAnalyticsOverview() {
        return mentorAnalytics.overview(sessions.currentActor());
    }

    @GetMapping("/api/projects/{id}/analytics/contributions")
    public ProjectContributionsDTO getProjectContributions(@PathVariable long id) {
        return projectContributions.contributions(sessions.currentActor(), id);
    }

    @GetMapping("/api/mentor/analytics/velocity")
    public MentorPipelineAnalyticsDTO getMentorAnalyticsVelocity(@RequestParam(defaultValue = "8") int weeks) {
        return mentorAnalytics.velocity(sessions.currentActor(), weeks);
    }
}
