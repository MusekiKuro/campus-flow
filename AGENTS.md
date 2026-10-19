# CampusFlow — вход для новой сессии

Рабочая папка: `/home/museki/Документы/CampusFlow`. Состояние обновлено: 19.10.2026, Asia/Almaty.

## Сначала прочитать

1. [PROJECT_STATE.md](PROJECT_STATE.md) — актуальный прогресс, доказательства, ограничения и точный следующий шаг.
2. [TASKS.md](TASKS.md) — единственная очередь и владельцы; `ready` не отменяет зависимости.
3. [План реализации](docs/superpowers/plans/2026-10-08-campusflow-implementation.md).
4. [Спецификация](docs/planning/CAMPUSFLOW_DESIGN.md), [модель и права](docs/planning/DOMAIN_AND_ACCESS.md), [UI/UX](docs/planning/UI_UX_DESIGN.md).
5. Отчёты и review текущей задачи по ссылкам из состояния. Историческая концепция и старые review не заменяют актуальные принятые решения.

## Границы работы

- AI1, 19.10: исходники чат-помощника Inception Mercury2.5 реализованы; финальная live-приёмка заблокирована HTTP429 «free tier is at capacity». Все субагенты этого поручения **gpt-6-luna/high**. Ветка `codex/campusflow-ai-assistant`, baseline86e29d4; [отчёт](docs/implementation/AI_ASSISTANT_V1_REPORT.md), spec `docs/planning/AI_ASSISTANT_V1.md`, plan `docs/superpowers/plans/2026-10-18-campusflow-ai-assistant.md`. Root owns common docs/Git/API contract/runtime. Ключ только server-side, не выводить и не включать в Git/image/UI. Основной runtime остаётся RD1; изолированный AI1 QA сохранён. Oracle Frankfurt пока аккаунт без VM/SSH. Точный следующий шаг и результаты candidate03 — PROJECT_STATE/TASKS; final E2E5/5 и свежие PNG проверены, но cached replay не подтверждает доступность Inception.

- Поручение17.10 RD1 завершено: первый выбранный дизайн + сворачивание меню, 547 UI tests, 278 browser cases, actual200%, final Docker E2E5/5 и независимое source review PASS. Локальный адрес `http://127.0.0.1:42583`, текущий app image `a3d5c8bc353f`; данные сохранены. Пользователь выбрал **gpt-6-sol/high для всех субагентов этого поручения**, включая review/fixes. Ветка `codex/campusflow-redesign-v1`; [отчёт](docs/implementation/REDESIGN_V1_REPORT.md), [спецификация](docs/planning/REDESIGN_V1.md), [план](docs/superpowers/plans/2026-10-17-campusflow-redesign-v1.md). Новых ready-задач нет; владельцы и точный следующий шаг — TASKS.md/PROJECT_STATE.md. Прежние Luna/xhigh и defer-review ниже относятся только к завершённому MVP.

- Исторический baseline MVP до RD1: CF-01…17 завершены, независимый final review PASS. Source b0b3174/27 коммитов; backend379, UI517/59, fresh touch48cases/240targets/4CDPzoom и E2E5/5 приняты. Jar08829fb7, прежний Compose image1b446fa4; данные сохранены. CF18 blocked до внешнего выбора/доступов, PWA metadata proposed. Не повторять принятые этапы без новой причины.

- Разработка CF-01…17 разрешена 08.10.2026; B1–B7/C1–C6/D1–D6 повторно не согласовывать. MVP — 18.10.2026, полный объём, бюджет 0 ₸, показ локальный. CF-18 только при реальных доступах/полномочиях и бесплатных ресурсах.
- Пользователь возобновил работу13.10: ускорить MVP, разбить задачи на небольшие части, использовать максимум доступных субагентов. Пауза12.10 снята; актуальный запуск в PROJECT_STATE.md и детализация в TASKS.md.
- Координатор новой сессии после принятия передачи становится единственным редактором PROJECT_STATE.md/TASKS.md/общего плана. Другие сессии меняют только свои области и отчёты. Перечитывать документы перед записью; не перезаписывать чужие правки.
- Код CF-01…17 и итоговая документация сохранены в Git; посторонний output/presentations исключён из коммитов. Исторический HEAD до серии коммитов не является baseline CF-03/04/14/15. Не делать reset/clean/stash/массовый checkout/add; пользоваться task manifests и patch. Старых агентов не возобновлять поверх владельцев независимых сессий. Давняя запись владельца не означает освобождение области.
- Дополнение к личным правилам 13.10: при новом пользовательском поручении на запуск субагентов без указанной модели/режима сначала спросить «Качество или скорость?» и дождаться ответа. Качество — Sol/high, скорость — Luna/high. Выбор одного поручения распространяется на его доработки/review, но не автоматически на новое. Для spawn использовать fork_turns="none"; фиксированную роль только при совпадении модели/уровня, иначе agent_type="default" с явными model/reasoning_effort и ролью в задании.
- Прямое указание для текущего MVP-поручения 13.10: ВСЕ субагенты gpt-6-luna/xhigh. Это заменяет прежние таблицы и Sol/high. Использовать explicit model/reasoning_effort с fork_turns="none"; роли с другой фиксированной моделью не применять. Лимит текущего инструмента:3 субагента+root. Прежние Sol-исполнители остановлены; передача их файлов новым Luna зафиксирована root после hash/ownership сверки.
- Прямое указание13.10: независимое review отложено до готовности MVP, затем выполнить full review. Это временно заменяет review-before-implementation-acceptance из прежних планов/skills. Сборки, meaningful tests и реальная функциональная проверка остаются; сохранённый PASS не подтверждает позднюю дельту. Не выдавать «review deferred» за PASS.
- Для UI применять frontend-design: белый/синий Swiss, #FFFFFF/#002FA7, полноценные kk/ru/en. Контракт OpenAPI и generated types имеют согласованного владельца.
- Пользовательские чаты, автоматизации и платные ресурсы самостоятельно не создавать. Не отправлять сообщения другим пользовательским чатам без прямого разрешения. Постоянную demo-БД не сбрасывать; временные стенды изолировать и очищать только свои.
