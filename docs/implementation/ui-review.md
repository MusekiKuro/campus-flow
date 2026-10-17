# CampusFlow — UI QA, 17 октября 2026

Отчёт CF16-Q. Общая функциональная приёмка интерфейса опирается на [M1 review](M1_REVIEW_ACCEPTANCE_2026-10-14.md), последующие lifecycle/dashboard/notification проверки M2 и [итоговый отчёт](verification-report.md). Предыдущие browser/Orca checks сохранены; последний P2 размеров основных touch-целей исправлен и адресно проверен на новом jar08829fb7. [Итоговое независимое review](../../target/mvp/m2-final-review-17/touch-followup-01/acceptance-review.md) подтвердило закрытие P2 в измеренном scope.

## Покрытие

Исходная браузерная матрица содержит 177 route samples и 179 screenshots: public/account, student, mentor, ADMIN, семь разделов проекта и уведомления. Проверены репрезентативные ширины 320/360/768/1440 и локали kk/ru/en. Это конечная выборка реальных состояний приложения, а не каждый возможный размер экрана и набор данных.

Keyboard-проверка зафиксировала порядок переходов, видимый focus outline и переключение разделов проекта через native select на телефоне. DOM-проверки не обнаружили в выборке безымянных интерактивных элементов, inputs без label или invalid fields без связи с описанием ошибки. Проверено 374 пары text/surface; минимальный измеренный контраст 8.79:1. Touch targets измерены, включая основные действия; компактные вторичные ссылки в отчёте выделены отдельно. Эти измерения не являются полной WCAG-сертификацией.

Actual Chromium zoom проверяется через `chrome.tabs.setZoom/getZoom`: при outerWidth 1440 значение zoom2 даёт innerWidth720 и DPR2. Для визуального доказательства используется CDP viewport capture 1440×913. Первые Playwright full-page изображения были обрезаны до 720px и не считаются доказательством reflow; они сохранены для диагностики.

Root визуально прочитал конечную языковую выборку: RU mentor overview, EN registration/validation при360px, KK admin users, а также плотные KK project/task screens. Фиксированные подписи, даты, перенос длинных строк и глифы проверялись по реальным PNG. Пользовательские названия и синтетические имена аккаунтов не переводятся. Это ручное чтение конкретных экранов, не сертификация перевода носителем языка.

## Найденные дефекты и исправления

| Дефект                                                                   | Исправление и проверка                                                                                                                                                                                                                                                                |
| ------------------------------------------------------------------------ | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| Длинный заголовок проекта сжимал действие редактирования до столбца букв | Для действия сохранена собственная ширина. Source review пройден; final project13 browser-проверка прошла при четырёх ширинах.                                                                                                                                                        |
| Переключатель доски/списка задач дробил подписи                          | Первое исправление покрывало телефоны, повторный QA обнаружил оставшийся случай при768px. CSS уточнён для всех ширин: controls не сжимаются, header переносит их целиком. Sass/Prettier и независимое review прошли; final browser подтвердил читаемые controls при 320/360/768/1440. |
| Task deadlines/history показывали `M10/M11` в казахской локали Chromium  | Используются общие числовые форматтеры для kk с разделением LocalDate и timestamp. Две новые регрессии, общий UI gate507 и независимое review пройдены.                                                                                                                               |

Дополнительная keyboard-проверка выявила два дефекта. Skip link с `href="#cf-main"` разрешался через `<base href="/">` в корень и уводил с формы. Исправление сохраняет pathname/query и переводит фокус в main; две регрессии и независимое review пройдены. Окна удаления задачи и закрытия команды не управляли фокусом. Теперь начальный фокус на Cancel, Tab/Shift+Tab удерживаются внутри, Escape/Cancel возвращают фокус инициатору, pending защищён. Review дополнительно выявило stale trap после отказа удаления: исправлены 409/401/403/unknown и смена identity/detail. Шесть новых регрессий прошли; общий итоговый UI gate — 517 тестов / 59 файлов, lint/typecheck PASS. Final browser подтвердил оба диалога и обе public skip routes без выполнения удаления/закрытия.

Неправильный offscreen synthetic tap и sessionStorage-only смена локали в одном позднем harness не считаются дефектами приложения. При входе язык профиля имеет приоритет; финальная матрица использует настоящий language picker для собственного QA-аккаунта с восстановлением исходного значения. Неуспешные попытки и ошибочные RU/EN captures сохранены и не переименованы в PASS.

## Локальные доказательства

- `target/mvp/m2-cf16-q-16/qa-baseline.md` и `attempt04/responsive-qa-evidence.json` — исходная матрица, ошибки и границы выборки.
- `target/mvp/m2-cf16-q-16/root-manual-language-sample.json` — три дополнительно прочитанных root языковых screenshot hashes.
- `target/mvp/m2-cf16-q-16/attempt10/baseline-report.md` — подтверждённый tablet case и сохранённые harness failures.
- `target/mvp/m2-cf16-q-16/attempt10/source-fix-manifest.json` — точная CSS-дельта и provisional checks; она не заменяет новый artifact test.
- `target/mvp/m2-q-review-16/` — независимое source review.

На предыдущем принятом jar `999b44ff…` завершены 28 affected cases, две actual200% CDP captures, touch-навигация и focus двух диалогов. Public `/login` и `/account/register` сохраняют path/query при Enter на skip link; main получает фокус, следующий Tab входит в форму. Reduced-motion preference применяется; это отдельная DOM/keyboard проверка, не AT.

Attempt01 сохранён с общим FAILED: touch harness читал заголовок до загрузки данных и пытался читать список после ухода с него. Его 28 cases/zoom/skip/task-modal результаты не потеряны и не переименованы. Узкий attempt02 исправил только timing/snapshot harness и прошёл touch+ADMIN modal. Для ADMIN потребовалась одна новая пустая QA-команда (ID11), созданная одним POST после GET проверки имени; подтверждение закрытия не нажималось. После каждого контекста язык собственного QA-аккаунта восстановлен, все browser contexts закрыты. [Composite evidence](../../target/mvp/m2-cf16-q-17/root-composite-verification.json) связывает две попытки.

Root дополнительно просмотрел final KK tablet task board, 320px long-title project и actual200% task viewport: controls читаемы, казахские глифы присутствуют, горизонтального overflow нет. Пользовательские длинные данные остаются исходными.

Три старых console404 в zoom-контексте не имели URL. Отдельная GET-only диагностика воспроизвела четыре отсутствующих PWA icon URL из legacy manifest; основные HTML/JS/CSS200. Это отдельное ограничение установочной metadata, не отказ основной навигации; связь каждого старого console event с этими URL не утверждается. Raw diagnosis: `target/mvp/m2-cf16-q-17/attempt03/manifest-diagnostic-evidence.json`.

Actual Orca app-content check на предыдущем принятом jar (public-разметка после CSS follow-up не менялась) выполнен в изолированном Xvfb/D-Bus с private Speech Dispatcher, настоящим eSpeak-NG и ALSA-null. Native XTest дал реальные AT-SPI focus events, после которых Orca отправил названия полей и кнопок, роли и связанную подсказку пароля. В журнале 43 речевых запроса; среди них «Электронная почта», «Пароль», «Показать пароль», «Войти», «Создать аккаунт». Обе public формы фактически были ru: document lang и выбранный язык проверены, query `locale=kk` не принимается за доказательство смены языка. Только GET, без входа, заполнения паролей и отправки форм.

Это ограниченная проверка names/roles/hints через настоящий диктор. Headings/native skip этим AT-прогоном не подтверждены; keyboard skip уже прошёл отдельные проверки. Human listening, audio waveform и завершение синтеза каждой фразы не проверялись. Поэтому результат не является оценкой разборчивости речи или полной доступности всех экранов.

Raw `attempt03-native-x11/result.json` оставлен `INCOMPLETE_OR_UNVERIFIED`: harness прочитал speech log до его копирования при cleanup. Отдельная read-only обработка исходных логов установила реальные utterances без повторения app-check. [Доказательство](../../target/mvp/m2-final-review-17/orca-final-qa/attempt03-native-x11/postprocessed-evidence.json) и [независимое извлечение root](../../target/mvp/m2-resume-17/root-orca-raw-check.json). Предыдущие startup/testing-module, Wayland/Xvfb и CDP/native-focus отказы сохранены; DOM labels не подменяют реальную работу диктора.

## Touch follow-up новой сборки

[Исходный P2](../../target/mvp/m2-final-review-17/final-acceptance-review.md) касался основных Find team/Open project, mentor queues/status и discussion actions24–42px. В трёх SCSS добавлен минимум44px, JSX/ARIA/типографика/цвета не менялись. Source review и новый UI gate517/59, lint/typecheck пройдены. Source commit `b0b3174`; jar `08829fb7589d47132bb93a76a695c94e70857f209c177a450c588592a74cc0d0`.

[Root browser acceptance](../../target/mvp/m2-touch-fix-17/root-browser-acceptance.json) подтверждает 48 случаев kk/ru/en ×320/360/768/1440 на четырёх экранах и 240 адресных замеров без ограничения smallTargets: минимум47.3×44px, без выхода текста за измеряемые controls, наложения и горизонтального overflow. Проверены16 enabled controls с видимым keyboard focus. Discussion submit controls пустых форм disabled: их размеры подтверждены, focus не заявляется.

Четыре actual200% проверки подтверждают zoom2/innerWidth720; исправленные CDP viewport PNG1440×913 сохранены в attempt04. Root прочитал два320px и два200% снимка. Все11 matrix/zoom contexts закрыты,11/11 исходных локалей восстановлены; API errors и заблокированных бизнес-запросов0, комментарии/feedback/problem actions не отправлялись.

Raw attempt01 остановился до HTTP из-за устаревшего ready-proof; заменён только guard на актуальное root-доказательство. Attempt02 успешно измерил48cases/240targets, но оставлен overallFAIL из-за12console.error без URL. Его cropped zoom PNG не принимаются как reflow proof. Attempt03 отдельно проверил три обычных route без ошибок console/HTTP. Attempt04 выполнил только corrected CDP zoom и зафиксировал12GET404 точного `/assets/content/images/jhipster_family_member_3_head-192.png` в persistent Chromium contexts. Это уже известный P3 PWA metadata scope; связь каждого события02 с этим URL не утверждается. OverallFAIL raw04 сохранён, геометрия и reflow приняты отдельно. Чистая console всех режимов не заявляется.

[Composite report](../../target/mvp/m2-touch-fix-17/composite-qa-report.md) и `final-qa-manifest.json` рядом сохраняют provenance каждого результата. Backend/Orca не повторялись для этой CSS-дельты: их код и public semantics не изменились.
