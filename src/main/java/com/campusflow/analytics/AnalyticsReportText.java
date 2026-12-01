package com.campusflow.analytics;

import com.campusflow.analytics.AnalyticsComparisonDtos.MetricComparisonDTO;
import com.campusflow.analytics.AnalyticsComparisonDtos.PeriodComparisonDTO;
import com.campusflow.shared.DeadlinePolicy;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Localised (kk/ru/en) captions and number formatting for analytics exports. Values are {en, ru, kk}. */
final class AnalyticsReportText {

    private static final Map<String, String[]> TEXT = Map.ofEntries(
        Map.entry("period", new String[] { "Period", "Период", "Кезең" }),
        Map.entry("allTime", new String[] { "All time", "Всё время", "Барлық уақыт" }),
        Map.entry("generated", new String[] { "Generated", "Сформировано", "Құрылған уақыты" }),
        Map.entry("comparedWith", new String[] { "Compared with", "Сравнение с", "Салыстыру" }),
        Map.entry("summary", new String[] { "Key metrics", "Ключевые показатели", "Негізгі көрсеткіштер" }),
        Map.entry("metric", new String[] { "Metric", "Показатель", "Көрсеткіш" }),
        Map.entry("current", new String[] { "Selected period", "Выбранный период", "Таңдалған кезең" }),
        Map.entry("previous", new String[] { "Previous period", "Предыдущий период", "Алдыңғы кезең" }),
        Map.entry("change", new String[] { "Change", "Изменение", "Өзгеріс" }),
        Map.entry("noData", new String[] { "—", "—", "—" }),
        Map.entry("page", new String[] { "Page", "Страница", "Бет" }),
        // department
        Map.entry("deptTitle", new String[] { "Department analytics", "Аналитика кафедры", "Кафедра аналитикасы" }),
        Map.entry("deptAverage", new String[] { "Department average score", "Средний балл по кафедре", "Кафедра бойынша орташа балл" }),
        Map.entry("mentorWorkload", new String[] { "Mentor workload", "Нагрузка наставников", "Жетекшілердің жүктемесі" }),
        Map.entry("mentorReaction", new String[] {
            "Review speed and evaluations",
            "Скорость проверки и оценки",
            "Тексеру жылдамдығы және бағалар",
        }),
        Map.entry("mentorRubric", new String[] { "Rubric averages, %", "Средние по рубрике, %", "Рубрика бойынша орташа, %" }),
        Map.entry("categories", new String[] { "Projects by category", "Проекты по категориям", "Санаттар бойынша жобалар" }),
        Map.entry("mentor", new String[] { "Mentor", "Наставник", "Жетекші" }),
        Map.entry("assigned", new String[] { "Assigned", "Назначено", "Тағайындалған" }),
        Map.entry("active", new String[] { "Active", "Активные", "Белсенді" }),
        Map.entry("pendingReview", new String[] { "Awaiting review", "На проверке", "Тексеруде" }),
        Map.entry("completed", new String[] { "Completed", "Завершено", "Аяқталған" }),
        Map.entry("overdue", new String[] { "Overdue", "Просрочено", "Мерзімі өткен" }),
        Map.entry("problems", new String[] { "Problems", "Проблемные", "Мәселелі" }),
        Map.entry("initialMedian", new String[] {
            "Initial review, median h",
            "Первичная проверка, медиана, ч",
            "Бастапқы тексеру, медиана, сағ",
        }),
        Map.entry("initialMean", new String[] {
            "Initial review, mean h",
            "Первичная проверка, среднее, ч",
            "Бастапқы тексеру, орташа, сағ",
        }),
        Map.entry("initialCount", new String[] { "Initial reviews", "Первичных проверок", "Бастапқы тексеру саны" }),
        Map.entry("finalMedian", new String[] {
            "Final review, median h",
            "Итоговая проверка, медиана, ч",
            "Қорытынды тексеру, медиана, сағ",
        }),
        Map.entry("finalMean", new String[] { "Final review, mean h", "Итоговая проверка, среднее, ч", "Қорытынды тексеру, орташа, сағ" }),
        Map.entry("finalCount", new String[] { "Final reviews", "Итоговых проверок", "Қорытынды тексеру саны" }),
        Map.entry("evaluated", new String[] { "Evaluated", "Оценено", "Бағаланған" }),
        Map.entry("averageScore", new String[] { "Average score", "Средний балл", "Орташа балл" }),
        Map.entry("idea", new String[] { "Idea", "Идея", "Идея" }),
        Map.entry("implementation", new String[] { "Implementation", "Реализация", "Іске асыру" }),
        Map.entry("taskScore", new String[] { "Tasks", "Задачи", "Тапсырмалар" }),
        Map.entry("technical", new String[] { "Technical", "Техническая часть", "Техникалық бөлім" }),
        Map.entry("presentation", new String[] { "Presentation", "Презентация", "Презентация" }),
        Map.entry("category", new String[] { "Category", "Категория", "Санат" }),
        Map.entry("submitted", new String[] { "Submitted", "Подано", "Тапсырылған" }),
        Map.entry("inProgress", new String[] { "In progress", "В работе", "Орындалуда" }),
        // department metric keys
        Map.entry("assignedProjects", new String[] { "Projects in period", "Проектов в периоде", "Кезеңдегі жобалар" }),
        Map.entry("completedProjects", new String[] { "Projects completed", "Завершено проектов", "Аяқталған жобалар" }),
        Map.entry("initialReviewMedianHours", new String[] {
            "Initial review, median h",
            "Первичная проверка, медиана, ч",
            "Бастапқы тексеру, медиана, сағ",
        }),
        Map.entry("finalReviewMedianHours", new String[] {
            "Final review, median h",
            "Итоговая проверка, медиана, ч",
            "Қорытынды тексеру, медиана, сағ",
        }),
        Map.entry("evaluatedCount", new String[] { "Evaluations", "Оценок выставлено", "Қойылған бағалар" }),
        // mentor
        Map.entry("mentorTitle", new String[] { "Mentor analytics", "Аналитика наставника", "Жетекші аналитикасы" }),
        Map.entry("totalProjects", new String[] { "Total projects", "Всего проектов", "Барлық жобалар" }),
        Map.entry("activeProjects", new String[] { "Active projects", "Активные проекты", "Белсенді жобалар" }),
        Map.entry("atRiskProjects", new String[] { "At-risk projects", "Проекты в риске", "Тәуекелдегі жобалар" }),
        Map.entry("overdueProjects", new String[] { "Overdue projects", "Просроченные проекты", "Мерзімі өткен жобалар" }),
        Map.entry("inactiveTeams", new String[] { "Inactive teams", "Неактивные команды", "Белсенді емес командалар" }),
        Map.entry("reviewBottlenecks", new String[] { "Review bottlenecks", "Задержки проверки", "Тексеру кідірісі" }),
        Map.entry("problemProjects", new String[] { "Problem projects", "Проблемные проекты", "Мәселелі жобалар" }),
        Map.entry("initialRejectionRate", new String[] {
            "Initial rejection rate, %",
            "Отклонено при первичной проверке, %",
            "Бастапқы тексеруде қабылданбаған, %",
        }),
        Map.entry("reviewReturnRate", new String[] {
            "Returned from final review, %",
            "Возвращено с итоговой проверки, %",
            "Қорытынды тексеруден қайтарылған, %",
        }),
        Map.entry("medianReviewWaitHours", new String[] {
            "Final review wait, median h",
            "Ожидание итоговой проверки, медиана, ч",
            "Қорытынды тексеруді күту, медиана, сағ",
        }),
        Map.entry("tasksCreated", new String[] { "Tasks created", "Создано задач", "Құрылған тапсырмалар" }),
        Map.entry("tasksDone", new String[] { "Tasks done", "Выполнено задач", "Орындалған тапсырмалар" }),
        Map.entry("milestonesCompleted", new String[] { "Milestones completed", "Завершено этапов", "Аяқталған кезеңдер" }),
        Map.entry("averageTotalScore", new String[] { "Average total score", "Средний итоговый балл", "Орташа қорытынды балл" }),
        Map.entry("medianTotalScore", new String[] { "Median total score", "Медианный итоговый балл", "Қорытынды баллдың медианасы" }),
        Map.entry("funnel", new String[] { "Project funnel", "Воронка проектов", "Жобалар воронкасы" }),
        Map.entry("status", new String[] { "Status", "Статус", "Күйі" }),
        Map.entry("count", new String[] { "Count", "Количество", "Саны" }),
        Map.entry("DRAFT", new String[] { "Draft", "Черновик", "Жоба нұсқасы" }),
        Map.entry("SUBMITTED", new String[] { "Submitted", "Подан", "Тапсырылған" }),
        Map.entry("APPROVED", new String[] { "Approved", "Одобрен", "Мақұлданған" }),
        Map.entry("REJECTED", new String[] { "Rejected", "Отклонён", "Қабылданбаған" }),
        Map.entry("IN_PROGRESS", new String[] { "In progress", "В работе", "Орындалуда" }),
        Map.entry("REVIEW", new String[] { "In review", "На проверке", "Тексеруде" }),
        Map.entry("COMPLETED", new String[] { "Completed", "Завершён", "Аяқталған" }),
        Map.entry("velocity", new String[] { "Weekly velocity", "Недельный темп", "Апталық қарқын" }),
        Map.entry("weekStart", new String[] { "Week starting", "Неделя с", "Апта басталуы" }),
        Map.entry("milestones", new String[] { "Milestones completed", "Этапов завершено", "Аяқталған кезеңдер" }),
        Map.entry("rubric", new String[] { "Rubric", "Рубрика", "Рубрика" }),
        Map.entry("criterion", new String[] { "Criterion", "Критерий", "Критерий" }),
        Map.entry("maxPoints", new String[] { "Max", "Максимум", "Максимум" }),
        Map.entry("avgPercent", new String[] { "Average, %", "Среднее, %", "Орташа, %" }),
        Map.entry("minScore", new String[] { "Lowest", "Минимум", "Ең төмен" }),
        Map.entry("maxScore", new String[] { "Highest", "Максимум факт.", "Ең жоғары" }),
        Map.entry("scoreBuckets", new String[] { "Score distribution", "Распределение баллов", "Баллдардың таралуы" }),
        Map.entry("range", new String[] { "Range", "Диапазон", "Аралық" })
    );

    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(DeadlinePolicy.ALMATY);

    private AnalyticsReportText() {}

    static String text(String lang, String key) {
        String[] values = TEXT.get(key);
        if (values == null) {
            return key;
        }
        return switch (lang) {
            case "ru" -> values[1];
            case "kk" -> values[2];
            default -> values[0];
        };
    }

    static String stamp(Instant instant) {
        return STAMP.format(instant);
    }

    static String periodLine(String lang, AnalyticsPeriod period) {
        return text(lang, "period") + ": " + (period.isAll() ? text(lang, "allTime") : period.from() + " - " + period.to());
    }

    /** One decimal for averages; '.' for English and ',' for Russian and Kazakh sheets. Null is a dash. */
    static String number(String lang, Double value) {
        if (value == null) {
            return text(lang, "noData");
        }
        double rounded = Math.round(value * 100d) / 100d;
        String formatted = rounded == Math.rint(rounded) ? String.valueOf((long) rounded) : String.format(Locale.ROOT, "%s", rounded);
        return "en".equals(lang) ? formatted : formatted.replace('.', ',');
    }

    static String number(String lang, long value) {
        return String.valueOf(value);
    }

    static String signed(String lang, Double delta) {
        if (delta == null) {
            return text(lang, "noData");
        }
        String formatted = number(lang, delta);
        return delta > 0 ? "+" + formatted : formatted;
    }

    /** Table of the key metrics against the preceding period; absent for all time. */
    static AnalyticsReport.Table comparisonTable(String lang, PeriodComparisonDTO comparison) {
        List<List<String>> rows = new ArrayList<>();
        for (MetricComparisonDTO metric : comparison.metrics()) {
            rows.add(
                List.of(
                    text(lang, metric.key()),
                    number(lang, metric.current()),
                    number(lang, metric.previous()),
                    signed(lang, metric.delta())
                )
            );
        }
        return new AnalyticsReport.Table(
            text(lang, "summary"),
            List.of(text(lang, "metric"), text(lang, "current"), text(lang, "previous"), text(lang, "change")),
            rows
        );
    }

    static String comparedWithLine(String lang, PeriodComparisonDTO comparison) {
        return text(lang, "comparedWith") + ": " + comparison.previousPeriod().from() + " - " + comparison.previousPeriod().to();
    }
}
