package com.campusflow.analytics;

import com.campusflow.account.SessionGuard;
import com.campusflow.analytics.AnalyticsDtos.MentorAnalyticsOverviewDTO;
import com.campusflow.analytics.AnalyticsDtos.MentorPipelineAnalyticsDTO;
import com.campusflow.analytics.AnalyticsDtos.MentorRubricAnalyticsDTO;
import com.campusflow.analytics.AnalyticsDtos.ProjectContributionsDTO;
import com.campusflow.analytics.AnalyticsDtos.ProjectDefenseSheetDTO;
import com.campusflow.domain.enumeration.ProjectStatus;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class AnalyticsResource {

    private static final MediaType TEXT_CSV_UTF8 = new MediaType("text", "csv", StandardCharsets.UTF_8);

    private final MentorAnalyticsService mentorAnalytics;
    private final ProjectContributionsService projectContributions;
    private final MentorRubricAnalyticsService rubricAnalytics;
    private final GradeExportService gradeExport;
    private final ProjectDefenseSheetService defenseSheet;
    private final AnalyticsExportService analyticsExport;
    private final SessionGuard sessions;

    public AnalyticsResource(
        MentorAnalyticsService mentorAnalytics,
        ProjectContributionsService projectContributions,
        MentorRubricAnalyticsService rubricAnalytics,
        GradeExportService gradeExport,
        ProjectDefenseSheetService defenseSheet,
        AnalyticsExportService analyticsExport,
        SessionGuard sessions
    ) {
        this.mentorAnalytics = mentorAnalytics;
        this.projectContributions = projectContributions;
        this.rubricAnalytics = rubricAnalytics;
        this.gradeExport = gradeExport;
        this.defenseSheet = defenseSheet;
        this.analyticsExport = analyticsExport;
        this.sessions = sessions;
    }

    @GetMapping("/api/mentor/analytics/overview")
    public MentorAnalyticsOverviewDTO getMentorAnalyticsOverview(
        @RequestParam(required = false) Long mentorId,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to
    ) {
        return mentorAnalytics.overview(sessions.currentActor(), mentorId, AnalyticsPeriod.of(from, to));
    }

    @GetMapping("/api/projects/{id}/analytics/contributions")
    public ProjectContributionsDTO getProjectContributions(@PathVariable long id) {
        return projectContributions.contributions(sessions.currentActor(), id);
    }

    @GetMapping("/api/mentor/analytics/velocity")
    public MentorPipelineAnalyticsDTO getMentorAnalyticsVelocity(
        @RequestParam(defaultValue = "8") int weeks,
        @RequestParam(required = false) Long mentorId,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to
    ) {
        return mentorAnalytics.velocity(sessions.currentActor(), weeks, mentorId, AnalyticsPeriod.of(from, to));
    }

    @GetMapping("/api/mentor/analytics/evaluations")
    public MentorRubricAnalyticsDTO getMentorAnalyticsEvaluations(
        @RequestParam(required = false) Long categoryId,
        @RequestParam(required = false) Long mentorId,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to
    ) {
        return rubricAnalytics.evaluations(sessions.currentActor(), categoryId, mentorId, AnalyticsPeriod.of(from, to));
    }

    @GetMapping("/api/mentor/exports/grades.csv")
    public ResponseEntity<byte[]> exportMentorGradesCsv(@RequestParam(defaultValue = "en") String lang) {
        byte[] csv = gradeExport.exportMentorGradesCsv(sessions.currentActor(), lang);
        return csvResponse("mentor-grades.csv", csv);
    }

    @GetMapping("/api/mentor/exports/analytics.csv")
    public ResponseEntity<byte[]> exportMentorAnalyticsCsv(
        @RequestParam(required = false) Long mentorId,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
        @RequestParam(defaultValue = "en") String lang
    ) {
        AnalyticsPeriod period = AnalyticsPeriod.of(from, to);
        byte[] csv = analyticsExport.mentorCsv(sessions.currentActor(), mentorId, period, GradeExportService.normalizeLang(lang));
        return csvResponse(AdminAnalyticsResource.filename("mentor-analytics", period, "csv"), csv);
    }

    @GetMapping("/api/admin/exports/grades.csv")
    public ResponseEntity<byte[]> exportAdminGradesCsv(
        @RequestParam(required = false) ProjectStatus status,
        @RequestParam(required = false) Long categoryId,
        @RequestParam(required = false) Long mentorId,
        @RequestParam(defaultValue = "en") String lang
    ) {
        byte[] csv = gradeExport.exportAdminGradesCsv(sessions.currentActor(), status, categoryId, mentorId, lang);
        return csvResponse("admin-grades.csv", csv);
    }

    @GetMapping("/api/projects/{id}/defense-sheet")
    public ProjectDefenseSheetDTO getProjectDefenseSheet(@PathVariable long id) {
        return defenseSheet.defenseSheet(sessions.currentActor(), id);
    }

    private static ResponseEntity<byte[]> csvResponse(String filename, byte[] body) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(TEXT_CSV_UTF8);
        headers.setContentDisposition(ContentDisposition.attachment().filename(filename, StandardCharsets.UTF_8).build());
        return ResponseEntity.ok().headers(headers).body(body);
    }
}
