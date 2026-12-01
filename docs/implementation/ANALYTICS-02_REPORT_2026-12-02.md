# ANALYTICS-02: периоды и выгрузка аналитики

Дата: 02.12.2026. Ветка worktree `worktree-agent-ae666806c0d7f1d70`.

## Что сделано

1. **Срезы по периодам** для аналитики кафедры (`GET /api/admin/analytics/mentors`) и аналитики наставника (`/api/mentor/analytics/{overview,velocity,evaluations}`). Параметры `from`/`to` (ISO-дата, календарные дни Asia/Almaty), без них — «всё время», поведение прежнее (JSON не содержит `period`/`comparison`).
2. **Сравнение с предыдущим периодом** той же длины (заканчивается за день до `from`): блок `comparison { previousPeriod, metrics[{key,current,previous,delta}] }`; `delta` отсутствует, если с одной из сторон нет значения.
3. **Выгрузка кафедры**: `GET /api/admin/analytics/mentors.csv` и `.pdf` (`from`, `to`, `lang=kk|ru|en`). **Выгрузка наставника**: `GET /api/mentor/exports/analytics.csv`.
4. **UI**: переключатель периода (всё время / текущий учебный год / осенний / весенний семестр / произвольный диапазон с валидацией), полоса сравнения со стрелками и подписями для скринридера, кнопки CSV/PDF на `/admin/analytics`, кнопка «Аналитика CSV» и период на `/mentor/analytics`.

## Правила отнесения к периоду (контракт)

Период — включительный диапазон дат `[from, to]`; границы суток по Asia/Almaty (UTC+5): `[from 00:00, to+1 00:00)`.

| Показатель | Кому принадлежит периоду |
| --- | --- |
| Проект «в периоде» (назначено, воронка, радар рисков, категории) | плановый отрезок `[start_date, deadline]` пересекает период; для кафедры также проекты, завершённые внутри периода |
| «Завершено» (кафедра) | по дате события `COMPLETED` в истории (без периода — по текущему статусу, как раньше) |
| Активные / на проверке / просрочено / проблемные | текущее состояние проектов, входящих в период (снимок) |
| Время реакции наставника | по дате решения (`APPROVED/REJECTED` для первичной, `COMPLETED/RETURNED` для итоговой); пары «подача — решение» строятся по всей истории |
| Доли отказов/возвратов, медиана ожидания итоговой проверки (наставник) | по дате решения |
| Оценки (калибровка, рубрика, средний балл) | по дате создания оценки `cf_evaluation.created_at` |
| Задачи созданы / выполнены / этапы | по `created_at` задачи / переходу в `DONE` / `completed_at` этапа; недельные точки — все недели, пересекающие период, события считаются только внутри периода (параметр `weeks` при периоде игнорируется) |

Сравниваются ключевые метрики. Кафедра: `assignedProjects, completedProjects, initialReviewMedianHours, finalReviewMedianHours, evaluatedCount, averageScore`. Наставник: `totalProjects, atRiskProjects, overdueProjects, problemProjects` (текущее состояние проектов предыдущего периода), `initialRejectionRate, reviewReturnRate` (в %), `medianReviewWaitHours, tasksCreated, tasksDone, milestonesCompleted, evaluatedCount, averageTotalScore, medianTotalScore`. Цвет дельты в UI учитывает полярность (рост времени реакции, просрочек, отказов — «хуже»); направление передаёт стрелка ↑/↓/=, а не только цвет.

Валидация: обе границы или ни одной; `from <= to`; не более 5 лет (`to <= from + 5 лет - 1 день`); иначе 400 `analytics.invalidPeriod` (в том числе для экспортов и неразбираемой даты).

## Выгрузки

- CSV: UTF-8 BOM, разделитель `;`, CRLF, нейтрализация формул (`=`, `+`, `-`, `@`, TAB, CR → ведущий `'`; обычные числа вида `-5`, `+2.5`, `7%` не трогаются), локализованные заголовки kk/ru/en, десятичный разделитель: `.` для en, `,` для ru/kk. Файл — несколько блоков (шапка с периодом и сравнением, затем таблицы). **Отличие от формулировки задачи**: существующие CSV FEAT-05 используют `,`; здесь по требованию задачи `;`, существующие выгрузки не менялись.
- PDF: PDFBox, A4 landscape, шрифт DejaVu Sans (Regular и Bold) встроен подмножеством, пагинация с повтором шапки таблицы, нумерация страниц. Символы вне шрифта заменяются на `?`.
- Права: эндпоинты под `/api/admin/analytics/`, отдельной аннотации роли нет — действует правило префикса `/api/admin/**` в `SecurityConfiguration` и единая проверка `AdminMentorAnalyticsService.requireAccess(actor)` (её вызывают и JSON, и обе выгрузки через `AnalyticsExportService`). Для расширения доступа роли HEAD достаточно изменить `requireAccess` (и существующую аннотацию на `GET .../mentors`). CSV наставника — только MENTOR (как остальные `/api/mentor/**`).

## Новые зависимости и ресурсы

- `pom.xml`: `org.apache.pdfbox:pdfbox:3.0.8` (Apache-2.0; транзитивно `pdfbox-io`, `fontbox`, `commons-logging`), свойство `pdfbox.version`. Артефакт уже был в локальном `~/.m2`.
- `src/main/resources/fonts/DejaVuSans.ttf`, `DejaVuSans-Bold.ttf`, `DEJAVU-LICENSE.txt` (Bitstream Vera/DejaVu, свободная лицензия). Файлы получены из Maven Central, артефакт `net.sf.jasperreports:jasperreports-fonts:6.20.0` (скачан один раз, 2,4 МБ; в проект перенесены только три файла). Покрытие казахских букв Ә Ғ Қ Ң Ө Ұ Ү Һ І проверено тестом (извлечение текста из PDF).

## Файлы

Backend (`src/main/java/com/campusflow/analytics/`): новые `AnalyticsPeriod`, `AnalyticsComparisonDtos`, `AnalyticsReport` (модель и CSV), `AnalyticsReportText`, `AnalyticsReportBuilders`, `AnalyticsPdfWriter`, `AnalyticsExportService`; изменены `AdminMentorAnalyticsService`, `AdminAnalyticsDtos`, `AdminAnalyticsResource`, `MentorAnalyticsService`, `MentorRubricAnalyticsService`, `AnalyticsDtos`, `AnalyticsResource`. Тесты: `AnalyticsPeriodAndExportUnitTest` (13), `AnalyticsPeriodExportIT` (4).

Frontend (`modules/campusflow/`): новые `shared/analytics-period.ts`, `shared/period-controls.tsx/.scss`; изменены `admin/admin-analytics{,-api}.ts(x)`, `admin/admin.scss`, `mentor/mentor-analytics.tsx`, `mentor/mentor-api.ts`. Тесты: `shared/analytics-period.spec.ts`, `admin/admin-analytics-period.spec.tsx`, `admin/admin-analytics-api.spec.ts`, `mentor/mentor-analytics-period.spec.tsx`. Тексты периода лежат в `shared/analytics-period.ts` (kk/ru/en), `i18n/*/campusflow.json` не менялись. Контракт: `docs/api/campusflow.openapi.yaml` + `app/shared/api/campusflow.ts`.

## Проверки

- `./mvnw ... test-compile` — OK.
- Unit: `AnalyticsPeriodAndExportUnitTest, AdminMentorAnalyticsUnitTest, MentorAnalyticsUnitTest, RubricAndExportAnalyticsUnitTest` — 31/31 PASS. `TechnicalStructureTest` PASS. `checkstyle:check` PASS.
- UI: `vitest` на shared, admin/admin-analytics*, mentor, dashboard — PASS (включая прежние тесты); `npm run typecheck`, `eslint`, `prettier --check` — чисто. `npm run api:generate` и `api:check` — OK.
- **Не прогонено**: `AnalyticsPeriodExportIT` (Docker отсутствует; только компиляция), SQL с периодом проверяется только этим IT. Визуальная проверка в браузере и просмотр PDF глазами не делались (проверены встроенность шрифта и извлекаемый текст).

## Известные ограничения и места возможных конфликтов

- `AdminMentorAnalyticsService.mentors(...)` и `AdminAnalyticsResource` — пересекаются с HEAD-01 (проверка роли); `AnalyticsResource` — HEAD-01 добавлял `mentorId` в эти же три метода, `from/to` добавлены аддитивно, сигнатуры придётся склеить вручную; в `MentorAnalyticsService`/`MentorRubricAnalyticsService` HEAD-01 мог менять запросы по `mentor_id`.
- Метрики сравнения статусных счётчиков наставника описывают текущее состояние проектов предыдущего периода, а не исторический срез (исторических снимков статусов в модели нет).
- PDF только для кафедры (по заданию); CSV кафедры/наставника — несколько блоков в одном файле.
