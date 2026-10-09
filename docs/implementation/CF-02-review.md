# CF-02 — независимое ревью Java/DB основы

Дата: 09.10.2026. Reviewer: `gpt-6.1-sol / ultra`. Рабочая копия: `campusflow/implementation`.

Первый проверенный immutable snapshot: `.superpowers/sdd/2026-10-08-campusflow-implementation/cf02-java-review.diff`, BASE `968676315ca41044c7d1e0883ab32b5672e3a6e5`, SHA256 `4effa829bb9f79c2e06babbc0e8accbc18637539a7222fe1dd710e017594a818`, 89 файлов, 213641 байт. SHA256 patch и всех файлов независимо сверены с manifest.

В ходе ревью отдельно проверен `cf02-java-fix1-review.diff`, SHA256 `bff22121723051f3f4983c0d968a1a7521e2cbeeab72c08abfb01c03c0cdfa15`, 91 файл, тот же BASE. По сравнению с первым снимком добавлены только изменения `UserResource.java` и `UserResourceIT.java`; прежние 89 файлов неизменны. Все текущие файлы совпадают с новым manifest. Отчёт автора `CF-02-report.md` прочитан как evidence, он не является частью этих снимков.

Актуальный итог после scoped Fix2 и конечного `verify`: **spec compliance PASS / code quality PASS для назначенной CF-02 основы**. Оба Java/DB P2 закрыты, контрактный Fix1 также принят. Подробности в финальном разделе ниже; прежний REVISE сохранён как история и не является текущим статусом.

## Исходные выводы — история

**Spec compliance: REVISE для Java/DB основы CF-02.** Требуемые модель, общий scope, безопасные DTO, error framework, время и транзакционный outbox представлены. Обязательные PostgreSQL/общие проверки исполняются и прошли в полном `verify` после safe DTO fix, но два подтверждённых P2 ниже не покрыты этим запуском и должны быть исправлены. Полная CF-02 также требует конечной проверки контрактного исправленного среза; отдельный отчёт — [CF-02-contract-review.md](CF-02-contract-review.md).

**Code quality: REVISE.** Найдены два P2 в назначенной основе. Подтверждённых P0/P1 и других блокирующих замечаний в проверенной области нет. Реализация будущих CF-03…13 endpoints не требовалась и не принималась этим ревью.

## Подтверждённые замечания

### P2 — методная валидация входных параметров превращается из 400 в 500

Место: [ApiProblemAdvice.java:79](../../src/main/java/com/campusflow/shared/ApiProblemAdvice.java#L79), связанные строки 47–66 и 79–83.

Условие: feature controller в одном из назначенных пакетов использует обычную Spring MVC method validation, например `@RequestParam @Min(0) long page`, и клиент передаёт `page=-1`. Spring создаёт `HandlerMethodValidationException` со статусом 400. Advice обрабатывает `MethodArgumentNotValidException` для body и ошибки преобразования/отсутствия параметров, но не method validation. Его приоритетный `@ExceptionHandler(Exception.class)` перехватывает эту ошибку и возвращает 500 `internal.error`.

Подтверждение: временный standalone MockMvc probe с уже скомпилированными классами снимка и теми же Maven dependencies. Реальный HTTP dispatch для `GET /api/_review/min?page=-1` дал `HandlerMethodValidationException: 400 BAD_REQUEST`, затем ответ `500 {"status":500,"code":"internal.error",...}`. Репозиторий и Maven-сборка не изменялись. Это обычный способ реализации утверждённого отклонения отрицательной страницы в CF-13; наличие будущего production endpoint для проверки самого advice не требуется.

Последствие: ошибка клиента выдаётся за сбой сервера, отсутствуют корректные validation field errors. Текущие standalone/full-context MVC тесты проверяют malformed numeric values, missing parameter, AccessDenied и 405, но не constraint violations после успешного преобразования параметра.

Минимальное исправление: явно обработать `HandlerMethodValidationException`, возвращая безопасный 400/fieldErrors для input violations; ошибки валидации return value должны оставаться серверными 500. Добавить actual MVC regression отрицательного query-параметра; учитывать применяемый способ method validation, не заменяя исключение прямым unit-вызовом advice.

### P2 — вставка Project обходит структурные условия уже закрытой команды

Место: [20261008000100_campusflow.xml:628](../../src/main/resources/config/liquibase/changelog/20261008000100_campusflow.xml#L628), связанные строки 506–510 и 547–569.

Условие: команда корректно закрыта — активные членства завершены, существующие неудалённые проекты COMPLETED. После этого вставляется новый DRAFT Project с допустимой категорией/датами, без mentor, ProjectMember и children. `cf_validate_team()` запрещает незавершённый проект при `closed_at IS NOT NULL`, но эта функция вызывается при изменении Team/TeamMember. Ветка deferred trigger для Project вызывает только `cf_validate_project()` и validators существующих ProjectMember. Ни один из них в указанном случае не проверяет `closed_at` owning Team.

Последствие: все проверки нового Project проходят; в закрытой команде появляется незавершённый неудалённый проект. Это нарушает заявленный durable structural invariant CF-02/ER. Замечание относится к пути SQL/JPA записи основы, а не к отсутствию будущего actor workflow. Существующий SchemaIT проверяет отказ закрытия команды с незавершённым проектом, но не обратное направление — добавление проекта после закрытия. Путь подтверждён просмотром всех вызываемых SQL-предикатов; новый PostgreSQL suite не запускался параллельно с coordinator verify.

Минимальное исправление: при Project INSERT/UPDATE перепроверять связанные условия Team на окончательном состоянии транзакции, сохраняя легальные завершение/закрытие в одной транзакции. Добавить PostgreSQL regression «корректное закрытие → INSERT DRAFT» с отказом именно на commit, а также сохранение допустимого completed archive. Lock order Team → Projects → children остаётся необходимым для будущих конкурентных feature services.

## Что проверено

- 19 CampusFlow таблиц и существующий JHipster User образуют предусмотренные 20 доменных сущностей. Проверены поля, scalar FK и JPA relationships, bigint identity/version, LocalDate/Instant, enum, JSONB payload, audit и soft-delete. Все новые mutable entities наследуют `@Version`; User расширен версией и deletion audit без второй таблицы/колонки глобальной роли. `master.xml` включает миграцию после исходной схемы.
- Restrictive FK и composite `(project_id,task_id)` FK сохраняют evidence и запрещают чужой task в comment/file. Есть уникальные активные TeamMember/ProjectMember, лидер, pending request, локализованные category names, Evaluation, snapshot member, session UUID, event и delivery keys. Рубрика 15/30/20/20/15 и сумма защищены SQL; истории, Evaluation, snapshot и feedback append-only.
- Проверены конечные fixes membership identity/physical DELETE/terminal guards: нельзя переместить историческую строку в другой user/team/project, переписать departed membership, физически удалить membership или восстановить soft-deleted CampusFlow record. Завершение членств, передача лидерства после demote старого лидера и корректное закрытие сохраняют возможность одной легальной транзакции; соответствующие SchemaIT не подменяют commit одним insert в rollback fixture.
- `GlobalRoleResolver` и SQL role helpers соблюдают ADMIN → MENTOR → ROLE_USER/STUDENT. `ProjectAccessPolicy` проверяет текущие User/роль/activated/deletedAt, затем один Specification для detail/query/count. STUDENT требует открытую команду и implicit leader либо действующие TeamMember+ProjectMember. History/creator/snapshot/назначение Task scope не расширяют. ADMIN и текущий назначенный MENTOR сохраняют отдельный разрешённый архивный scope. `effectiveParticipantIds` дополнительно исключает blocked/deleted users.
- `ContentAccessPolicy` сначала проверяет project scope, затем родство/nondeleted Task. Недоступность даёт 404, запрещённое действие видимого объекта — 403. COMPLETED запрещает writes; REVIEW запрещает file writes всем и comment actions ADMIN, но позволяет утверждённое текстовое обсуждение и feedback текущего MENTOR. Authorship конкретной записи и переходы остаются обязанностью feature-service, как требует план.
- Allow-list `UserPublicMapper` использует `ignoreByDefault` и явные поля; публичная проекция не содержит email/password/authorities. Jackson отвергает неизвестные поля. Проверенный временный mapper probe также отверг `{}` и `expectedVersion:null` для primitive record благодаря Jackson 3 `FAIL_ON_NULL_FOR_PRIMITIVES`; версия 0 валидна. Предположение о silently defaulted missing version не подтвердилось и не является замечанием.
- Advice сохраняет безопасные domain 401/403/404/409, body validation, malformed/missing parameters, correlation ID и generic 500 без внутренних сообщений. Глобальный узкий 405 handler оправдан dispatch до выбора controller, сохраняет Allow; legacy translator для остальных JHipster ошибок не отключён. Method-validation разрыв вынесен выше.
- `DeadlinePolicy` задаёт исключающую границу следующего Almaty дня, reminder ровно на 24 часа раньше, проверяет exact boundary. `BusinessEvent` минимален и типизирован; `JpaDomainEvents.record()` имеет `Propagation.MANDATORY`, записывает outbox в caller transaction, не вызывает доставку. Rollback/commit/no-notification проверены DomainEventsIT.
- ArchUnit продолжает анализировать зависимости; Access/Notification добавлены явными слоями с направлениями, вместо широкого ignore или отключения проверки.

## Runtime evidence и ограничения

Независимо прочитаны `target/cf02/full-verify-1.log`, `full-verify-2.log` и текущие Surefire/Failsafe XML. Первый default verify — BUILD FAILURE, не PASS: legacy `UserResource.createUser` сериализовал расширенный JPA User. Проверенное дополнительное изменение возвращает `AdminUserDTO`, а regression проверяет отсутствие password/resetKey/deletedAt. Второй полный verify — **BUILD SUCCESS**, Java 21.0.12.1: 54 unit и 140 integration tests, 0 failures/errors/skips. XML: SchemaIT 13, AccessBoundaryIT 8, DomainEventsIT 1, full-context ApiProblemMvcIT 1; standalone ApiProblemMvcTest 4. Это исполнение реальных проверок основы, а не отсутствие будущих endpoints.

Сам reviewer не повторял Maven/npm suites. Выполнен только целевой временный Java/MockMvc probe для общего ввода/advice. SQL finding проверен по полному пути trigger/functions; его отдельный PostgreSQL regression нужен исправляющему coder. Evidence первого неудачного полного запуска и старые промежуточные GREEN не заменяют итоговую проверку после новых исправлений.

Не заявлены проверенными: будущие server session revocation/8h guard, feature DTO/controllers/transitions/optimistic updates, projections файлов/notifications/dashboard, outbox delivery/retry, HTTP соответствие planned YAML. Общие политики и сохранение события проверены здесь; feature endpoints получат собственные регрессии в CF-03…13. Конкурентные mutation services и их aggregate locks ещё не реализованы; одиночные deferred-trigger тесты не доказывают защиту от всех межтранзакционных write-skew сценариев. ER явно закрепляет необходимый порядок блокировок для этих будущих сервисов.

Следующий шаг: тот же `cf02_domain` исправляет два подтверждённых P2 и выполняет затронутые регрессии/итоговую проверку. Reviewer повторно проверяет стабильный конечный снимок и evidence. Общую очередь/состояние изменяет координатор.

## Fix2 — scoped re-review и итоговая приёмка CF-02, 09.10.2026

Конечный Java/DB снимок: `.superpowers/sdd/2026-10-08-campusflow-implementation/cf02-java-fix2-review.diff`, BASE `968676315ca41044c7d1e0883ab32b5672e3a6e5`, SHA256 `0d05ad168b4b4cf48dcf29d76a74401f94e15538c69eb7f89e796beccab34be7`, 220230 байт, 91 файл. Хеш patch и SHA256 всех текущих файлов независимо совпадают с manifest. От Fix1 изменены ровно шесть файлов: ER, ApiProblemAdvice, migration XML, ApiProblemMvcTest/IT и SchemaIT. Остальная основа не пересматривалась заново без новых изменений.

**Spec compliance: PASS для CF-02 в пределах утверждённого задания основы. Code quality: PASS в пределах конечных проверенных снимков.** Оба Java/DB P2 закрыты, новых подтверждённых замечаний или невыполненных обязательных gates этого среза нет. Контрактный снимок SHA256 `781e1ec5b596c4fc15bc9bd27a3263e0a050c1e1ba7dc67b91ac590c63ed82ff` ранее принят отдельным scoped re-review; его patch bytes и source manifest повторно сверены без изменения исходников. Это не приёмка будущих CF-03…13 бизнес-операций или итогового UI.

### Закрытие замечаний и регрессии

- `ApiProblemAdvice.methodValidation()` явно обрабатывает `HandlerMethodValidationException`. Input violations дают 400 `request.validation` и безопасные fieldErrors; return-value violation направляется в generic 500 без details/fieldErrors. Проверены фактические изменения и реальные MVC tests, включая `@Min(0)` query и invalid return. `review-mvc-red.log` показывает исходный 500 вместо 400; после исправления standalone — 6/6, полноценный Boot MVC — 1/1, без failures/errors/skips. Прямое unit-вызвание handler не подменяет эти регрессии.
- `cf_validate_project()` теперь вызывает `cf_validate_team(v_project.team_id)` после загрузки окончательного Project. Это закрывает Project insert/update путь, включая новый unfinished Project после закрытия. Team validator не вызывает Project validator, поэтому рекурсии не добавлено. Обе проверки остаются deferred и оценивают окончательное состояние одной транзакции; валидные атомарные completion/closure и leadership transfer сохранены. `review-team-red.log` подтвердил успешный запрещённый INSERT прежде; GREEN SchemaIT — 14/14, включая новый commit-side отказ и позитивное закрытие с сохранением COMPLETED archive. ER обновлён в соответствии с кодом.

### Итоговый gate

Независимо прочитаны `target/cf02/full-verify-final.log`, `full-verify-final.exit=0` и конечные Surefire/Failsafe XML. Default Maven verify после обеих fixes завершился **BUILD SUCCESS 09.10.2026 15:11:37 +05:00**. Coordinator подтвердил источник наблюдённого **process exit 0**: wrapper сохранил непосредственный `$?` Maven и завершился тем же кодом; `write_stdin` вернул exit_code 0. Sidecar сохранён по этому наблюдению, код не выведен из текста BUILD SUCCESS. В запуск вошли webapp npm install/build, Java 21.0.12.1, dependency convergence и Checkstyle. Результат: **56 unit + 141 integration tests, 0 failures/errors/skips**. XML отдельно подтверждают standalone MVC 6, real Boot MVC 1, SchemaIT 14, BootstrapIT 2; AccessBoundaryIT и DomainEventsIT также прошли в общем запуске. Предыдущие неудачные runs сохранены как история и не выданы за PASS.

Результаты конечного контрактного среза — api generate/check, tools 9/9, typecheck, UI build, lint и Prettier — подтверждены отдельным [контрактным ревью](CF-02-contract-review.md). Итоговые авторские отчёты прочитаны, но вывод основан также на source/manifest, logs и XML. Новых Maven/npm suites reviewer не запускал; исходники, index, state и очередь не менял.

Границы первоначального обзора сохраняются: SessionGuard, feature endpoints/DTO/transitions, aggregate locks при конкурентных бизнес-записях, outbox delivery и file/notification/dashboard projections реализуются и проверяются назначенными CF-03…13 задачами. Их отсутствие соответствует текущему scope и не выдаётся за рабочие endpoints. Npm advisories не проходили vulnerability triage в этом ревью; количество не является установленной уязвимостью приложения.

Следующий шаг: coordinator может принять и зафиксировать CF-02 по этим конечным снимкам и evidence, затем вести разрешённую очередь. Исправлений по данному review больше нет; после новых source changes прежний PASS не заменяет соответствующую проверку.
