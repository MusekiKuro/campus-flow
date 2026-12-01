package com.campusflow.analytics;

import com.campusflow.account.SessionGuard;
import com.campusflow.analytics.AdminAnalyticsDtos.AdminMentorAnalyticsDTO;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class AdminAnalyticsResource {

    private static final MediaType TEXT_CSV_UTF8 = new MediaType("text", "csv", StandardCharsets.UTF_8);

    private final AdminMentorAnalyticsService analytics;
    private final AnalyticsExportService exports;
    private final SessionGuard sessions;

    public AdminAnalyticsResource(AdminMentorAnalyticsService analytics, AnalyticsExportService exports, SessionGuard sessions) {
        this.analytics = analytics;
        this.exports = exports;
        this.sessions = sessions;
    }

    @GetMapping("/api/admin/analytics/mentors")
    @PreAuthorize("hasAnyAuthority('ROLE_ADMIN','ROLE_HEAD')")
    public AdminMentorAnalyticsDTO getAdminMentorAnalytics(
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to
    ) {
        return analytics.mentors(sessions.currentActor(), AnalyticsPeriod.of(from, to));
    }

    /* Exports share the JSON read's authorisation: ADMIN and HEAD here, then AdminMentorAnalyticsService.requireAccess. */
    @GetMapping("/api/admin/analytics/mentors.csv")
    @PreAuthorize("hasAnyAuthority('ROLE_ADMIN','ROLE_HEAD')")
    public ResponseEntity<byte[]> exportCsv(
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
        @RequestParam(defaultValue = "en") String lang
    ) {
        AnalyticsPeriod period = AnalyticsPeriod.of(from, to);
        byte[] body = exports.departmentCsv(sessions.currentActor(), period, GradeExportService.normalizeLang(lang));
        return download(TEXT_CSV_UTF8, filename("department-analytics", period, "csv"), body);
    }

    @GetMapping("/api/admin/analytics/mentors.pdf")
    @PreAuthorize("hasAnyAuthority('ROLE_ADMIN','ROLE_HEAD')")
    public ResponseEntity<byte[]> exportPdf(
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
        @RequestParam(defaultValue = "en") String lang
    ) {
        AnalyticsPeriod period = AnalyticsPeriod.of(from, to);
        byte[] body = exports.departmentPdf(sessions.currentActor(), period, GradeExportService.normalizeLang(lang));
        return download(MediaType.APPLICATION_PDF, filename("department-analytics", period, "pdf"), body);
    }

    static String filename(String base, AnalyticsPeriod period, String extension) {
        return period.isAll() ? base + "." + extension : base + "-" + period.from() + "_" + period.to() + "." + extension;
    }

    static ResponseEntity<byte[]> download(MediaType type, String filename, byte[] body) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(type);
        headers.setContentDisposition(ContentDisposition.attachment().filename(filename, StandardCharsets.UTF_8).build());
        return ResponseEntity.ok().headers(headers).body(body);
    }
}
