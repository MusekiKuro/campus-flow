package com.campusflow.analytics;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.campusflow.analytics.AdminAnalyticsDtos.AdminCategorySummaryDTO;
import com.campusflow.analytics.AdminAnalyticsDtos.AdminMentorAnalyticsDTO;
import com.campusflow.analytics.AdminAnalyticsDtos.AdminMentorLoadDTO;
import com.campusflow.analytics.AdminAnalyticsDtos.EvaluationCalibrationDTO;
import com.campusflow.analytics.AdminAnalyticsDtos.ReactionTimeDTO;
import com.campusflow.analytics.AdminMentorAnalyticsService.DatedReaction;
import com.campusflow.analytics.AdminMentorAnalyticsService.HistoryEvent;
import com.campusflow.analytics.AnalyticsComparisonDtos.MetricComparisonDTO;
import com.campusflow.analytics.AnalyticsComparisonDtos.PeriodComparisonDTO;
import com.campusflow.domain.enumeration.ProjectEventType;
import com.campusflow.shared.ApiException;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

class AnalyticsPeriodAndExportUnitTest {

    private static final LocalDate D = LocalDate.of(2026, 9, 1);

    // ---- period validation and boundaries ---------------------------------------------------------------------

    @Test
    void noBoundsMeansAllTimeAndHasNoPreviousPeriod() {
        AnalyticsPeriod period = AnalyticsPeriod.of(null, null);
        assertThat(period.isAll()).isTrue();
        assertThat(period.previous()).isNull();
        assertThat(period.toDto()).isNull();
        assertThat(period.contains(Instant.parse("1999-01-01T00:00:00Z"))).isTrue();
        assertThat(period.overlaps(D, D)).isTrue();
    }

    @Test
    void rejectsHalfOpenInvertedAndTooLongRanges() {
        assertBadRequest(() -> AnalyticsPeriod.of(D, null));
        assertBadRequest(() -> AnalyticsPeriod.of(null, D));
        assertBadRequest(() -> AnalyticsPeriod.of(D.plusDays(1), D));
        // 5 years inclusive is the limit: 2026-09-01 .. 2031-08-31
        assertThat(AnalyticsPeriod.of(D, LocalDate.of(2031, 8, 31)).days()).isEqualTo(1826);
        assertBadRequest(() -> AnalyticsPeriod.of(D, LocalDate.of(2031, 9, 1)));
        assertThat(AnalyticsPeriod.of(D, D).days()).isEqualTo(1);
    }

    private static void assertBadRequest(Runnable action) {
        assertThatThrownBy(action::run).isInstanceOfSatisfying(ApiException.class, e -> {
            assertThat(e.status()).isEqualTo(HttpStatus.BAD_REQUEST);
            assertThat(e.code()).isEqualTo("analytics.invalidPeriod");
        });
    }

    @Test
    void eventsAreAttributedByAlmatyCalendarDays() {
        AnalyticsPeriod september = AnalyticsPeriod.of(LocalDate.of(2026, 9, 1), LocalDate.of(2026, 9, 30));
        // Asia/Almaty is UTC+5: midnight Sep 1 local is Aug 31 19:00 UTC
        assertThat(september.fromInstant()).isEqualTo(Instant.parse("2026-08-31T19:00:00Z"));
        assertThat(september.toExclusiveInstant()).isEqualTo(Instant.parse("2026-09-30T19:00:00Z"));
        assertThat(september.contains(Instant.parse("2026-08-31T18:59:59Z"))).isFalse();
        assertThat(september.contains(Instant.parse("2026-08-31T19:00:00Z"))).isTrue();
        assertThat(september.contains(Instant.parse("2026-09-30T18:59:59Z"))).isTrue();
        assertThat(september.contains(Instant.parse("2026-09-30T19:00:00Z"))).isFalse();
    }

    @Test
    void projectSpanOverlapIsInclusiveOnBothEnds() {
        AnalyticsPeriod period = AnalyticsPeriod.of(LocalDate.of(2026, 9, 10), LocalDate.of(2026, 9, 20));
        assertThat(period.overlaps(LocalDate.of(2026, 9, 20), LocalDate.of(2026, 12, 1))).isTrue();
        assertThat(period.overlaps(LocalDate.of(2026, 1, 1), LocalDate.of(2026, 9, 10))).isTrue();
        assertThat(period.overlaps(LocalDate.of(2026, 9, 21), LocalDate.of(2026, 12, 1))).isFalse();
        assertThat(period.overlaps(LocalDate.of(2026, 1, 1), LocalDate.of(2026, 9, 9))).isFalse();
    }

    @Test
    void previousPeriodHasTheSameLengthAndEndsTheDayBefore() {
        AnalyticsPeriod period = AnalyticsPeriod.of(LocalDate.of(2026, 9, 1), LocalDate.of(2027, 1, 31));
        AnalyticsPeriod previous = period.previous();
        assertThat(previous.to()).isEqualTo(LocalDate.of(2026, 8, 31));
        assertThat(previous.days()).isEqualTo(period.days());
        assertThat(previous.from()).isEqualTo(LocalDate.of(2026, 4, 1));
        AnalyticsPeriod oneDay = AnalyticsPeriod.of(D, D).previous();
        assertThat(oneDay.from())
            .isEqualTo(oneDay.to())
            .isEqualTo(LocalDate.of(2026, 8, 31));
    }

    // ---- deltas -----------------------------------------------------------------------------------------------

    @Test
    void deltaIsCurrentMinusPreviousAndMissingWhenEitherSideIsEmpty() {
        assertThat(AnalyticsComparisonDtos.metric("a", 12.5, 10.0).delta()).isEqualTo(2.5);
        assertThat(AnalyticsComparisonDtos.metric("a", 3L, 5L).delta()).isEqualTo(-2.0);
        assertThat(AnalyticsComparisonDtos.metric("a", (Double) null, 5.0).delta()).isNull();
        assertThat(AnalyticsComparisonDtos.metric("a", 4.0, (Double) null).delta()).isNull();
        assertThat(AnalyticsComparisonDtos.comparison(AnalyticsPeriod.ALL_TIME, List.of())).isNull();
    }

    @Test
    void reactionsKeepTheDateOfTheDecisionForPeriodAttribution() {
        Instant t0 = Instant.parse("2026-09-30T18:00:00Z");
        List<DatedReaction> dated = AdminMentorAnalyticsService.datedReactions(
            List.of(
                new HistoryEvent(1, ProjectEventType.SUBMITTED, 10, t0),
                new HistoryEvent(1, ProjectEventType.APPROVED, 77, t0.plusSeconds(3600 * 2))
            )
        );
        assertThat(dated).hasSize(1);
        assertThat(dated.get(0).decidedAt()).isEqualTo(Instant.parse("2026-09-30T20:00:00Z"));
        // 20:00 UTC on Sep 30 is already October 1 in Almaty
        assertThat(AnalyticsPeriod.of(LocalDate.of(2026, 9, 1), LocalDate.of(2026, 9, 30)).contains(dated.get(0).decidedAt())).isFalse();
        assertThat(AnalyticsPeriod.of(LocalDate.of(2026, 10, 1), LocalDate.of(2026, 10, 31)).contains(dated.get(0).decidedAt())).isTrue();
    }

    // ---- CSV ---------------------------------------------------------------------------------------------------

    @Test
    void csvHasBomSemicolonSeparatorAndNeutralisedFormulas() {
        AnalyticsReport report = new AnalyticsReport(
            "T",
            List.of("meta"),
            List.of(
                new AnalyticsReport.Table(
                    "H",
                    List.of("a", "b"),
                    List.of(
                        List.of("=SUM(A1)", "-5"),
                        List.of("+cmd", "@x"),
                        List.of("-1,5", "+2.5"),
                        List.of("a;b", "say \"hi\""),
                        List.of("-abc", "7%")
                    )
                )
            )
        );
        String csv = new String(report.toCsv(), StandardCharsets.UTF_8);
        assertThat(csv).startsWith("﻿T\r\nmeta\r\n");
        assertThat(csv).contains("a;b\r\n");
        assertThat(csv).contains("'=SUM(A1);-5\r\n");
        assertThat(csv).contains("'+cmd;'@x\r\n");
        assertThat(csv).contains("-1,5;+2.5\r\n");
        assertThat(csv).contains("\"a;b\";\"say \"\"hi\"\"\"\r\n");
        assertThat(csv).contains("'-abc;7%\r\n");
    }

    @Test
    void departmentReportIsLocalisedAndShowsPeriodComparison() {
        AdminMentorAnalyticsDTO data = department();
        AnalyticsPeriod period = AnalyticsPeriod.of(LocalDate.of(2026, 9, 1), LocalDate.of(2027, 1, 31));
        String en = new String(AnalyticsReportBuilders.department(data, period, "en").toCsv(), StandardCharsets.UTF_8);
        String ru = new String(AnalyticsReportBuilders.department(data, period, "ru").toCsv(), StandardCharsets.UTF_8);
        String kk = new String(AnalyticsReportBuilders.department(data, period, "kk").toCsv(), StandardCharsets.UTF_8);

        assertThat(en)
            .contains("Department analytics")
            .contains("Period: 2026-09-01 - 2027-01-31")
            .contains("Compared with: 2026-03-31 - 2026-08-31");
        assertThat(en).contains("Projects in period;10;8;+2");
        assertThat(en).contains("Initial review, median h;4.5;6;-1.5");
        assertThat(ru).contains("Аналитика кафедры").contains("Период: 2026-09-01").contains("Проектов в периоде;10;8;+2");
        assertThat(ru).contains("Первичная проверка, медиана, ч;4,5;6;-1,5");
        assertThat(kk).contains("Кафедра аналитикасы").contains("Кезең:").contains("Кезеңдегі жобалар;10;8;+2");
        assertThat(kk).contains("Жетекші;Тағайындалған;Белсенді");
        // the mentor name that starts with '=' must not become a formula
        assertThat(en).contains("'=Evil Mentor;");
        assertThat(en).contains("Web");
        assertThat(kk).contains("Веб-санат");
    }

    @Test
    void allTimeDepartmentReportHasNoComparisonSection() {
        AdminMentorAnalyticsDTO data = new AdminMentorAnalyticsDTO(
            Instant.parse("2026-12-01T10:00:00Z"),
            3,
            null,
            List.of(),
            List.of(),
            null,
            null
        );
        String csv = new String(AnalyticsReportBuilders.department(data, AnalyticsPeriod.ALL_TIME, "en").toCsv(), StandardCharsets.UTF_8);
        assertThat(csv).contains("Period: All time").doesNotContain("Compared with").doesNotContain("Key metrics");
    }

    private static AdminMentorAnalyticsDTO department() {
        EvaluationCalibrationDTO calibration = new EvaluationCalibrationDTO(4, true, 80.0, 90.0, 80.0, 70.0, 75.0, 85.0);
        AdminMentorLoadDTO evil = new AdminMentorLoadDTO(
            1,
            "=Evil",
            "Mentor",
            5,
            2,
            1,
            2,
            0,
            1,
            new ReactionTimeDTO(2, 4.5, 5.0),
            new ReactionTimeDTO(0, null, null),
            calibration
        );
        PeriodComparisonDTO comparison = new PeriodComparisonDTO(
            new AnalyticsComparisonDtos.AnalyticsPeriodDTO(LocalDate.of(2026, 3, 31), LocalDate.of(2026, 8, 31)),
            List.of(
                AnalyticsComparisonDtos.metric("assignedProjects", 10L, 8L),
                AnalyticsComparisonDtos.metric("initialReviewMedianHours", 4.5, 6.0),
                AnalyticsComparisonDtos.metric("averageScore", (Double) null, 70.0)
            )
        );
        return new AdminMentorAnalyticsDTO(
            Instant.parse("2026-12-01T10:00:00Z"),
            3,
            80.0,
            List.of(evil),
            List.of(new AdminCategorySummaryDTO(1, "Веб-санат", "Веб", "Web", 3, 2, 1)),
            new AnalyticsComparisonDtos.AnalyticsPeriodDTO(LocalDate.of(2026, 9, 1), LocalDate.of(2027, 1, 31)),
            comparison
        );
    }

    // ---- PDF ---------------------------------------------------------------------------------------------------

    @Test
    void pdfEmbedsAFontAndKeepsKazakhRussianAndLatinText() throws IOException {
        AdminMentorAnalyticsDTO data = department();
        AnalyticsPeriod period = AnalyticsPeriod.of(LocalDate.of(2026, 9, 1), LocalDate.of(2027, 1, 31));
        byte[] pdf = AnalyticsPdfWriter.render(AnalyticsReportBuilders.department(data, period, "kk"), "kk");
        assertThat(new String(pdf, 0, 5, StandardCharsets.US_ASCII)).isEqualTo("%PDF-");
        try (PDDocument document = Loader.loadPDF(pdf)) {
            assertThat(document.getNumberOfPages()).isEqualTo(1);
            List<PDFont> fonts = new ArrayList<>();
            for (var name : document.getPage(0).getResources().getFontNames()) {
                fonts.add(document.getPage(0).getResources().getFont(name));
            }
            assertThat(fonts)
                .isNotEmpty()
                .allSatisfy(font -> assertThat(font.isEmbedded()).isTrue());
            String text = new PDFTextStripper().getText(document);
            assertThat(text).contains("Кафедра аналитикасы").contains("Веб-санат").contains("Жетекші");
        }
    }

    @Test
    void pdfRendersEveryKazakhSpecificLetterAndReplacesUnsupportedGlyphs() throws IOException {
        String kazakh = "ӘҒҚҢӨҰҮҺІәғқңөұүһі";
        AnalyticsReport report = new AnalyticsReport(
            "Қазақша " + kazakh,
            List.of("Привет, мир " + kazakh),
            List.of(new AnalyticsReport.Table("H", List.of("a", "b"), List.of(List.of(kazakh, "ok 😀 end"))))
        );
        try (PDDocument document = Loader.loadPDF(AnalyticsPdfWriter.render(report, "kk"))) {
            String text = new PDFTextStripper().getText(document);
            assertThat(text)
                .contains("Қазақша " + kazakh)
                .contains("Привет, мир")
                .contains("ok ? end");
            assertThat(text.replaceAll("\\s", "")).contains(kazakh);
        }
    }

    @Test
    void longTablesPaginateWithRepeatedHeadersAndPageNumbers() throws IOException {
        List<List<String>> rows = new ArrayList<>();
        for (int i = 0; i < 120; i++) {
            rows.add(List.of("Ұзын атау " + i + " ".repeat(1) + "x".repeat(i % 7 == 0 ? 150 : 5), String.valueOf(i)));
        }
        AnalyticsReport report = new AnalyticsReport(
            "Title",
            List.of("m"),
            List.of(new AnalyticsReport.Table("Rows", List.of("Name", "Value"), rows))
        );
        byte[] pdf = AnalyticsPdfWriter.render(report, "en");
        try (PDDocument document = Loader.loadPDF(new ByteArrayInputStream(pdf).readAllBytes())) {
            assertThat(document.getNumberOfPages()).isGreaterThan(2);
            String text = new PDFTextStripper().getText(document);
            assertThat(text).contains("Page 1 / " + document.getNumberOfPages());
            assertThat(text.split("Name", -1).length - 1).isEqualTo(document.getNumberOfPages());
        }
    }
}
