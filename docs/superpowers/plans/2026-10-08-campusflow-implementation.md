# CampusFlow Implementation Plan

Текущий checkpoint17.10: CF01…17 завершены, итоговое независимое review PASS. Source b0b3174/27 коммитов, backend379/UI517, actualQ/Orca и свежий E2E5 приняты. Touch P2 закрыт после3SCSS/48cases/240targets/4CDPzoom; итоговая документация сохранена. [Состояние](../../../PROJECT_STATE.md) и [очередь](../../../TASKS.md) имеют приоритет над историческими незаполненными чекбоксами ниже. CF18 остаётся отдельным blocked этапом до выбора и доступов.

> **Актуальное поручение13.10:** работа возобновлена; все субагенты Luna/xhigh, мелкие независимые задачи/3worker slots. Независимое review после готовности MVP, functional checks сохраняются. Детализация и ownership в [TASKS.md](../../../TASKS.md), состояние в [PROJECT_STATE.md](../../../PROJECT_STATE.md); прежние pause/model/review-gate записи ниже исторические.

> **Пауза12.10:** пользователь остановил запуск. CF01…07 приняты, CF08/09 и workspace CF15 незавершены. Новые проверки/правки только после явного возобновления; точная передача в [PROJECT_STATE.md](../../../PROJECT_STATE.md).

> **Разрешение обновлено 08.10.2026:** пользователь утвердил план и разрешил начать разработку CF-01…17. Прежние ограничения «без кода» ниже относятся к этапу согласования и сняты этим отдельным разрешением. CF-18 условен при бюджете 0 ₸ и необходимых доступах. Актуальный статус — [PROJECT_STATE.md](../../../PROJECT_STATE.md).

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Реализовать полную CampusFlow с проверенными бизнес-правилами, интерфейсом трёх ролей на kk/ru/en и материалами защиты.

**Architecture:** Один JHipster-монолит: React/TypeScript обращается к Spring Boot через `/api`, данные хранятся в PostgreSQL. Генератор предоставляет инфраструктуру; собственные сервисы CampusFlow определяют доступ, переходы, историю, оценивание и доставку. Контроллеры принимают проверяемые DTO, сервисы владеют транзакциями, репозитории ограничивают выборки доступными данными.

**Tech Stack:** Java 21, Spring Boot 4, JUnit 6, JHipster React/TypeScript, PostgreSQL; плановые Maven Wrapper, Liquibase, MapStruct, Spring Security/JWT, OpenAPI, Testcontainers, React Testing Library, Playwright, Docker Compose.

**Spec:** [MAIN](../../planning/CAMPUSFLOW_DESIGN.md), [DOMAIN](../../planning/DOMAIN_AND_ACCESS.md), [UI](../../planning/UI_UX_DESIGN.md). Утверждённые B1–B7/C1–C6/D1–D6 имеют приоритет над исторической [концепцией](../../PROJECT_DOCUMENTATION.md) и [обзором инструментов](../../DEVELOPMENT_TOOLING_RESEARCH_2026-10-08.md).

План составлен08.10.2026; статус исполнения обновлён13.10.2026, Asia/Almaty. Разработка разрешена08.10; CF-01…07 завершены. Исторические ограничения этапа планирования не действуют. Подробные шаги ниже задают критерии и плановые команды; незаполненный чекбокс сам по себе не отменяет принятую задачу, а старый PASS не подтверждает поздние правки. Актуальная приёмка ведётся в [TASKS.md](../../../TASKS.md) и [PROJECT_STATE.md](../../../PROJECT_STATE.md).

## Реализация MVP — 14.10

CF-01…07 остаются принятыми. M1 backend/UI реализованы; общий backend gate 56 unit + 264 IT и UI gate 386 tests/typecheck прошли. F1 исправил два optional DTO-поля с отдельным RED/GREEN и новой сборкой; source/артефакт заморожены. Accepted collection, main HTTP и current-access notifications проверены на изолированном стенде. Сейчас завершается T2 browser journey; затем D1 и full independent review. Это не приёмка всех родительских CF и не сокращение M2. [Актуальные владельцы и доказательства](../../../TASKS.md) являются источником текущего статуса; нижележащие записи12/11Oct исторические.

## Возобновление12.10

Пользователь снял паузу и назначил для субагентов GPT-6 Sol/high, для мелких задач GPT-6 Luna/xhigh. Приняты CF-05 и CF-06/07: [приёмка CF-06/07](../../implementation/CF-06-CF-07-acceptance.md), независимые review, default verify56+208, реальный live74/105assertions/Ajv и cleanup PASS. ADMIN users/categories scoped принято, полный CF-16 ещё в работе. Следующая готовая по приоритету — CF-09 P1; CF-08 P2 остаётся в очереди. Владельцы и доказательства — в общей очереди/состоянии; принятые этапы не повторять без причины.

## Продолжение11.10

Координатор чата `01a12ad1-7959-73a0-b10c-f6e3ca0ede68` принял передачу по поручению пользователя. Ветка и manifests CF-04/15 сверены, drift0. Найдено и сохранено [первичное заключение reviewer T-R2/profile](../../implementation/CF-15-TR2-profile-review-evidence.md); повторять принятый аудит не требуется. Конечная CF-04↔CF-15 live-интеграция завершилась exit0 без mocks, source drift0 и очистка проверены. CF-04 принята (4/17 обязательных задач done); CF-05 назначена coder. Актуальные владельцы и критерии — в общей очереди и состоянии.

## Исторический прогресс исполнения на передачу

| Задачи             | Состояние11.10      | Остаток                                                                     |
| ------------------ | ------------------- | --------------------------------------------------------------------------- |
| CF-01…03           | done                | Приняты, доказательства в состоянии/отчётах                                 |
| CF-04              | review              | R1–R4 закрыты; конечная live-интеграция и приёмка                           |
| CF-14              | review              | Auth-интеграция принята; CF-12 notifications и оставшаяся UI QA             |
| CF-15              | in_progress         | Команды реализованы; финальный reviewer-документ/live и остальной workspace |
| CF-05…13, CF-16…17 | ready, не выполнены | Соблюдать зависимости и владение                                            |
| CF-18              | blocked, условный   | CF-17, бесплатные ресурсы/доступы/полномочия                                |

Полностью приняты3/17 обязательных задач; это не процент готовности продукта. Порядок продолжения и frozen manifests — в разделе передачи PROJECT_STATE.md. Последняя сессия обновляет документацию для новой сессии, а не запускает следующие feature-задачи.

## Global Constraints

- Название CampusFlow; полный функциональный объём, без сокращения до CRUD-демонстрации.
- Java 21, Spring Boot 4, JUnit 6; JHipster full-stack, React/TypeScript и PostgreSQL. JHipster 9.4.0 — фактическая основа; совместимость конкретной генерации подтверждена в CF-01, см. отчёт и фактическую карту ниже.
- STUDENT/MENTOR/ADMIN — глобальные роли; LEADER/MEMBER — TeamMember. Открытой команде нужен ровно один действующий лидер; закрытой — исторический лидер без активного членства.
- Доступ студента: действующий ProjectMember с действующим TeamMember либо текущий лидер открытой команды; несколько команд/проектов разрешены. Историческое участие не даёт доступа.
- Задача: TODO → IN_PROGRESS → REVIEW → DONE; DONE подтверждает только лидер, свою задачу также двумя отдельными действиями. История сохраняет фактического автора.
- Итоговая сдача: только лидер, Project IN_PROGRESS, ≥1 действующая задача, все задачи DONE, все созданные действующие этапы COMPLETED. Дополнительных условий нет.
- REVIEW фиксирует описание/состав и запрещает изменение задач/этапов/файлов. Текстовое обсуждение и самостоятельный feedback текущего наставника доступны. COMPLETED целиком только для чтения.
- «Принять и оценить»: только назначенный наставник, целые компоненты 15/30/20/20/15, обязательный отзыв; серверный итог и COMPLETED сохраняются одной транзакцией. Уведомления — после commit.
- Сессия 8 часов, без «Запомнить меня»; logout отзывает серверную сессию, блокировка немедленно прекращает доступ, текущая роль проверяется на сервере.
- Полноценные kk/ru/en; язык браузера с fallback kk до входа, предпочтение профиля после входа; пользовательские тексты не переводятся автоматически.
- События UTC; календарный дедлайн — конец дня Asia/Almaty. Файлы PDF/DOCX/PPTX/PNG/JPG/ZIP до 20 MiB включительно.
- Одно напоминание за 24 часа по in-app/email; дедупликация получатель–объект–срок, актуальные права. Production email требует провайдера с idempotency key и известным окном повторов.
- D1–D6: светлый Swiss, #FFFFFF/#002FA7, семь вкладок проекта, кабинеты всех ролей, ежедневные операции, мобильные, клавиатурные и ошибочные состояния.
- Удаление логическое, история сохраняется. COMPLETED не удаляется; закрытие команды сохраняет архив. Исправление оценки, аварийная замена лидера/назначений ADMIN и Task → Milestone в реализацию не входят.
- Минимум два осмысленных паттерна Strategy/Factory; минимум три связанные CRUD-сущности; объяснимая собственная логика, README, OpenAPI/Postman, тесты, демо 10–15 минут, ≥15 содержательных коммитов к midterm.
- Бюджет **0 ₸**; ориентир первого MVP-показа **18.10.2026, Asia/Almaty** («через 10 дней» от 08.10). Это первая веха полной версии, не сокращение scope и не подтверждённая дата midterm/final. Платные сервисы, покупка домена и автоматические расходы не допускаются.

## Review Focus

- Потеря участия между открытием страницы и запросом: закрытые проекты, файлы и старые уведомления не раскрываются — `AccessBoundaryIT.revokedMembershipHidesEveryProjection` (CF-02/11/12/13).
- Две вкладки одновременно передают лидерство/выходят/назначают задачи: один лидер и допустимый исполнитель сохраняются — `MembershipLifecycleIT.concurrentTransferAndAssignmentPreserveInvariants` (CF-08).
- Конкурентная сдача/правка и повтор принятия после потери ответа: REVIEW не получает позднюю запись материалов, оценка одна — `FinalReviewIT.submitSerializesWithAggregateWrites`, `concurrentAcceptCreatesOneEvaluation`, `final-review.pw.ts` (CF-09/11/16).
- Перенос срока, рестарт worker и неопределённый ответ email: старый срок не отправляется, новое письмо не создаётся повторно — `ReminderDeliveryIT.rescheduleAndUnknownOutcomePreserveDeduplication` (CF-12).
- Длинный текст, казахские глифы, смена языка и истёкшая сессия в форме на телефоне: ввод сохраняется для того же пользователя без показа чужому — `locale-and-errors.pw.ts` (CF-14/16).

---

## Плановые инженерные решения и карта файлов

Следующие решения выбираются для исполнения, **не выдаются за уже реализованные или отдельно утверждённые продуктовые правила**. Если фактический генератор требует иной путь, CF-01 обновляет карту и команды до делегирования следующих задач; требования спецификации не меняются.

Предлагаемые параметры самого плана: лимиты текста и отношения дат, защита последнего ADMIN/условия смены роли и удаления связанного пользователя, деактивация используемой категории, отмена PENDING-заявки, удаление файла загрузившим/ADMIN, поведение напоминания для нового срока менее 24 часов. Они рассматриваются вместе с этим планом перед кодом; это не дополнительные уже утверждённые B/C/D и не серия отдельных вопросов. Отдельное удаление команды лидером не вводится: Team delete/close — только ADMIN по B3 с сохранением архива.

| Область            | Решение и ответственность                                                                                                                                                                                                                                                                                                                                                                                                                                                         |
| ------------------ | --------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| Основа             | Maven-монолит, package `com.campusflow`, Liquibase как единственный механизм миграций. Сохранять проверенные генератором маршрутизацию, HTTP-клиент, i18n и UI-примитивы; второй CRUD framework/кеш не добавлять.                                                                                                                                                                                                                                                                 |
| Генерируемые файлы | Сущности в `src/main/java/com/campusflow/domain/`, репозитории в `repository/`, MapStruct в `service/mapper/`. Генерируемые REST CRUD для домена отключить/заменить, чтобы не оставалось обходных endpoints.                                                                                                                                                                                                                                                                      |
| Собственная логика | Пакеты `access`, `account`, `team`, `project`, `task`, `milestone`, `discussion`, `attachment`, `notification`, `dashboard`; в каждом сервис, DTO/команды и resource. Не создавать собственный универсальный framework.                                                                                                                                                                                                                                                           |
| Транзакции         | `@Version`/expectedVersion для конфликтов, 409 без потери ввода. Все изменения задач/этапов/метаданных файлов/состава и workflow блокируют Team, затем Project по возрастанию ID, затем дочернюю запись; перед commit повторно проверяют состояние/права. Submit получает те же блокировки: одной версии Project недостаточно. Содержимое файла загружается до короткой DB-транзакции, финализация метаданных повторно проверяет REVIEW и удаляет только новый orphan при отказе. |
| История            | Soft-delete (`deletedAt/deletedBy/reason`), неизменяемые TaskHistory/ProjectHistory и отдельный `SubmissionMemberSnapshot` при успешной сдаче. Снимок включает effectiveParticipants, исторического лидера и номер сдачи; активное членство хранится отдельно.                                                                                                                                                                                                                    |
| Сессия             | JWT содержит UUID `sid`, срок ровно 8 часов; `SessionRecord` хранит userId/expiresAt/revokedAt. Bearer-токен в `sessionStorage`, без refresh/remember-me; сервер читает текущие enabled/deleted/role и сессию на каждом защищённом запросе.                                                                                                                                                                                                                                       |
| Ошибки/ввод        | Стабильные коды, 400 для полей, 401 для сессии, 403 для запрещённого действия в видимом объекте, 404 для недоступного/удалённого объекта, 409 для конфликта. Только собственные DTO, allow-list полей; role/status/totalScore нельзя подменить CRUD-запросом.                                                                                                                                                                                                                     |
| Даты/валидация     | LocalDate для календарных сроков, Instant/Clock для событий. Конец дня представлен исключающей границей начала следующего дня Asia/Almaty. Плановые title/name 1–200, description/comment/feedback/reason 1–10000 после trim; сроки задач/этапов ≤ срока проекта, startDate ≤ deadline. Прошедший срок допустим и честно показывается как просроченный.                                                                                                                           |
| Доставка           | Сервис пишет факт `BusinessEvent` вместе с бизнес-транзакцией; worker читает только committed события и после commit создаёт Notification/Delivery. Отдельная таблица событий закрывает сбой процесса между commit и доставкой; это не отправка уведомления внутри транзакции оценки.                                                                                                                                                                                             |
| Клиент             | Модули в `src/main/webapp/app/modules/campusflow/`; API-типы в `src/main/webapp/app/shared/api/campusflow.ts` генерируются из проверенного OpenAPI. Черновики только в памяти и с userId: повторный вход тем же пользователем восстанавливает ввод, другим — очищает; защищённые данные/кеш очищаются при потере доступа.                                                                                                                                                         |
| Dev/production     | PostgreSQL, Mailpit, локальный файловый адаптер; fake idempotent email API для сбоев и повторов. Mailpit не доказывает production-idempotency. Постоянный S3 bucket и реальный email API — отдельная неразрешённая пока задача CF-18.                                                                                                                                                                                                                                             |

Контракты, которые CF-02 фиксирует до параллельной работы:

- `src/main/java/com/campusflow/access/Actor.java`: `Actor(long userId, GlobalRole role, UUID sessionId)`; ID доменных объектов — `long`, version — `long`, даты — LocalDate/Instant. GlobalRole находится в `domain/enumeration/GlobalRole.java`.
- `src/main/java/com/campusflow/access/ProjectAccessPolicy.java`: `requireRead(Actor, long projectId): Project`, `visibleProjects(Actor): Specification<Project>`, `effectiveParticipantIds(long projectId): Set<Long>`. Авторство и снимки не расширяют этот scope.
- `src/main/java/com/campusflow/access/ContentTarget.java`: `ContentTarget(long projectId, Long taskId)`; `ContentAccessPolicy.require(Actor, ContentTarget, ContentAction): Project` проверяет родство taskId и матрицу READ/UPLOAD_FILE/DELETE_FILE/CREATE_COMMENT/EDIT_COMMENT/MODERATE_COMMENT/CREATE_FEEDBACK; ContentAction — отдельный enum в `access/`. Авторство конкретной записи дополнительно проверяет feature-сервис.
- `src/main/java/com/campusflow/shared/ApiProblem.java`: status/code/parameters/fieldErrors/correlationId; `VersionedRequest` в том же пакете содержит expectedVersion. Конкретные запросы задач ниже содержат его значение, не произвольный JPA-объект.
- `src/main/java/com/campusflow/shared/DeadlinePolicy.java`: `endExclusive(LocalDate): Instant`, `reminderAt(LocalDate): Instant`, `isOverdue(LocalDate, Instant): boolean`; reminderAt на 24 часа раньше endExclusive.
- `src/main/java/com/campusflow/notification/DomainEvents.java`: `record(BusinessEvent): void`. Событие в `BusinessEvent.java` содержит UUID id, уникальный eventKey, eventType, objectId/projectId, occurredAt и минимальный типизированный payload; доставка не вызывается отсюда.
- DTO команд каждой задачи имеют allow-list из перечисленных в ней полей; ответы содержат version и безопасные данные. OpenAPI находится в `docs/api/campusflow.openapi.yaml`; все последующие изменения схемы проходят одного владельца контракта.
- Имена `*Draft`, `*Request`, `*DTO`, `*Filter` и feature-enum из Interfaces создаются в указанном feature-пакете, каждый в одноимённом `.java`; их поля/nullable/enum фиксируются в OpenAPI владельцем CF-02 совместно с задачей. `Page/Pageable/Specification`, LocalDate/Instant/UUID — библиотечные типы, не собственные абстракции.

### Фактическая карта основы после генерации CF-01 (08.10.2026)

JHipster 9.4.0 сгенерирован в корне рабочей папки: Maven/Java 21, Boot 4.1.1, Jupiter 6.0.3, React 19.3.0, TypeScript 6.0.3, Vite 8.3.0, Vitest 5.0.0. Приложению требуется Node >=24.21.0, хотя генератор допускает Node 22. 09.10.2026 фактическая совместимость подтверждена полным Maven verify на Java21/Jupiter6 с PostgreSQL18.6, клиентской сборкой, live JWT/OpenAPI и 41 Playwright-тестом; результаты — [CF-01](../../implementation/CF-01-report.md).

- Vitest наследует Vite root `src/main/webapp`; новые компонентные тесты размещаются в `app/modules/campusflow/__tests__/`. Плановые пути ниже уже выровнены, тесты не оставляются вне области обнаружения.
- Playwright использует `src/test/javascript/playwright/e2e` и `**/*.pw.ts`; CampusFlow E2E размещаются в его `campusflow/`, чтобы Vitest не исполнял E2E как unit.
- `npm run typecheck` проверяет приложение через `tsconfig.typecheck.json`; `test:ui`, `build:ui`, `test:e2e`, `lint` используют сгенерированные инструменты. Проверка типов будущих тестов добавляется их владельцем при CF-14…16, не предполагается автоматически по transpile-run Vitest.
- Текущие `api:generate`/`api:check` экспортируют/сверяют живой JSON `/v3/api-docs` в `docs/api/openapi.json`. CF-02 по-прежнему владеет каноническим `campusflow.openapi.yaml` и генерацией TS: при этой задаче команды доводятся до проверки согласованности canonical schema, runtime export и типов, без второго независимого контракта.

## Порядок исполнения и ответственность

Координатор/planner — **gpt-6-astra/max**, обычная разработка — **coder gpt-6-sol/high**, независимый reviewer кода — **gpt-6.1-sol/ultra**, мелкие однозначные правки — **helper gpt-6-luna/high**. Модель не заменяется молча. При spawn с override: fork_turns=none и краткое задание с файлами/границами/тестами; исправления возвращаются тому же coder.

Один назначенный coder владеет generated entities, миграциями, shared DTO и OpenAPI. Остальные меняют только выданные feature/UI-файлы; параллельная запись в общие файлы запрещена. Лимит четырёх слотов: coordinator + backend coder + UI coder + reviewer; reviewer подключается к готовым проверяемым изменениям. Сначала переиспользовать подходящую рабочую копию; нужную изоляцию выбирать на этапе исполнения, не создавать новые чаты/расписания.

Каждая задача проходит цикл **R**: reviewer читает актуальный diff, связанные требования и результаты → coordinator проверяет замечания → тот же coder исправляет подтверждённые проблемы → запускаются проверки итоговой версии → reviewer проверяет исправленные места → только затем осмысленный commit и отчёт coordinator. Ни старое ревью, ни старый PASS не подтверждают новые изменения. Недоступная проверка остаётся непроверенной; критические тесты нельзя молча пропускать. Координатор обновляет TASKS/PROJECT_STATE, исполнители их не переписывают.

Тесты проверяют наблюдаемое поведение и ограничения, а не повторяют алгоритм реализации. Сначала нужный тест и подтверждённый RED по ожидаемой причине, затем минимальная реализация и GREEN. В документе приведены имена/утверждения без тел тестов. Команды ниже плановые: CF-01 обязан закрепить рабочие Maven test/verify и npm scripts, которые действительно выполняют указанные suites.

| ID    | Зависимости                      | Проверяемый результат                                                       |
| ----- | -------------------------------- | --------------------------------------------------------------------------- |
| CF-01 | Разрешение на реализацию         | Проверенная генерация, фактические версии/пути, воспроизводимая сборка      |
| CF-02 | CF-01                            | Схема, безопасные контракты, единый доступ и границы транзакций             |
| CF-03 | CF-02                            | Вход/отзыв сессии, профиль, пользователи и категории                        |
| CF-04 | CF-03                            | Команды, минимальная карточка, заявки и приглашения                         |
| CF-05 | CF-04                            | Project CRUD/состав и первичное рассмотрение                                |
| CF-06 | CF-05                            | Task CRUD, обязательная проверка, история                                   |
| CF-07 | CF-05                            | Этапы, лидерские статусы, отдельная проверка наставником                    |
| CF-08 | CF-06, CF-07                     | Выход, передача лидерства, архив закрытой команды                           |
| CF-09 | CF-06, CF-07                     | Финальная сдача/возврат/атомарная оценка; midterm checkpoint после CF-01…09 |
| CF-10 | CF-09                            | Обсуждение, самостоятельный feedback, problemFlag                           |
| CF-11 | CF-09                            | Защищённые файлы обоих контекстов                                           |
| CF-12 | CF-10                            | Уведомления, напоминания и идемпотентный контракт email                     |
| CF-13 | CF-09, CF-10                     | Поиск, фильтры, прогресс и кабинеты                                         |
| CF-14 | CF-03; уведомления после CF-12   | Оболочка, вход, три языка, ошибки и уведомления                             |
| CF-15 | CF-11, CF-13, CF-14              | Студент/лидер и семь вкладок проекта                                        |
| CF-16 | CF-15                            | Наставник/ADMIN и полный сценарий трёх ролей                                |
| CF-17 | CF-12, CF-16                     | Локальная поставка, CI, документы и защита                                  |
| CF-18 | CF-17 + внешний выбор/полномочия | Условный публичный стенд и проверенный реальный провайдер                   |

Для UI различаются **начало работы по контракту** и **интеграционная приёмка**. Части одной задачи не объявляются done по component/mock-тесту.

| UI-задача | Можно начать                                                                      | Полная интеграционная приёмка                                                       |
| --------- | --------------------------------------------------------------------------------- | ----------------------------------------------------------------------------------- |
| CF-14     | CF-02: закреплённые account/error/notification DTO; auth-интеграция по мере CF-03 | CF-03 и CF-12; реальные login/logout/profile/уведомления                            |
| CF-15     | CF-02: закреплённые feature DTO + готовая оболочка CF-14                          | CF-04…13 и CF-14; реальные student/leader операции, включая CF-08 для полной версии |
| CF-16     | CF-02: закреплённые mentor/admin DTO + готовая оболочка CF-14                     | CF-03/05/07/09/10/13/15; реальные три роли, запись оценки и ADMIN-операции          |

Mock-ответы допустимы в автоматических component-тестах; демонстрационный UI получает реальные ответы. Изменение общего контракта согласует его единственный владелец, после чего обе стороны обновляют проверки.

## Две вехи и ориентир первых 10 дней

**M1 — показываемый MVP:** реальный локальный вертикальный сценарий STUDENT/MENTOR/ADMIN: вход и роли → команда/ProjectMember → подача/назначение/одобрение → задачи с обязательным REVIEW и историей → реальные этапы → финальная сдача/возврат/атомарная оценка. Базовая оболочка, семь вкладок и тексты сценария сразу на kk/ru/en. Это приоритет CF-01…07/09 и соответствующих частей CF-14…16; точные API-права и три условия сдачи не упрощаются.

В M1 приоритетно довести до законченного пути файлы, обсуждение, самостоятельный mentor feedback и in-app (CF-10…12/15); их нельзя показывать как работающие заглушками. Если после проверки основы они не укладываются, coordinator сохраняет точный недоделанный объём для M2 и честно ограничивает демонстрацию. Вкладка незавершённого модуля обозначается как недоступная в этой демонстрации, а не ложным «нет данных»; это временная граница MVP, не финальный UI. Начатая частично задача остаётся in_progress, пока все её критерии не выполнены.

**M2 — полная версия:** закончить CF-08 и оставшиеся сценарии всех CF-01…17: безопасные выходы/архив, все CRUD/admin-операции, полный поиск/кабинеты, все события/reminder/email-контракт, полный UI и ручная языковая QA, CI/документы/защита. CF-18 — отдельный внешний результат при совместимых бесплатных условиях и полномочиях. Ничего из B/C/D или исходного функционала не вычёркивается.

День 1 отсчитывается от **фактического разрешения начать код**, а не от сохранения плана. Цель 18 октября сохраняется как пожелание; при позднем старте или блокере генератора календарь пересчитывается по факту, готовность к этой дате заранее не обещается.

| День от разрешения | Приоритет и проверяемый результат                                                                                                           |
| ------------------ | ------------------------------------------------------------------------------------------------------------------------------------------- |
| 1                  | CF-01, начало CF-02: подтверждённые JDK/Node/Docker, Boot/JUnit, сборка и модель; после результатов — уточнение достижимости M1             |
| 2                  | CF-02/03: контракты, доступ/сессия/три роли; UI coder начинает CF-14 по зафиксированному контракту                                          |
| 3                  | CF-04/05: команда, прямой ProjectMember, первичная подача/назначение/одобрение и интеграционные проверки                                    |
| 4                  | CF-06/07: задачи/история/REVIEW и этапы; независимые feature-файлы можно разделить между coder, общая схема у одного владельца              |
| 5                  | CF-09: три условия, конкурентные операции, возврат/рубрика/атомарное завершение; первая API-репетиция сценария                              |
| 6                  | CF-10/11 и in-app часть CF-12: текст/feedback/файлы/after-commit события; backend и UI интегрируют проверенный путь                         |
| 7                  | Основной CF-15/16: семь вкладок, student/leader/mentor/admin сценарий, формы в kk/ru/en; UI работа идёт с дня 2, не начинается здесь с нуля |
| 8                  | Полный E2E M1, мобильный/ошибочный путь, приватность/транзакции; исправления с проверкой итоговой версии                                    |
| 9                  | Резерв на подтверждённые дефекты, локальные данные/запуск/README и честный перечень оставшегося M2                                          |
| 10                 | Репетиция 10–15 минут, снимок проверенной версии и локальный показ; отчёт о фактически прошедших критериях и следующей вехе                 |

Review/проверки выполняются ежедневно в задачах, а не откладываются на день 8. Локальный маршрут не требует платных сервисов; публичный URL не является зависимостью первого показа. Postman/ранний README готовятся с backend, 15 содержательных коммитов проверяются перед реальным midterm, дата которого ещё неизвестна.

### CF-01 — Проверить выбранную основу, затем закрепить запуск

**Приёмка11.10: done.** Фактический результат и проверки — в [TASKS.md](../../../TASKS.md) и отчёте CF-01; детальные шаги ниже сохранены как план, а не отдельный дублирующий трекер.

**Files:** будущие `.yo-rc.json`, `pom.xml`, `package.json`, `package-lock.json`, `src/main/resources/config/application-dev.yml`, `src/test/java/com/campusflow/BootstrapIT.java`; создать `docs/implementation/generation-baseline.md`, начальный `README.md`.
**Interfaces:** создаёт единственный `/api` origin, Maven `test/verify`, npm `typecheck`, `test:ui`, `build:ui`, `test:e2e`, `api:generate`, `api:check`, `lint`; scripts оборачивают фактически выбранные инструменты без дублирования тестового стека.

- [x] Зафиксировать разрешение, рабочую копию/ветку и состояние; проверить JDK 21/toolchain, Node требования выбранного JHipster, Docker daemon и доступность Testcontainers, не считать старый обзор текущей проверкой.
- [x] По текущей официальной документации проверить параметры генератора и создать React/TS/PostgreSQL/Maven-монолит с JWT/Liquibase/i18n; зафиксировать точные версии и все реальные пути. Не понижать Boot/JUnit и не менять основу молча при несовместимости.
- [x] `BootstrapIT.loadsContextAndMigratesPostgres` должен запускать настоящий PostgreSQL, миграции и защищённый API; после настройки исходные проверки и этот тест проходят. Проверить effective POM: Java 21, Boot 4, Jupiter 6; OpenAPI endpoint доступен разрешённому пользователю.
- [x] Выполнить `./mvnw verify`, `npm ci`, `npm run typecheck`, `npm run build:ui`; ожидается exit 0, реально исполненный JUnit 6 test, PostgreSQL connection и клиентский build. Записать отчёты и версию Node, обновить пути этого плана до CF-02.
- [x] Цикл R; commit `build: establish verified JHipster baseline`. Откат: возвращать только созданный scaffold в своей рабочей копии, сохранить исходные planning-документы; недоступный Docker/несовместимость записать блокером соответствующей проверки.

### CF-02 — Схема данных, безопасный API и единый доступ

**Приёмка11.10: done.** Фактический результат и проверки — в [TASKS.md](../../../TASKS.md) и отчёте CF-02; детальные шаги ниже сохранены как план, а не отдельный дублирующий трекер.

**Files:** `docs/api/campusflow.openapi.yaml`, `docs/architecture/data-model.md`, `src/main/resources/config/liquibase/changelog/20261008000100_campusflow.xml`; классы в `domain/` и соответствующие `repository/`; перечисленные выше `access/`, `shared/`, `notification/BusinessEvent.java`, `notification/DomainEvents.java`; `src/test/java/com/campusflow/access/AccessBoundaryIT.java`, `src/test/java/com/campusflow/domain/SchemaIT.java`.
**Interfaces:** создаёт все общие контракты выше; сущности User, Team, TeamMember, ProjectMember, TeamMembershipRequest, Category, Project, Task, TaskHistory, ProjectHistory, Milestone, Comment, FileAttachment, MentorFeedback, Evaluation, SubmissionMemberSnapshot, SessionRecord, OutboxEvent, Notification, NotificationDelivery. OutboxEvent — сохраняемое представление контракта BusinessEvent.

- [x] Написать RED: `SchemaIT.rejectsDuplicateActiveMembershipAndSecondEvaluation`; `AccessBoundaryIT.teamMemberWithoutProjectMemberCannotRead`, `leaderIsImplicitParticipant`, `revokedMembershipHidesEveryProjection`, `unknownWriteFieldsCannotEscalatePrivileges`.
- [x] Выполнить `./mvnw -Dit.test=SchemaIT,AccessBoundaryIT verify`; ожидается отказ именно отсутствующих ограничений/политик, не ошибка окружения.
- [x] Создать ER и миграцию: FK, уникальные активные пары/лидер, единственная Evaluation на projectId, уникальные event/delivery keys, versions и audit; snapshots/history не каскадно удаляются. User использовать из JHipster, не создавать вторую систему учётных записей.
- [x] Реализовать DTO/MapStruct allow-list, общий error handler, enum/Clock/deadline policy и server-side access. Полный CRUD генерируемых сущностей не оставлять доступным в обход feature-сервисов. Проверять права до поиска/подсчёта/serialization.
- [x] Повторить команды до GREEN; migration на пустой PostgreSQL и повторный запуск не меняют данные; `api:generate`/`api:check` дают стабильный TS-контракт. Цикл R; commits `feat: add CampusFlow relational model`, `feat: enforce scoped API contracts`.
      Откат: до данных допустима пересозданная тестовая БД; применённые миграции общей среды не переписывать, исправлять новой миграцией владельца схемы.

Подтверждено 09.10.2026: final default verify exit 0, 56 unit + 141 PostgreSQL IT; contract tools 9/9, typecheck/build/lint PASS. Независимое Java/DB и contract review PASS после исправлений: [отчёт](../../implementation/CF-02-report.md), [ревью](../../implementation/CF-02-review.md). Будущие endpoints/UI этим не принимаются.

### CF-03 — Сессии, профиль, административные пользователи и категории

**Приёмка11.10: done.** Фактический результат и проверки — в [TASKS.md](../../../TASKS.md) и отчёте CF-03; детальные шаги ниже сохранены как план, а не отдельный дублирующий трекер.

**Files:** `src/main/java/com/campusflow/account/SessionService.java`, `src/main/java/com/campusflow/account/SessionGuard.java`, `src/main/java/com/campusflow/account/AccountResource.java`, `src/main/java/com/campusflow/account/UserAdministrationService.java`, `src/main/java/com/campusflow/account/CategoryResource.java`, DTO в том же пакете; `src/test/java/com/campusflow/account/SessionIT.java`, `src/test/java/com/campusflow/account/AccountAdministrationIT.java`.
**Interfaces:** `SessionService.login(String email, String password): LoginResult(token, expiresAt)`; `logout(Actor): void`; `/api/auth/register`, `/api/auth/login`, `/api/auth/logout`, `/api/account`; `/api/admin/users`, `/api/categories` CRUD. Register/ProfileRequest принимают только имя/фамилию/email/locale и у регистрации пароль.

- [ ] RED: `SessionIT.revokesCurrentSessionAndRejectsReplay`, `expiresExactlyAtEightHours`, `blockedUserAndChangedRoleApplyOnNextRequest`; `AccountAdministrationIT.registrationCannotChooseRole`, `linkedUserDeletionPreservesHistory`, `categoryRetainsExistingProjectLabels`.
- [ ] Запустить `./mvnw -Dit.test=SessionIT,AccountAdministrationIT verify`; подтвердить требуемый RED.
- [ ] Адаптировать единственную JHipster auth: BCrypt, sid/SessionRecord, текущие роли/блокировки, server logout, 8h без remember-me; собственный профиль не меняет роль/enabled. Планово сохранить требования пароля генератора, явно показать их и проверить границы.
- [ ] Реализовать ADMIN CRUD/роль/блокировку, логическое удаление. Плановые защитные правила: последнего доступного ADMIN нельзя лишить управления; роль/удаление связанного студента ждёт обычного завершения членств/назначений, наставника — переназначения незавершённых проектов. Срочная блокировка разрешена без аварийной замены лидера.
- [ ] Категория содержит nameKk/nameRu/nameEn с уникальностью без регистра: используемую неудалёнными проектами деактивировать, неиспользуемую действующими проектами удалить логически; исторические ссылки/названия сохраняются. GREEN той же командой; цикл R; commits `feat: add revocable eight-hour sessions`, `feat: add user and category administration`.
      Откат: отзыв сессий не отменять восстановлением старого JWT; изменения auth возвращать своим коммитом без удаления сохранённой истории.

### CF-04 — Команды, поиск команды, заявки и приглашения

**Files:** `src/main/java/com/campusflow/team/TeamService.java`, `src/main/java/com/campusflow/team/MembershipRequestService.java`, `src/main/java/com/campusflow/team/TeamResource.java`, `src/main/java/com/campusflow/team/TeamCardDTO.java`; `src/test/java/com/campusflow/team/TeamIT.java`, `src/test/java/com/campusflow/team/MembershipRequestIT.java`.
**Interfaces:** `create(Actor, TeamDraft): TeamDTO`; `requestJoin(Actor,long teamId): MembershipRequestDTO`; `invite(Actor,long teamId,long userId): MembershipRequestDTO`; `decide(Actor,long requestId,RequestDecision,long expectedVersion): MembershipRequestDTO`; `/api/teams`, `/api/team-catalog`, `/api/membership-requests/{id}/decision`.

- [ ] RED: `TeamIT.createsExactlyOneLeader`, `multipleTeamsDoNotShareRoles`, `catalogNeverExposesProjectIdentifiersOrContacts`; `MembershipRequestIT.inviteeMustAcceptAndJoinDoesNotCreateProjectMembers`, `doubleAcceptanceCreatesOneMembership`.
- [ ] Запустить `./mvnw -Dit.test=TeamIT,MembershipRequestIT verify`; затем реализовать создание, чтение и правки карточки команды лидером, создание членства только после решения уполномоченного лица, повторную проверку роли и команды.
- [ ] Плановые детали ожидания: одна PENDING запись на пару, инициатор может отменить; встречное приглашение/заявка не создаёт дубль. Существующее членство возвращает понятный конфликт, не вторую запись.
- [ ] TeamCardDTO содержит только teamId/name, имена/число действующих участников, уникальные категории/имена наставников и teamActivity; пустой/смешанный набор проектов ACTIVE, непустой целиком COMPLETED — COMPLETED; закрытые команды исключены.
- [ ] Team delete/close выполняет только ADMIN в CF-08 по B3; лидеру не создавать обходное право удаления даже пустой команды. GREEN; цикл R; commits `feat: add teams and private catalog`, `feat: add membership requests and invitations`.
      Откат: сохранять уже принятые членства/историю, исправлять следующее действие через обычный workflow, не физическим удалением связанных строк.

### CF-05 — Проекты, ProjectMember и первичное рассмотрение

**Files:** `src/main/java/com/campusflow/project/ProjectService.java`, `src/main/java/com/campusflow/project/ProjectMembershipService.java`, `src/main/java/com/campusflow/project/InitialReviewService.java`, `src/main/java/com/campusflow/project/ProjectResource.java`, `src/main/java/com/campusflow/project/ProjectDraft.java`, `src/main/java/com/campusflow/project/ProjectActionRequest.java`; `src/test/java/com/campusflow/project/InitialReviewIT.java`, `src/test/java/com/campusflow/project/ProjectCrudIT.java`; начальная `docs/api/CampusFlow.postman_collection.json`.
**Interfaces:** ProjectDraft содержит title/description/teamId/categoryId/startDate/deadline; `addMember(Actor,long projectId,long userId,long expectedVersion): ProjectMemberDTO`; `transition(Actor,long projectId,InitialAction,ProjectActionRequest): ProjectDTO`; `/api/projects/{id}/actions/{submit|withdraw|approve|reject|revise|start}`, `/mentor`, `/members`.

- [ ] RED: `ProjectCrudIT.onlyLeaderCreatesAndTeamCannotChange`, `directMemberAdditionImmediatelyGrantsAccess`, `submittedAndReviewFreezeDescriptionAndComposition`; `InitialReviewIT.unassignedSubmissionWaitsForAdmin`, `onlyAssignedMentorDecides`, `rejectWithdrawAndResubmitPreserveHistory`.
- [ ] Запустить `./mvnw -Dit.test=ProjectCrudIT,InitialReviewIT verify`; создать CRUD лидера и прямое включение действующего TeamMember в DRAFT/APPROVED/IN_PROGRESS, без массового автоматического включения команды.
- [ ] Реализовать все B1-переходы с expectedVersion/историей; ADMIN назначает наставника до/после SUBMITTED и меняет назначение до COMPLETED. Старый наставник теряет доступ; в SUBMITTED не обойти freeze обычным update.
- [ ] Удаление: лидер DRAFT/REJECTED; ADMIN незавершённый с причиной, REVIEW требует предварительного возврата наставником, COMPLETED запрещён. Дочерние объекты сохраняются, но их обычные endpoints перестают открываться.
- [ ] GREEN; расширить Postman для Category → Project и командного контекста, негативных прав/status и связей; цикл R; commits `feat: add projects and explicit project membership`, `feat: add initial review and mentor assignment`.
      Откат: не удалять историю переходов; дефект блокировать на соответствующем действии и исправлять миграцией/новым коммитом, не ручным переписыванием статусов.

### CF-06 — Задачи, ежедневные правки и неизменяемая история

**Files:** `src/main/java/com/campusflow/task/TaskService.java`, `src/main/java/com/campusflow/task/TaskWorkflowService.java`, `src/main/java/com/campusflow/task/TaskResource.java`, `src/main/java/com/campusflow/task/TaskDraft.java`, `src/main/java/com/campusflow/task/TaskActionRequest.java`; `src/test/java/com/campusflow/task/TaskCrudIT.java`, `src/test/java/com/campusflow/task/TaskWorkflowIT.java`.
**Interfaces:** TaskDraft: projectId/title/description/assigneeId/priority/deadline; update также expectedVersion; `transition(Actor,long taskId,TaskAction,TaskActionRequest): TaskDTO`; `/api/tasks/{id}/actions/{start|submit-review|approve|return|reopen}`, `/assignee`, `/history`. TaskActionRequest содержит expectedVersion/reason.

- [ ] RED: `TaskCrudIT.onlyEffectiveParticipantCanBeAssigned`, `membersEditTodoAndInProgressInEditableProjects`, `authorDeletesOnlyOwnTodo`; `TaskWorkflowIT.cannotSkipReview`, `leaderSelfReviewRequiresTwoEvents`, `returnBeforeReassignAndReopenBeforeDelete`, `actorAndHistorySurviveDeparture`.
- [ ] Запустить `./mvnw -Dit.test=TaskCrudIT,TaskWorkflowIT verify`; CRUD участников только в DRAFT/APPROVED/IN_PROGRESS для Task TODO/IN_PROGRESS, создание TODO с плановым default MEDIUM; deadline обязателен.
- [ ] Статусы меняются только при Project IN_PROGRESS: исполнитель/лидер начинают и передают REVIEW; только лидер подтверждает/возвращает/переоткрывает. Возврат/переоткрытие требуют reason; лидер не обходит REVIEW собственной задачи.
- [ ] ASSIGNED и STATUS_CHANGED записывать отдельно и атомарно с изменением, CREATED и первое ASSIGNED сохранять раздельно; изменения полей/удаление также аудировать без перезаписи прежних событий. REVIEW/DONE сначала разрешённо вернуть/переоткрыть; soft-delete исключает из рабочих расчётов.
- [ ] GREEN и Postman полный CRUD **Category → Project → Task**: создать/прочитать/изменить каждую, логически удалить Task, DRAFT Project и больше не используемую действующими проектами Category; Team create/read/update и ADMIN-close проверяются отдельно. Цикл R; commits `feat: add scoped task planning and editing`, `feat: enforce task review with immutable history`.
      Откат: сохранять исторические назначения/DONE; корректировки только разрешёнными переходами, не прямым обновлением статуса в БД.

### CF-07 — Этапы и необязательная отдельная проверка наставником

**Files:** `src/main/java/com/campusflow/milestone/MilestoneService.java`, `src/main/java/com/campusflow/milestone/MilestoneResource.java`, `src/main/java/com/campusflow/milestone/MilestoneDraft.java`, `src/main/java/com/campusflow/milestone/MilestoneCheckRequest.java`; `src/test/java/com/campusflow/milestone/MilestoneIT.java`.
**Interfaces:** `change(Actor,long id,MilestoneChangeRequest): MilestoneDTO`; `check(Actor,long id,MilestoneCheckRequest): MilestoneDTO`; `/api/milestones`, `/{id}/actions/{start|complete|reopen}`, `/{id}/check`. CheckRequest: expectedVersion/remarks; change: expectedVersion/поля/reason.

- [ ] RED: `MilestoneIT.onlyLeaderChangesStage`, `currentMentorChecksCompletedStageDuringWork`, `leaderChangeClearsOldCheck`, `overdueIsDerivedWithoutLosingWorkState`.
- [ ] Запустить `./mvnw -Dit.test=MilestoneIT verify`; создать leader CRUD в DRAFT/APPROVED/IN_PROGRESS, план NOT_STARTED до начала; рабочие NOT_STARTED → IN_PROGRESS → COMPLETED и переоткрытие при Project IN_PROGRESS.
- [ ] Изменение/переоткрытие лидером требует reason и сбрасывает checkedBy/checkedAt/remarks; check записывает текущего наставника/время/замечания только для COMPLETED-этапа в Project IN_PROGRESS. Проверка не меняет статус.
- [ ] Применить REVIEW/COMPLETED freeze, логическое удаление, порядок deadline/id; OVERDUE вычислять по сроку без нового сохраняемого статуса. Task–Milestone FK/фильтра не создавать.
- [ ] GREEN; цикл R; commit `feat: add milestones and independent mentor checks`. Откат: предыдущие проверки сохранять в аудите, после изменения не восстанавливать их автоматически.

### CF-08 — Выход, передача лидерства и архив команды

**Files:** `src/main/java/com/campusflow/team/MembershipLifecycleService.java`, `src/main/java/com/campusflow/team/TeamArchiveService.java`, `src/main/java/com/campusflow/team/MembershipLifecycleResource.java`; `src/test/java/com/campusflow/team/MembershipLifecycleIT.java`, `src/test/java/com/campusflow/team/TeamArchiveIT.java`.
**Interfaces:** `leaveProject(Actor,long projectId,long userId,long expectedVersion): void`; `leaveTeam(Actor,long teamId,long userId,long expectedVersion): void`; `transferLeadership(Actor,long teamId,long successorId,long expectedVersion): TeamDTO`; `closeTeam(Actor,long teamId,long expectedVersion): TeamDTO`.

- [ ] RED: `MembershipLifecycleIT.unfinishedAssignmentsBlockExitAcrossAllProjects`, `reviewCompositionMustBeReturnedBeforeAccessChanges`, `formerLeaderNeedsExplicitMembershipOrReassignment`, `concurrentTransferAndAssignmentPreserveInvariants`; `TeamArchiveIT.closureKeepsSnapshotsButRevokesStudentAccess`.
- [ ] Запустить `./mvnw -Dit.test=MembershipLifecycleIT,TeamArchiveIT verify`; выход/исключение проверяет все затронутые проекты, после ручных переназначений лидером атомарно завершает активные связи. Автопередачи задач нет; DONE/авторы/история неизменны.
- [ ] Атомарно передать LEADER действующему MEMBER с блокировками/повторной проверкой: после commit ровно один лидер; старому доступен только явный ProjectMember scope. Если меняется доступ/состав SUBMITTED/REVIEW — отказ до разрешённого возврата.
- [ ] ADMIN закрывает команду только с единственным лидером и без неудалённых незавершённых проектов; завершить активные TeamMember/ProjectMember, сохранить snapshots/проект/оценку. Прежним студентам 404, текущему назначенному наставнику/ADMIN чтение; из каталога команда исчезает.
- [ ] GREEN, включая конкурентные транзакции на PostgreSQL; цикл R; commits `feat: enforce safe membership departure`, `feat: transfer leadership and preserve closed-team archives`.
      Откат: перед применением исправления сверять аудит; не восстанавливать доступ массовым включением старого состава и не вводить аварийные полномочия ADMIN.

### CF-09 — Финальная сдача, возврат и атомарная оценка

**Files:** `src/main/java/com/campusflow/project/FinalReviewService.java`, `src/main/java/com/campusflow/project/FinalReviewResource.java`, `src/main/java/com/campusflow/project/EvaluationRequest.java`, `src/main/java/com/campusflow/project/SubmissionReadinessDTO.java`; `src/test/java/com/campusflow/project/FinalReviewIT.java`, `src/test/java/com/campusflow/project/CompletedReadOnlyIT.java`; `docs/implementation/midterm-checkpoint.md`.
**Interfaces:** `readiness(Actor,long projectId): SubmissionReadinessDTO(taskCount, allTasksDone, allMilestonesCompleted)`; `submitFinal(Actor,long id,long expectedVersion): ProjectDTO`; `returnForChanges(Actor,long id,ProjectActionRequest): ProjectDTO`; `acceptAndEvaluate(Actor,long id,EvaluationRequest): EvaluationDTO`; `/api/projects/{id}/final-review/{submit|return|accept}`.

- [ ] RED: `FinalReviewIT.submissionHasExactlyThreeConditions`, `submitSerializesWithAggregateWrites`, `onlyAssignedMentorReturnsOrAccepts`, `rubricRejectsMissingFractionalOutOfRangeAndBlankFeedback`, `rollbackLeavesReviewWithoutEvaluation`, `concurrentAcceptCreatesOneEvaluation`. После CF-12 дополнительно проверяется сбой фактического worker при уже сохранённой оценке.
- [ ] Запустить `./mvnw -Dit.test=FinalReviewIT,CompletedReadOnlyIT verify`; submitFinal блокирует проект/дочерние изменения, проверяет ≥1 задачу, все DONE, все созданные этапы COMPLETED и создаёт неизменяемый снимок текущей сдачи. Нет этапов — условие по этапам выполнено.
- [ ] Реализовать @Transactional acceptAndEvaluate: five scores + feedback + expectedVersion, сумма только серверная; 13/27/18/17/14 → 89, нули → 0, максимумы → 100. Evaluation/COMPLETED/BusinessEvent фиксируются вместе; rollback не оставляет ни результата, ни отправленного события.
- [ ] `submitSerializesWithAggregateWrites` на двух PostgreSQL-транзакциях синхронизирует submit с create/edit/status/assign/delete Task, Milestone, ProjectMember: либо изменение фиксируется раньше и участвует в проверке условий, либо после успешного REVIEW получает отказ; поздней фиксации нет. CF-11 расширяет тот же тест upload/delete файла. Приоритет теста — наблюдаемый commit/состояние, не проверка вызова lock-метода.
- [ ] Return требует непустую причину; REVIEW разрешает только текстовые действия CF-10. `CompletedReadOnlyIT.allRolesCannotMutateCompletedAggregate` сначала проверяет реализованные project/snapshot/task/milestone/evaluation endpoints, CF-10/11 расширяют его своими ресурсами; endpoint 404 из-за отсутствия реализации не считается PASS. Отсутствие check этапа/problemFlag не блокирует submit/accept.
- [ ] GREEN; цикл R; commit `feat: complete projects with atomic rubric evaluation`. После завершения всех CF-01…09 проверить backend checkpoint: три связанных CRUD, JWT/роли/БД/OpenAPI, содержательные тесты и ≥15 реальных коммитов; показать журнал, не создавать пустые коммиты ради числа. Ранняя M1-реализация CF-09 не выдаётся за этот checkpoint.
      Откат: успешный COMPLETED не переоткрывать и оценку не переписывать; retry доставки не повторяет принятие. При неизвестном результате клиент сначала GET проекта/оценки.

### CF-10 — Обсуждения, самостоятельный feedback и problemFlag

**Files:** `src/main/java/com/campusflow/discussion/CommentService.java`, `src/main/java/com/campusflow/discussion/MentorFeedbackService.java`, `src/main/java/com/campusflow/discussion/DiscussionResource.java`, `src/main/java/com/campusflow/discussion/FeedbackRequest.java`, `src/main/java/com/campusflow/discussion/CommentRequest.java`; `src/test/java/com/campusflow/discussion/DiscussionIT.java`.
**Interfaces:** `createComment(Actor,ContentTarget,CommentRequest): CommentDTO`; `createFeedback(Actor,long projectId,FeedbackRequest): MentorFeedbackDTO`; `/api/comments`, `/api/projects/{id}/feedback`, `/api/projects/{id}/problem-flag`. CommentRequest: text/expectedVersion; FeedbackRequest: text; problem request: flagged/reason/expectedVersion.

- [ ] RED: `DiscussionIT.projectAndTaskContextsEnforceParent`, `authorCanEditReviewCommentButAdminCannotModerateReview`, `assignedMentorCreatesStandaloneFeedbackInReview`, `completedRejectsAllDiscussionWrites`.
- [ ] Запустить `./mvnw -Dit.test=DiscussionIT verify`; текстовые комментарии участника/лидера/назначенного наставника, авторские edit/delete до COMPLETED, ADMIN-модерация только вне REVIEW/COMPLETED; лидер не редактирует чужой текст.
- [ ] Самостоятельный feedback создавать текущим наставником во всех незавершённых назначенных проектах, включая REVIEW; хранить записи неизменно, уточнение — новой записью. ADMIN не публикует feedback/оценку от имени наставника; отзыв оценки не порождает второе New feedback.
- [ ] ProblemFlag наставника с причиной/автором/временем хранить независимо от статуса и показывать участникам; изменение до COMPLETED, без дополнительных условий сдачи. Текст безопасно отображать, без исполнения HTML; soft-delete комментария сохраняет автора/аудит.
- [ ] GREEN, расширить `CompletedReadOnlyIT` на comment/feedback/problem-flag; цикл R; commit `feat: add scoped discussions and standalone mentor feedback`. Откат: сохранять пользовательские тексты и историю, не заменять feedback обычным комментарием.

### CF-11 — Файлы проекта и задачи

**Files:** `src/main/java/com/campusflow/attachment/AttachmentService.java`, `src/main/java/com/campusflow/attachment/AttachmentResource.java`, `src/main/java/com/campusflow/attachment/FileStorage.java`, `src/main/java/com/campusflow/attachment/LocalFileStorage.java`, `src/main/java/com/campusflow/attachment/FileTypeValidator.java`; `src/test/java/com/campusflow/attachment/AttachmentIT.java`.
**Interfaces:** `upload(Actor,ContentTarget,MultipartFile): AttachmentDTO`; `download(Actor,long attachmentId): DownloadResult`; `delete(Actor,long attachmentId,long expectedVersion): void`; `FileStorage.put(InputStream,long size,String mediaType): StorageObject`, `open(String key): InputStream`; `/api/attachments`, `/{id}/content`.

- [ ] RED: `AttachmentIT.acceptsExactlyTwentyMiBAndSixTypes`, `rejectsTwentyMiBPlusOneAndMismatchedContent`, `foreignTaskAndOldDownloadLinkCannotBypassAccess`, `reviewAndCompletedDenyAllWrites`.
- [ ] Запустить `./mvnw -Dit.test=AttachmentIT verify`; валидировать 20 971 520 байт включительно, допустимые расширение/MIME/содержимое PDF/DOCX/PPTX/PNG/JPG/ZIP. Планово использовать проверенный detector, ограниченно исследовать OOXML-контейнер, ZIP не распаковывать/не исполнять.
- [ ] Хранить метаданные в PostgreSQL, непрозрачный случайный ключ в storage, исходное имя только как данные. Скачивание идёт через авторизованный сервер с проверкой текущих прав и родства, публичных постоянных URL нет.
- [ ] Плановые write-права: доступные участник/наставник/ADMIN до REVIEW/COMPLETED; удалить может загрузивший или ADMIN при тех же ограничениях. Сбой записи БД очищает только новый orphan blob; логическое удаление сохраняет запись/аудит.
- [ ] GREEN плюс расширить `AccessBoundaryIT.revokedMembershipHidesEveryProjection` на скачивание, `CompletedReadOnlyIT` на files и `FinalReviewIT.submitSerializesWithAggregateWrites` на финализацию upload/delete: после REVIEW metadata не фиксируются, новый orphan очищается. Цикл R; commit `feat: add private project and task attachments`.
      Откат: не удалять архивные blobs массово; сохранённые ключи и метаданные должны оставаться совместимыми с предыдущим адаптером.

### CF-12 — Уведомления, напоминания, Strategy и Factory

**Files:** `src/main/java/com/campusflow/notification/NotificationWorker.java`, `src/main/java/com/campusflow/notification/NotificationStrategy.java`, `src/main/java/com/campusflow/notification/NotificationFactory.java`, `src/main/java/com/campusflow/notification/InAppNotificationStrategy.java`, `src/main/java/com/campusflow/notification/EmailNotificationStrategy.java`, `src/main/java/com/campusflow/notification/EmailGateway.java`, `src/main/java/com/campusflow/notification/ReminderScheduler.java`, `src/main/java/com/campusflow/notification/NotificationResource.java`; `src/main/resources/templates/mail/campusflow/`; `src/test/java/com/campusflow/notification/ReminderDeliveryIT.java`, `src/test/java/com/campusflow/notification/NotificationIT.java`, `src/test/java/com/campusflow/notification/NotificationPatternsTest.java`.
**Interfaces:** `NotificationStrategy.deliver(DeliveryRequest): DeliveryResult`; `NotificationFactory.forChannel(Channel): NotificationStrategy`; `EmailGateway.send(EmailMessage,String idempotencyKey): SendResult`, `idempotencyWindow(): Duration`; SendResult=CONFIRMED/RETRYABLE/UNKNOWN/PERMANENT_FAILURE. `/api/notifications`, `/{id}/read` — только получателю.

- [ ] RED: `NotificationIT.noNotificationBeforeCommitOrAfterRollback`, `notificationFailureDoesNotUndoCompletion`, `retryDoesNotRepeatInAppOrEvaluation`, `revokedRecipientCannotReadOldPayload`; `ReminderDeliveryIT.rescheduleAndUnknownOutcomePreserveDeduplication`, `endOfAlmatyDaySchedulesExactlyTwentyFourHoursBefore`; `NotificationPatternsTest.factorySelectsRealChannelBehavior`.
- [ ] Запустить `./mvnw -Dtest=NotificationPatternsTest test` и `./mvnw -Dit.test=NotificationIT,ReminderDeliveryIT verify`; реализовать committed-event worker, уникальность event/recipient/channel, независимые статусы каналов и реальную Strategy/Factory без искусственных ветвей ради паттернов.
- [ ] Реализовать все семь исходных типов: **Mentor assigned, Task assigned, Deadline approaching, Project approved, Project rejected, New feedback, Evaluation received**, отдельно заявки/приглашения. Плановые адресаты DOMAIN §11: task — новый исполнитель, milestone deadline — лидер, project deadline — effectiveParticipants+наставник, approved/rejected/feedback/evaluation — effectiveParticipants; смена наставника — новый+участники, прежнему только прекращение доступа. Перед доставкой проверять текущие права.
- [ ] Напоминание по текущему deadline; отменить старое ожидающее при переносе. Если объект создан внутри последних 24 часов — один раз на ближайшем проходе до истечения срока. Завершённые/удалённые объекты не напоминать; eventKey включает объект/срок, recipient/channel уникальны.
- [ ] Dev fake gateway проверяет timeout после принятия письма; retry использует тот же key в известном окне, UNKNOWN вне окна переводится в требующее разбора состояние без новой автоматической отправки. Mailpit проверяет шаблоны, но не обещает идемпотентность. In-app локализуется при чтении; email фиксирует locale доставки и сохраняет его при retry.
- [ ] GREEN, включая перезапуск worker и failure одного канала; цикл R; commit `feat: deliver localized notifications with deduplicated reminders`. Реальный gateway остаётся CF-18; его отсутствие не блокирует dev-контракт и in-app.
      Откат: сначала остановить только worker, сохранить event/delivery keys и состояния; после исправления продолжить обработку тех же событий, не генерировать новые ключи.

### CF-13 — Поиск, фильтры, прогресс и кабинеты

**Files:** `src/main/java/com/campusflow/project/ProjectQueryService.java`, `src/main/java/com/campusflow/task/TaskQueryService.java`, `src/main/java/com/campusflow/dashboard/DashboardService.java`, `src/main/java/com/campusflow/dashboard/DashboardResource.java`; `src/test/java/com/campusflow/dashboard/QueryScopeIT.java`, `src/test/java/com/campusflow/dashboard/DashboardIT.java`.
**Interfaces:** `searchProjects(Actor,ProjectFilter,Pageable): Page<ProjectSummaryDTO>`; `myTasks(Actor,TaskFilter,Pageable): Page<TaskDTO>`; `summary(Actor): DashboardDTO`; `/api/projects`, `/api/my-tasks`, `/api/leader/task-reviews`, `/api/dashboard`.

- [ ] RED: `QueryScopeIT.searchCountsAndPaginationShareVisibility`, `sameTeamHiddenProjectsNeverAppear`, `stableSortHasIdTieBreaker`; `DashboardIT.multiteamTasksAreUniqueAndCurrentlyAssigned`, `zeroTasksReturnsZeroWithoutDivision`, `onlyDoneChangesProgress`.
- [ ] Запустить `./mvnw -Dit.test=QueryScopeIT,DashboardIT verify`; scope применять до поиска/агрегации. Поиск по title/description/student/team/mentor; фильтры project status/category/mentor/team и task status/priority/assignee/deadline, allowed-sort с ID tie-breaker.
- [ ] Page zero-based, default 20/max 100; планово отклонять отрицательную страницу/неизвестную сортировку, ограничивать size до 100. Progress = действующие DONE/все действующие задачи, 0/0 → 0%, округление до целого; этапы и оценки не входят в формулу.
- [ ] Student — свои проекты/назначения/ближайшие сроки/feedback и leader REVIEW queue; Mentor — assigned, APPROVED/IN_PROGRESS active, SUBMITTED/REVIEW различимые очереди, completed/problem/overdue; ADMIN — пользователи по ролям/блокировке и проекты по состояниям. Каждая запись считается один раз.
- [ ] GREEN; расширить access regression на counts/search/dashboard; цикл R; commit `feat: add scoped search and role dashboards`. Откат: убрать ошибочный агрегат из ответа до исправления, не заменять его фиктивным нулём.

### CF-14 — Оболочка, вход, локализация, уведомления и общие состояния

**Files:** `src/main/webapp/app/modules/campusflow/shell/app-shell.tsx`, `src/main/webapp/app/modules/campusflow/shell/request-state.tsx`, `src/main/webapp/app/modules/campusflow/account/login.tsx`, `src/main/webapp/app/modules/campusflow/account/register.tsx`, `src/main/webapp/app/modules/campusflow/account/profile.tsx`, `src/main/webapp/app/modules/campusflow/notifications/notifications.tsx`, `src/main/webapp/app/modules/campusflow/shared/locale.ts`, `src/main/webapp/app/modules/campusflow/shared/draft-state.ts`, `src/main/webapp/app/modules/campusflow/shared/api-client.ts`, `src/main/webapp/app/modules/campusflow/campusflow.scss`; `src/main/webapp/i18n/kk/campusflow.json`, `src/main/webapp/i18n/ru/campusflow.json`, `src/main/webapp/i18n/en/campusflow.json`; `src/main/webapp/app/modules/campusflow/__tests__/shell.spec.tsx`, `src/main/webapp/app/modules/campusflow/__tests__/locale.spec.tsx`.
**Interfaces:** использует OpenAPI-типы/CF-03/12; `resolveLocale(browserLanguages: string[], profileLocale?: Locale): Locale`, Locale=`kk|ru|en`; `RequestState` различает loading/empty/error/denied/conflict/expired, не принимает выдуманные показатели.

- [ ] RED: `shell.spec.tsx` — роль/прямой маршрут, keyboard focus и logout; `locale.spec.tsx` — первый поддерживаемый язык, kk fallback, профиль выше браузера, совпадающие ключи и сохранение формы. `npm run test:ui -- src/main/webapp/app/modules/campusflow/__tests__/shell.spec.tsx src/main/webapp/app/modules/campusflow/__tests__/locale.spec.tsx` должен сначала выявить отсутствующее поведение.
- [ ] Применить frontend-design и UI Swiss: #FFFFFF/#002FA7, Helvetica/Arial/fallback, чёткие линии/сетка, одно семейство SVG-иконок; role sidebar, верхняя полоса, мобильное меню. Сохранить компоненты JHipster, если позволяют выполнить дизайн, без автоматической замены UI-стека.
- [ ] Реализовать login/register/profile и безопасный return URL; при ошибке записи сохранить поля, при 409 дать перечитать и сравнить, при неизвестном ответе операции перечитать состояние. Истечение/отзыв очищает защищённые данные, user-bound ввод живёт только в памяти до безопасного повторного входа.
- [ ] Все строки, errors/ARIA/статусы/категории/письма — kk/ru/en; региональные browser locale сопоставлять базовым. Менять document.lang, форматировать даты/числа, не переводить пользовательский текст. Уведомления читать/помечать своими, недоступный объект не раскрывать через старый payload.
- [ ] GREEN командой выше, `npm run typecheck`, `npm run build:ui`; цикл R; commit `feat: add accessible trilingual CampusFlow shell`.
      Откат: не переносить пользовательские черновики между аккаунтами и не сохранять токены в логах/долговременном хранилище.

### CF-15 — Работа студента/лидера и семь вкладок проекта

**Files:** `src/main/webapp/app/modules/campusflow/student/dashboard.tsx`, `src/main/webapp/app/modules/campusflow/teams/team-list.tsx`, `src/main/webapp/app/modules/campusflow/teams/team-detail.tsx`, `src/main/webapp/app/modules/campusflow/projects/project-list.tsx`, `src/main/webapp/app/modules/campusflow/projects/project-form.tsx`, `src/main/webapp/app/modules/campusflow/projects/project-workspace.tsx`, `src/main/webapp/app/modules/campusflow/projects/project-members.tsx`, `src/main/webapp/app/modules/campusflow/tasks/my-tasks.tsx`, `src/main/webapp/app/modules/campusflow/tasks/task-board.tsx`, `src/main/webapp/app/modules/campusflow/tasks/task-detail.tsx`, `src/main/webapp/app/modules/campusflow/milestones/milestone-timeline.tsx`, `src/main/webapp/app/modules/campusflow/files/attachments.tsx`, `src/main/webapp/app/modules/campusflow/discussion/discussion.tsx`, `src/main/webapp/app/modules/campusflow/evaluation/evaluation-view.tsx`; `src/test/javascript/playwright/e2e/campusflow/student-workspace.pw.ts`, `src/main/webapp/app/modules/campusflow/__tests__/task-board.spec.tsx`.
**Interfaces:** маршруты `/teams`, `/teams/find`, `/teams/:id`, `/projects`, `/projects/:id/:tab`, `/my-tasks`, `/leader/task-reviews`; tab=`overview|tasks|milestones|members|files|discussion|evaluation`. Компоненты используют CF-04…13 и общий RequestState, API не имитируется фиктивными данными.

- [ ] RED: `task-board.spec.tsx` — одинаковые фильтры board/list, действие REVIEW отдельно от DONE, поля сохраняются после 409; `student-workspace.pw.ts` — две команды/разный ProjectMember scope, join без проектного доступа, семь прямых вкладок и утрата доступа после выхода.
- [ ] Реализовать «Мои команды»/«Найти команду», заявки/приглашения, лидерскую очередь/передачу и понятные препятствия выходу; показывать только разрешённые проекты своей команды. Project create/edit доступен выбранной команде только её лидеру.
- [ ] Страница проекта: контекст, статус/прогресс/срок/следующий шаг, реальные пронумерованные этапы и все семь вкладок. Перед сдачей показать ровно три условия с причинами; REVIEW freeze/COMPLETED readonly и исторический состав видны явно.
- [ ] Доска четыре колонки плюс список; на телефоне список по умолчанию и выбор колонки, отдельная деталь задачи. Формы CRUD/назначения/доработки, comments/files/history, этапы, состав и оценка с пятью критериями выполняют серверные действия, не меняют статус локально «успешно» до ответа.
- [ ] Выполнить `npm run test:ui -- src/main/webapp/app/modules/campusflow/__tests__/task-board.spec.tsx`, `npm run test:e2e -- src/test/javascript/playwright/e2e/campusflow/student-workspace.pw.ts`, `npm run typecheck`; ожидается PASS на поднятом приложении/PostgreSQL. Цикл R; commit `feat: build student and leader workspaces`.
      Откат: возвращать только UI-коммит; обновлять данные с сервера, не компенсировать ошибку формы обратными бизнес-действиями без оснований.

### CF-16 — Наставник, ADMIN, итоговая проверка и UI QA

**Files:** `src/main/webapp/app/modules/campusflow/mentor/dashboard.tsx`, `src/main/webapp/app/modules/campusflow/mentor/review.tsx`, `src/main/webapp/app/modules/campusflow/evaluation/evaluation-form.tsx`, `src/main/webapp/app/modules/campusflow/admin/dashboard.tsx`, `src/main/webapp/app/modules/campusflow/admin/users.tsx`, `src/main/webapp/app/modules/campusflow/admin/categories.tsx`, `src/main/webapp/app/modules/campusflow/admin/projects.tsx`, `src/main/webapp/app/modules/campusflow/admin/teams.tsx`; `src/test/javascript/playwright/e2e/campusflow/final-review.pw.ts`, `src/test/javascript/playwright/e2e/campusflow/admin-operations.pw.ts`, `src/test/javascript/playwright/e2e/campusflow/locale-and-errors.pw.ts`; `docs/implementation/ui-review.md`.
**Interfaces:** `/mentor`, `/mentor/reviews`, `/admin/users`, `/admin/categories`, `/admin/projects`, `/admin/teams`; evaluation форма отправляет только пять компонентов/feedback/expectedVersion в CF-09, UI-total только предварительный.

- [ ] RED: `final-review.pw.ts` — первичный отказ/повтор, task self-review, возврат итоговой сдачи, cancel/ошибка/неизвестный ответ, успешная оценка один раз; `admin-operations.pw.ts` — назначение/блокировка/CRUD/закрытие архива и запрет принятия от имени наставника.
- [ ] Реализовать очереди SUBMITTED/REVIEW, текущие назначенные проекты/этапы, самостоятельный feedback и problemFlag; пять критериев/итог/отзыв, ошибки у полей. ADMIN-таблицы имеют реальные фильтры/очередь без наставника, различимые удаления/блокировку/закрытие.
- [ ] `locale-and-errors.pw.ts`: выполнить ключевые student/mentor/admin сценарии на kk/ru/en; сеть offline/500/409/401, empty/no-results/denied, двойное нажатие. Ошибка сохраняет ввод; уведомление не определяет успех оценки, повтор после неизвестного ответа не создаёт вторую Evaluation.
- [ ] Проверить реальные экраны 320/360/768/1440 px, 200% zoom, keyboard/focus/modal/skip link, reduced motion, контраст 4.5:1 текста и 3:1 крупных элементов/контролов, touch 44×44; семь вкладок доступны на телефоне. Ручная вычитка kk/ru/en, глифов Ә Ғ Қ Ң Ө Ұ Ү Һ І и длинных строк обязательна; машинный перевод не выдавать за языковое review.
- [ ] `npm run test:e2e -- src/test/javascript/playwright/e2e/campusflow/final-review.pw.ts src/test/javascript/playwright/e2e/campusflow/admin-operations.pw.ts src/test/javascript/playwright/e2e/campusflow/locale-and-errors.pw.ts`, `npm run typecheck`, `npm run build:ui`; PASS плюс сохранённые скриншоты/результаты ручной проверки. Цикл R; commit `feat: add mentor and admin workflows with UI verification`.
      Откат: не откатывать данные после успешной оценки из-за UI/notification сбоя; исправлять отображение по подтверждённому серверному состоянию.

### CF-17 — Воспроизводимая локальная поставка, CI и защита

**Files:** `compose.yaml`, `.env.example`, `.github/workflows/ci.yml`, `README.md`, `docs/api/CampusFlow.postman_collection.json`, `docs/architecture/data-model.md`, `docs/defense.md`, `docs/implementation/verification-report.md`; `src/test/javascript/playwright/e2e/campusflow/full-defense.pw.ts`.
**Interfaces:** локальный `docker compose up --build` запускает приложение/React одного origin, PostgreSQL, Mailpit и постоянный dev volume файлов; env-example содержит только имена/несекретные примеры. GitHub remote/workflow запускать только при наличии соответствующего доступа и разрешённого репозитория.

- [ ] Подготовить Compose/healthchecks и CI: unit/integration, миграции на PostgreSQL, lint/typecheck/UI/build, E2E реального сервера; сохранить JUnit/Playwright reports/traces при отказе. Production secrets и реальные пользователи в demo seed не входят.
- [ ] README описывает точные версии/запуск/роли/настройки/ограничения email; ER/OpenAPI совпадают с кодом. Postman воспроизводит полный CRUD Category → Project → Task на разрешённых состояниях, отдельно Team create/read/update/ADMIN-close, auth и negative paths; тесты не «успешны» за счёт отключённых проверок.
- [ ] `docs/defense.md`: 10–15 минут, демонстрационные аккаунты, первичное рассмотрение → работа/REVIEW задач → доработка → оценка, файл/приватность/уведомления/три языка. Объяснить собственные policies/транзакции/DTO/историю/два паттерна и границу с генерацией; участник должен уметь объяснить код.
- [ ] На чистой локальной среде выполнить `docker compose config`, `./mvnw verify`, `npm run lint`, `npm run typecheck`, `npm run test:ui`, `npm run build:ui`, `npm run api:check`, `npm run test:e2e`, запуск Postman коллекции выбранным runner. Ожидаются exit 0, все обязательные suites реально исполнены и полный сценарий без ручных правок БД.
- [ ] Независимое итоговое review фактической ветки и требований; исправления тем же coder с повторными затронутыми тестами. Цикл R; commit `docs: verify reproducible delivery and defense materials`; сохранить точный revision/команды/результаты и непроверенные внешние части.
      Откат: перед локальным обновлением копировать dev БД/файлы, проверить восстановление в отдельной тестовой среде. Не объявлять публичную поставку завершённой: CF-18 остаётся отдельно.

### CF-18 — Условная production-поставка после выбора и полномочий

**Статус:** не разрешена к выполнению сейчас. Не входит в обещание прохождения локальных критериев CF-01…17. Бюджет известен: **0 ₸**. Нужны подходящие бесплатные hosting/аккаунт/репозиторий, S3 bucket и email API с известным окном идемпотентности; новые внешние ресурсы требуют полномочий. Платные тарифы/домен и автоматические расходы исключены.
**Files:** будущие `docs/operations/deployment.md`, `docs/operations/email-provider.md`, `compose.production.yaml`, `src/main/java/com/campusflow/attachment/S3FileStorage.java`, `src/main/java/com/campusflow/notification/ProviderEmailGateway.java`, `src/test/java/com/campusflow/notification/ProviderEmailContractIT.java`; `.github/workflows/deploy.yml` только для выбранного места поставки.
**Interfaces:** реализует FileStorage/EmailGateway без изменения бизнес-сервисов; runtime secrets через выбранное хранилище, single-origin HTTPS `/api`, постоянные PostgreSQL/объекты. Конкретный провайдер не выбран; кандидат из обзора не означает согласия на подключение.

- [ ] По ответу о датах midterm/final уточнить календарь M2; не смешивать их с желательным показом 18 октября. Выбор бесплатных hosting/email и доступ проверять здесь, независимую dev-работу не блокировать.
- [ ] Проверить кандидатов из MAIN §10: [Render Free](https://render.com/docs/free) с [512 MB/0.1 CPU](https://render.com/docs/compute-plans), [Neon Free DB/objects](https://neon.com/blog/neon-free-plan-1-gb-per-project) с [private buckets](https://neon.com/blog/building-neon-object-storage), [Brevo Free 300 писем/день](https://help.brevo.com/hc/en-us/articles/208589409-About-Brevo-s-pricing-plans) и [idempotency 30 минут](https://developers.brevo.com/docs/heterogenous-versions-batch-emails). Они не активированы; проверить Java-memory/JDBC/S3, выбранный email endpoint, активацию и подтверждение отправителя на реальном аккаунте. [Resend без домена](https://resend.com/docs/knowledge-base/403-error-resend-dev-domain) отправляет только владельцу и не обещает почту всем студентам.
- [ ] До публикации подготовить reviewable конфигурацию без расходов: HTTPS/доступный служебный домен, миграции/backup, постоянные файлы, exact provider retry window. Сон Render после 15 минут исключает гарантию своевременного 24h reminder: такой demo URL не закрывает C5; нужен проверенный постоянно работающий бесплатный runtime либо пока локальный запущенный процесс. Получить только недостающие полномочия на внешнее действие.
- [ ] `ProviderEmailContractIT.sameKeyAfterAcceptedTimeoutDoesNotSendAgain` и `unknownOutcomeOutsideWindowDoesNotResend` проверяют реальный sandbox/контракт выбранного API; `./mvnw -Dit.test=ProviderEmailContractIT verify` — PASS с подтверждением провайдера, иначе внешняя гарантия непроверена.
- [ ] После разрешённого развёртывания прогнать smoke трёх ролей, server logout/block, файл после рестарта/отзыва доступа, три языка email, одно reminder/evaluation письмо, backup/restore и запуск точной версии. Сохранить URL/время/revision/результаты; не выдавать localhost или fake gateway за публичный результат.
- [ ] Цикл R; commit `deploy: configure verified CampusFlow environment`. Откат: предыдущий образ + заранее проверенный совместимый schema path, backup БД/файлов; очередь писем остановить перед переключением, keys сохранить. Не применять разрушительный down migration автоматически.

## Покрытие спецификации и self-review плана

| Требования                                                 | Задачи и доказательства будущей приёмки                                                                                                                                                                             |
| ---------------------------------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| Основа, собственная логика, DTO, API/error/security, тесты | CF-01/02/03/17: actual generator report, AccessBoundaryIT, SessionIT, сборка и проверенные контракты                                                                                                                |
| B1, B2                                                     | CF-05/08/09/15/16: InitialReviewIT, freeze composition, все первичные переходы/возвраты                                                                                                                             |
| B3                                                         | CF-04/08/09/15/16: multi-team, выход/переназначение, atomic transfer, snapshots и архив                                                                                                                             |
| B4, D4                                                     | CF-06/15: TaskCrudIT/TaskWorkflowIT, четыре статуса, история, board/list и daily CRUD                                                                                                                               |
| B5                                                         | CF-04/13/15: минимальная карточка, агрегаты без проектных полей, скрытые closed teams                                                                                                                               |
| B6, D5, D6 discussion                                      | CF-09/10/15/16: REVIEW text/standalone feedback, авторские правки/ADMIN-модерация, COMPLETED readonly                                                                                                               |
| B7, CRUD всех исходных ресурсов                            | CF-03…11/16/17: allow-list операций, soft-delete/ссылки/история, три связанных полных CRUD Category–Project–Task; Team delete/close только ADMIN по B3                                                              |
| C1                                                         | CF-03/14/16/18: восемь часов, revocation/block/роль, replay и UX истечения                                                                                                                                          |
| C2, C3                                                     | CF-02/12/14/16: язык браузера/профиль, полные словари/письма, UTC/Almaty/LocalDate                                                                                                                                  |
| C4                                                         | CF-11/15/18: оба контекста, 20 MiB/шесть типов, private download и настоящий persistent bucket                                                                                                                      |
| C5, Strategy/Factory                                       | CF-12/14/18: Mentor assigned, Task assigned, Deadline approaching, Project approved, Project rejected, New feedback, Evaluation received; recipients/after-commit/dedup/retry/read state; реальный gateway отдельно |
| C6                                                         | CF-07/09/15/16: only leader status, mentor check/reset, отсутствие нового gate                                                                                                                                      |
| D1, D2, D3, D6 UI                                          | CF-14…16: Swiss/все роли, семь вкладок, My Tasks, mobile, keyboard, формы/ошибки/локали                                                                                                                             |
| Финальный workflow, рубрика и приватность                  | CF-02/09/11/12/16: three gates only, total=89/0/100, submit vs child write, concurrent accept/rollback и notifications failure                                                                                      |
| Поиск/фильтры/pagination/сортировка/прогресс/кабинеты      | CF-13/15/16: QueryScopeIT/DashboardIT, counts и detail scope совпадают                                                                                                                                              |
| Курс, локальная поставка и внешняя поставка                | CF-09/17: ≥15 содержательных коммитов, тесты/документы/демо; CF-18: отдельный разрешённый стенд                                                                                                                     |

Self-review 08.10.2026: B/C/D и исходные модули сопоставлены с задачами; типы Actor/ID/version/ContentTarget/EmailGateway едины; зависимости не цикличны; каждый Review Focus связан с конкретным тестом. Generated paths/команды помечены плановыми и проверяются CF-01; бизнес-исключения вне утверждённого scope не добавлены. Размер ограничен решениями/интерфейсами/тестами, тел реализации нет. Это проверка документа, **не PASS приложения**.

Следующий шаг: coordinator проверяет план вместе с обновлёнными MAIN/DOMAIN/UI и сохраняет состояние. До прямого разрешения на код выполнить CF-01 нельзя. MVP желателен к 18.10.2026, бюджет 0 ₸; достижимость уточняется после старта/CF-01. Неизвестные midterm/final влияют на календарь M2, бесплатный hosting/доступ/провайдер — на CF-18; они не мешают согласовать план и затем исполнять разрешённую локальную разработку.
