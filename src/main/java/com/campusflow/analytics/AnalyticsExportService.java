package com.campusflow.analytics;

import com.campusflow.access.Actor;
import com.campusflow.analytics.AdminAnalyticsDtos.AdminMentorAnalyticsDTO;
import com.campusflow.analytics.AnalyticsDtos.MentorAnalyticsOverviewDTO;
import com.campusflow.analytics.AnalyticsDtos.MentorPipelineAnalyticsDTO;
import com.campusflow.analytics.AnalyticsDtos.MentorRubricAnalyticsDTO;
import java.time.Clock;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/**
 * CSV and PDF exports of department analytics (ADMIN) and CSV of a mentor's analytics (own, or a chosen mentor for HEAD) for a selected period
 * (ANALYTICS-02). Access is enforced by the analytics services the exports are built from, so an export is exactly as
 * visible as the corresponding JSON read.
 */
@Service
public class AnalyticsExportService {

    private final AdminMentorAnalyticsService adminAnalytics;
    private final MentorAnalyticsService mentorAnalytics;
    private final MentorRubricAnalyticsService rubricAnalytics;
    private final Clock clock;

    public AnalyticsExportService(
        AdminMentorAnalyticsService adminAnalytics,
        MentorAnalyticsService mentorAnalytics,
        MentorRubricAnalyticsService rubricAnalytics,
        Clock clock
    ) {
        this.adminAnalytics = adminAnalytics;
        this.mentorAnalytics = mentorAnalytics;
        this.rubricAnalytics = rubricAnalytics;
        this.clock = clock;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public byte[] departmentCsv(Actor actor, AnalyticsPeriod period, String lang) {
        return departmentReport(actor, period, lang).toCsv();
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public byte[] departmentPdf(Actor actor, AnalyticsPeriod period, String lang) {
        return AnalyticsPdfWriter.render(departmentReport(actor, period, lang), lang);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public byte[] mentorCsv(Actor actor, Long mentorId, AnalyticsPeriod period, String lang) {
        MentorAnalyticsOverviewDTO overview = mentorAnalytics.overview(actor, mentorId, period);
        MentorPipelineAnalyticsDTO pipeline = mentorAnalytics.velocity(actor, 8, mentorId, period);
        MentorRubricAnalyticsDTO rubric = rubricAnalytics.evaluations(actor, null, mentorId, period);
        return AnalyticsReportBuilders.mentor(overview, pipeline, rubric, period, clock.instant(), lang).toCsv();
    }

    private AnalyticsReport departmentReport(Actor actor, AnalyticsPeriod period, String lang) {
        AdminMentorAnalyticsDTO data = adminAnalytics.mentors(actor, period);
        return AnalyticsReportBuilders.department(data, period, lang);
    }
}
