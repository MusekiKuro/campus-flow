# CF-04 — команды, каталог, заявки и приглашения

Обновлено: 11.10.2026, Asia/Almaty. Рабочая копия `/home/museki/Документы/CampusFlow`, ветка `campusflow/implementation`, HEAD `502847ff13c589c8434130306f01a0b0c050b8ee`.

## Статус и владение

**Текущий статус — R4 исправлен и заморожен, независимое scoped review: PASS.** Координаторское ревью `CF-04-review.md` выявило дополнительный P2: optional timestamps сериализуются как null. Прежний scoped PASS v2 закрывает R1–R3, но не R4. По прямому поручению пользователя исправление передано тому же coder; окончательная приёмка не заявляется.

CF-04 явно разрешена пользователем. CF-03 принята общим координатором после независимого ревью и live-интеграции с CF-14; принятые исходники остаются незакоммиченными. Эта сессия выполняет только CF-04; соседняя frontend-сессия — командную часть CF-15. Общие PROJECT_STATE.md/TASKS.md/план не изменяются. CF-05 и CF-08 не начинаются; close/delete/leave/transfer не входят в CF-04.

Архитектура: `/root/cf04_architecture`, planner gpt-6-astra/max. Реализация и повторные правки: `/root/cf04_coder`, именованная роль coder gpt-6-sol/high, fork_turns=none. Независимое ревью: `/root/cf04_review`, reviewer gpt-6.1-sol/ultra, fork_turns=none; завершил v1 после verify56+140: CHANGES REQUESTED,3 P2. Тот же coder завершил fix1 и полный verify56+143; source v2 заморожен, тот же reviewer завершил scoped re-review: PASS, R1–R3 закрыты. Кодеру принадлежат team services/resources/DTO, необходимые repositories, ограниченные domain/access изменения, новые CF-04 changesets/master.xml и связанные Java-тесты. Этот отчёт принадлежит основной сессии. Логи/patch/manifests — `target/cf04`.

## Baseline до начала изменений

Сверены состояние/очередь, CF-04 план, спецификация/модель/канонический контракт и отчёт CF-03↔CF-14. `git status --short` подтверждает прежний незавершённый Git diff CF-03/CF-14; отсутствие их в HEAD не означает непринятую реализацию.

Сохранены **209 записей** Java production/test/Liquibase, включая untracked и **8 удалённых файлов**: `target/cf04/baseline-manifest.json`, SHA256 `54bb6a840fa3eaee64cdd8116e304e7e8d935e600209bfcbca50c27e091e7ce6`. Копии present-файлов — `target/cf04/baseline/`; git status — `baseline-git-status.txt`; прежний tracked HEAD diff — `baseline-head.diff`. Manifest и снимок зафиксированы до запуска coder, команда завершилась exit0. Итоговый CF-04 patch строится относительно этого снимка, а не HEAD. Существующие миграции не переписывать.

## Сверка границ перед реализацией

| Интерфейс / задача             | Требование и решение                                                                                                                                                      |
| ------------------------------ | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| CF-03 ↔ CF-04, User/роль       | Сохранить ROLE_ADMIN→User в CF-03, использовать Team→User в CF-04; свежая роль/доступность после ожидания. Проверить реальную гонку.                                      |
| CF-04 ↔ CF-05, состав          | Принятие создаёт только TeamMember/MEMBER. ProjectMember и project access автоматически не появляются.                                                                    |
| CF-04 ↔ CF-08, lifecycle       | Только создание/чтение/правки/вступление. Ни лидерский delete, ни close/leave/transfer сейчас не реализуются.                                                             |
| CF-04 ↔ CF-15, HTTP            | Canonical TeamDTO/TeamCardDTO/MembershipRequestDTO и endpoints; контракт/frontend/generated не менять. Нужные уточнения перечислить координатору.                         |
| PENDING, текущая БД ↔ CF-04    | Исходный unique index содержит kind и разрешает встречные ожидания; нужен новый changeset для одной записи на team–student независимо kind.                               |
| План CF-04 ↔ собственные тесты | RED для one leader, multiteam isolation, catalog privacy, consent/no project access и concurrent accept. GREEN и полный PostgreSQL verify относятся к итоговому snapshot. |

Применён subagent-driven-development; по прямому поручению пользователя общий ledger/plan, новая worktree и commits не создаются, состояние ведётся здесь, evidence — target/cf04. Промежуточного повторного утверждения B/C/D не требуется.

## Проверки и следующий шаг

Актуально: fix1 финальный verify exit0 (56 unit +143 PostgreSQL IT, из них24 CF-04), source freeze и baseline→final patch v2 сохранены. Независимый reviewer завершил повторную проверку: PASS, R1–R3 закрыты, новых findings нет. Подробные команды и история ниже. Некоторые поисковые команды завершались exit1/2 из-за отсутствующих AGENTS.md/предположенного PageEnvelope.java и glob *.sql; это не ошибки сборки. Фактические DTO/helpers и XML migrations используются после поиска.

Далее: общий координатор принимает frozen v2 и выполняет интеграцию с CF-15. Исполнительские изменения и независимое ревью CF-04 завершены; интеграция/общая приёмка этой сессией не объявляются. Постоянная demo DB/чужие процессы не затрагиваются. Задача не объявляется done и общая очередь не закрывается.

## Архитектурные уточнения по спецификации и текущему контракту

Planner подтвердил: Team join/accept без создания ProjectMember не изменяет состав или доступ проектов, поэтому наличие SUBMITTED/REVIEW/COMPLETED само по себе не запрещает вступление. Проверяются существование и открытость Team, текущие полномочия и доступность пользователей; проектные записи, состав и snapshots остаются неизменными. Общий запрет вступления при любом frozen project не добавляется.

Canonical UserSummaryDTO содержит только id/firstName/lastName. Существующий UserPublicDTO включает preferredLocale/version и для вложенных student/initiator/user не подходит. TeamCardDTO содержит только перечисленные контрактом поля; categoryNames локализуются по текущему profile langKey без нового locale query. Поиск не должен раскрывать закрытые project title/description/ID/contact даже косвенным совпадением карточки.

Замечание координатору/CF-15: InviteRequest принимает userId, но canonical OpenAPI не содержит endpoint поиска доступных студентов. CF-04 не расширяет контракт и не создаёт такой endpoint самовольно; сценарий выбора адресата требует отдельного решения координатора. Само приглашение по известному userId входит в текущий согласованный контракт.

## Согласованный протокол блокировок CF-04

Для существующей команды: Team FOR UPDATE → участвующие User по возрастанию id → свежая проверка role/enabled/deleted, текущего TeamMember/request/version → изменение. CF-03 берёт ROLE_ADMIN→target User и не захватывает Team; обратного порядка CF-04 не вводит.

Для создания выбран буквальный Team→User: INSERT новой Team с name/description и NULL nullable audit User FK → собственная Team заблокирована созданием → User FOR UPDATE → свежая проверка STUDENT/доступности → заполнение audit и INSERT ровно одного LEADER → flush/commit. Planner подтвердил по фактической схеме: deferred invariant допускает промежуточное отсутствие лидера внутри транзакции, actor в PrePersist автоматически не заполняется; не переключать constraints в immediate до LEADER. Отказ откатывает всю новую Team. Это избегает upgrade KEY SHARE→FOR UPDATE от audit FK при параллельном create. Финальная version может быть1 после audit UPDATE; контракт требует только неотрицательную фактическую версию.

Если ADMIN сменил роль первым, вступление/создание повторно читает роль после User lock и отказывает. Если членство сохранилось первым, ADMIN после ожидания видит связь и отклоняет смену роли. Проверить обе очередности реальным PostgreSQL-тестом.

Новый PENDING unique index не должен молча удалять/отменять прежние встречные записи: при наличии такого legacy data миграция останавливается и требует явного решения координатора. Автоматическое исправление пользовательских решений не добавляется; постоянная БД не мигрируется этой сессией.

## Уточнённые доступ и каталог

Team list/detail/roster используют единый scope: действующий TeamMember, текущий MENTOR с назначенным неудалённым проектом команды либо ADMIN. Постороннему доступна только минимальная карточка; каталог требует сессии для всех ролей. Membership requests видны инициатору, адресату либо текущему лидеру; ADMIN не получает общий список вопреки контракту. Видимый request с запрещённым действием →403, невидимый объект →404, чужой фильтр списка →пустой список.

REJECT/CANCEL требуют текущего доступного актора; доступность/STUDENT адресата обязательна при принятии, но не блокирует лидеру отмену своего/отклонение входящего ожидания после смены роли адресата. Встречное PENDING даёт409, а не автоматическое согласие. Терминальные решения и неверные версии дают409 без переписывания истории.

memberNames/count отражают каждое активное членство, включая одинаковые имена; блокировка User сама по себе не завершает TeamMember. Неактивные категории существующих проектов остаются в B5 агрегации. Search — буквальный case-insensitive substring по разрешённым полям name/member/category/mentor, категории могут совпадать по всем3языкам; %/_ не служат wildcard. Default page0/size20, max100, устойчивый порядок, фильтр перед pagination.

Дополнительные контрактные уточнения координатору: MembershipRequestDTO содержит teamId без teamName, отдельного TeamCard по ID нет; приглашённый пока не может получать TeamDTO детали и должен разрешать имя через каталог. Не добавлять поля/endpoints и не открывать admin user-list для обхода. Локализация categoryNames по профилю реализуема без нового query, но её полезно описать в контракте.

## Первый RED — missing feature compile

`JAVA_HOME="$PWD/.tools/jdk21" PATH="$PWD/.tools/jdk21/bin:$PATH" ./mvnw -ntp -P '!webapp' -Dit.test=TeamIT,MembershipRequestIT verify` → `target/cf04/red-initial.log/.exit`, сообщён исполнителем **exit1 testCompile**: TeamService/MembershipRequestService ещё отсутствовали. Это missing-feature compilation failure, **не выполнение бизнес-assertions**. После добавления реализации ожидаются реальные PostgreSQL IT; последующие команды включают также `.tools/node24/bin` в PATH.

Первый `docker info` внутри sandbox завершился snap-confine/AppArmor отказом. Исполнитель проверяет Docker фактической разрешённой эскалацией; отсутствие Docker из sandbox-ошибки не выводится.

## Первые runtime-проверки

- `green1.log/.exit`: наблюдён exit1 testCompile, missing import MembershipRequestStatus в новом тесте; исполнитель исправил локально.
- `green2.log/.exit`: наблюдён exit1, 56 unit/20 errors из-за Mockito self-attach внутри sandbox. Это инфраструктурный отказ до CF-04 PostgreSQL проверок, не 20 бизнес-дефектов.
- Исполнитель фактически проверил Docker через разрешённый escalated `docker info`: Server29.8.0, не предположение по наличию бинарника.
- Escalated `./mvnw -ntp -P '!webapp' -Dtest=TechnicalStructureTest -Dit.test=TeamIT,MembershipRequestIT verify` → `target/cf04/it1.log/.exit`, независимо прочитан **exit0**, ArchUnit1/1 + CF-04 IT4/4, Checkstyle0. Реальный PostgreSQL18.6/Testcontainers. Это первоначальное smoke-покрытие, не финальный набор критериев.

Далее coder добавляет конкретные catalog/search/privacy/scope и PostgreSQL concurrency проверки. Полный verify ещё не выполнялся; готовность/приёмка не заявляются.

## Бизнес-RED → GREEN: каталог и scope

`red-policy.log/.exit`: независимо прочитан **exit1**, TeamIT4 tests/2 errors. `.findFirst()` не находил Team при поиске по разрешённой категории/участнику; назначенный наставник получал resource.notFound при detail. Исполнитель подтвердил: fixtures/schema/transaction ошибок не было, падения вызваны отсутствующей search/scope реализацией.

После изменения этих правил `it2.log/.exit`: **exit0**, TeamIT4 + MembershipRequestIT2, ArchUnit1, failures/errors/skips0. Это meaningful RED→GREEN для названных требований. Новые terminal-role/DTO/history и concurrency тесты добавляются отдельно; финальным полным verify этот ранний прогон не является.

## Промежуточные PostgreSQL проверки и гонки

Независимо прочитаны сводки и exits:

| Лог/exit в target/cf04 | Проверки                                                      | Результат                                               |
| ---------------------- | ------------------------------------------------------------- | ------------------------------------------------------- |
| it3                    | ArchUnit1 + TeamIT4 + MembershipRequestIT7                    | exit0, failures/errors/skips0, Checkstyle0              |
| it4                    | ArchUnit1 + TeamIT4 + MembershipRequestIT9                    | exit0, failures/errors/skips0, Checkstyle0              |
| it5                    | ArchUnit1 + TeamIT4 + MembershipRequestIT9 + TeamAdminRaceIT3 | exit0, 16 CF-04 IT, failures/errors/skips0, Checkstyle0 |

По результатам исполнителя: PostgreSQL18.6 `pg_stat_activity.wait_event_type='Lock'` детерминированно подтверждает двух ожидающих конкурентов для double-accept/accept-cancel. Проверены обе очередности Team→User против реального CF-03 ADMIN PUT, заранее прогретый JPA L1 и rollback создаваемой Team, если роль изменилась до User lock. Это реальные DB-транзакции, не mocks блокировки.

Следующий шаг — финальные HTTP route/exact-shape и pagination/closed/member-count проверки, затем полный verify без webapp. Эти промежуточные прогоны не заменяют проверку конечной версии.

## Итоговый verify и frozen review v1

`JAVA_HOME="$PWD/.tools/jdk21" PATH="$PWD/.tools/jdk21/bin:$PWD/.tools/node24/bin:$PATH" ./mvnw -ntp -P '!webapp' verify` → `target/cf04/full-verify.log/.exit`: **exit0**, 56 unit +140 PostgreSQL IT, failures/errors/skips0, Checkstyle0, BUILD SUCCESS; 10.10.2026 21:44:38 +05:00. Основная сессия независимо прочитала exit/лог и XML только классов фактического запуска.

Сохранены XML 34 классов: `target/cf04/final-run-xml-v1`, сводка `final-run-summary-v1.json`. В CF-04 четыре IT класса, всего21 тест; итог включает прежние CF-03/CF-02 проверки. Полная хронология точных команд и exits: `target/cf04/commands.md` (прочитана основной сессией). Итоговый scoped diffcheck exit0 по отчёту coder; существующие changesets независимо сверены с baseline, drift0.

Coder объявил source freeze. **14 изменённых/новых файлов** относительно сохранённого baseline, а не HEAD. Полный manifest 221 записей с baseline/final SHA256 и deleted: `target/cf04/review-manifest-v1.json`, SHA256 `79951d11522a8e0b988d5ff7fca144aa2a6c6146e2d3f350d95b2584c875d66b`. Snapshot — `review-snapshot-v1`; **baseline→final patch** — `target/cf04/review-v1.patch`, SHA256 `813a97d083fbc4f41034e8c7c698200854fbb430ef2f76e678f82f10bfddfd4b`.

| Файл CF-04                                                                   | Изменение | SHA256 final                                                       |
| ---------------------------------------------------------------------------- | --------- | ------------------------------------------------------------------ |
| `src/main/java/com/campusflow/team/MembershipRequestResource.java`           | added     | `137a829eda7e5c06533dc213a29c9cf3dc6f461f182c5df8126453a3a4b863a8` |
| `src/main/java/com/campusflow/team/MembershipRequestService.java`            | added     | `99cbbc82fc0af06c83e22c7840d9c62241f7318b39ca646e0c5a1e2c769bba1a` |
| `src/main/java/com/campusflow/team/TeamCardDTO.java`                         | added     | `8a30cdb68a801ad029e5044ec73af0be25506e09fad573e38d94c346a5e921e9` |
| `src/main/java/com/campusflow/team/TeamDtos.java`                            | added     | `281debd1be596458a4f75ddbfbb42e7e8bb34004b2b4760da1896ff6f1231aa5` |
| `src/main/java/com/campusflow/team/TeamResource.java`                        | added     | `368f7aa9a073a432658bb89e62e3bd3e35f608fef0864eca4754fecac58f0ca5` |
| `src/main/java/com/campusflow/team/TeamService.java`                         | added     | `59b3db508cf5727502941126cceacac4f66a74866bd3cd2f4021876939982d0f` |
| `src/main/resources/config/liquibase/changelog/20261010000100_cf04_team.xml` | added     | `403e661b9f1eef4acbf9d76f5b68d78cfeb9190e3509f813e6fa7b5f2b2e3072` |
| `src/main/resources/config/liquibase/master.xml`                             | modified  | `0bae535627c76f18b624de3df6018d747adb6fd608d7a630eb825377bbefa360` |
| `src/test/java/com/campusflow/TechnicalStructureTest.java`                   | modified  | `772fe250202d8a9831843b77a43b8e020abe5123d9ca34f37f78902c4882b8e4` |
| `src/test/java/com/campusflow/team/MembershipRequestIT.java`                 | added     | `491f8288adaacaca6e2e132d083c1e928590efb1fb99afd79dc7cd90e38f82b2` |
| `src/test/java/com/campusflow/team/TeamAdminRaceIT.java`                     | added     | `31ba8df1178ecf9b094cd5a3171315353aec7fb281005c12171609eaf282eff9` |
| `src/test/java/com/campusflow/team/TeamIT.java`                              | added     | `ae7ff16977734b899cf39d0cb09b8bf828e4df82a122d2d157779a7150519643` |
| `src/test/java/com/campusflow/team/TeamResourceIT.java`                      | added     | `40377adeb801605fcf00b18e4062561b9f8bdb8959f2fc3aabb84d9ca743efc2` |
| `src/test/java/com/campusflow/team/TeamTestSupport.java`                     | added     | `4d7cc73a44b5c4120e8a2e827a8fd96a812734c8e85878e2148b245c5d677572` |

Основная сессия просканировала 46 CF-04 logs/final XML на JWT и JSON credential values без вывода значений; файлов с совпадениями: 0. Результат: `target/cf04/secret-scan-v1.json`. Следующий шаг — независимое ревью замороженного patch на требования и качество; CF-04 пока не принята.

## Независимое ревью v1 — промежуточные кандидаты

Reviewer подтвердил совпадение всех221 baseline/snapshot/current записей. До итогового verdict обнаружены два кандидата: create не заполняет Team.created_by_user_id/updated_by_user_id после User lock; decide/cancel дают403 полностью невидимому outsider request вместо404, различая существующий ID от отсутствующего. Проверка остальных путей, включая обязательный expectedVersion, продолжается. Это ещё не полный список/итоговый verdict; source freeze не снят, coder не возобновлён. После полного отчёта подтверждённые замечания исправляет тот же `/root/cf04_coder`.

Reviewer отдельно проверил candidate expectedVersion на фактических compiled DTO и Jackson3.1.5: FAIL_ON_NULL_FOR_PRIMITIVES=true; missing/null TeamUpdateRequest/MembershipDecisionRequest/VersionedRequest дают MismatchedInputException, explicit0 допустим. Предположение о default0 при пропущенном поле **не подтвердилось**, DTO по этой причине не меняются. Основная сессия проверила audit/visibility по исходникам, оба кандидата воспроизводятся на соответствующих путях. Итоговый пакет замечаний ещё ожидается; source v1 неизменен.

Reviewer подтвердил третий P2: requireStudent выдаёт401 session.invalid актуальному enabled ADMIN/MENTOR при запрещённом студентском действии. Это не недействительная сессия и должно давать403; frontend трактует401 как logout. Основная сессия сверила requireStudent и подтвердила раннюю проверку. В исправлении сохранить401 для blocked/deleted/stale Actor и403 для актуальной роли без полномочий.

Отдельно рассмотрено приглашение, автор которого после отправки заблокирован: блокировка запрещает действия самого пользователя, но сохраняет TeamMember/LEADER и ранее выраженное согласие. ACCEPT выполняет доступный STUDENT-адресат. Автоматический отзыв такого приглашения не описан; **не добавляется как новое правило** и не считается четвёртым defect. Текущая реализация допускает такое принятие при сохраняющемся лидерстве инициатора; отдельного runtime теста именно blocked-initiator сценария пока нет. Если координатору потребуется отзыв прежних приглашений при блокировке автора, это отдельное явное уточнение поведения. Смена действующего лидера уже проверяется при ACCEPT.

## Итог review v1 — CHANGES REQUESTED, одна волна fix1

Полный финальный verdict: `target/cf04/review-v1.md`. Три подтверждённых **P2**: R1 отсутствует Team creator/updater audit; R2 private request существование раскрывается403 vs404; R3 текущие ADMIN/MENTOR получают401 вместо403 и рискуют потерять исправную клиентскую сессию. Других блокирующих findings нет. Reviewer подтвердил221 hashes до/после, patch14files и full verify56+140. ExpectedVersion гипотеза снята runtime probe, blocked-inviter не является finding.

Основная сессия проверила конкретные source paths и передала все3 замечания одной волной тому же `/root/cf04_coder` gpt-6-sol/high. Source freeze v1 снят только для адресных исправлений; v1 manifest/snapshot/patch не переписываются. Исправления: audit после User lock; единый request visibility до action/version/state errors с повторной проверкой после locks; fresh account check отделён от forbidden role. Требуемые regressions: сохранённый audit/rollback; unknown/invisible404 против visible403, ADMIN без override; HTTP current ADMIN/MENTOR forbidden при продолжающем работать JWT, stale/blocked401.

Поручено также расширить уже существующий acceptance/noProjectMember/noaccess тест SUBMITTED на REVIEW/COMPLETED без нового production поведения. Это завершает ранее предусмотренное покрытие применимых project freezes. Новый полный verify, отдельные `fix1-*` logs/exits и commands, проверка секретов → новый freeze/manifest/patch → scoped review только fixes и новых regressions. До этого CF-04 не принята, предыдущий успешный verify не удостоверяет новую версию.

Fix1 regressions R1–R3 и REVIEW/COMPLETED fixtures добавлены. Первый escalated RED запуск **не стартовал**: automatic approval review завершился по таймауту, а не policy rejection. Maven exit code и test result для этой попытки отсутствуют; фиктивный exit не присваивается. Исполнитель повторяет тот же scoped запуск один раз. При реальном отказе необходимо сохранить stated reason и ограничения; успешных проверок до их фактического выполнения не заявлять.

## Fix1 meaningful RED

Повтор после approval timeout запустился. `JAVA_HOME="$PWD/.tools/jdk21" PATH="$PWD/.tools/jdk21/bin:$PWD/.tools/node24/bin:$PATH" ./mvnw -ntp -P '!webapp' -Dtest=TechnicalStructureTest -Dit.test=TeamIT,MembershipRequestIT,TeamResourceIT verify` → `target/cf04/fix1-red.log/.exit`, **exit1**. Независимо прочитана сводка19 IT/5 failures/0 errors/skips. По подтверждению исполнителя assertions соответствуют R1–R3: Team audit NULL вместо actor ID; outsider cancel403 вместо404; visible MEMBER update/invite404 вместо403; актуальный ADMIN/MENTOR create401 вместо403; invisible request decision403 вместо404. REVIEW/COMPLETED fixtures и остальные сценарии прошли. Это фактический бизнес-RED, не compilation/approval/fixture failure.

Coder выполняет адресные изменения этих веток. После них нужны covering GREEN и финальный полный verify; source v2 ещё не заморожен.

## Fix1 GREEN, полный verify и frozen review v2 — 11.10.2026

Тот же coder завершил R1–R3. Team audit заполняется после User lock и свежей проверки роли; request visibility проверяется до action/version/state ошибок; актуальный enabled non-STUDENT получает403, недействительный/заблокированный actor —401. Visible MEMBER без лидерских полномочий получает403, outsider —404. Добавлены HTTP regressions, audit/rollback/version assertions, acceptance при SUBMITTED/REVIEW/COMPLETED без ProjectMember и лишнего доступа.

`fix1-green.log/.exit`: exit0, ArchUnit1 +24 CF-04 IT. После него добавлены две узкие assertions; их проверяет последующий полный запуск.

Финальная команда: `JAVA_HOME="$PWD/.tools/jdk21" PATH="$PWD/.tools/jdk21/bin:$PWD/.tools/node24/bin:$PATH" ./mvnw -ntp -P '!webapp' verify` → `target/cf04/fix1-full-verify.log/.exit`: **exit0**, **56 unit +143 PostgreSQL IT**, failures/errors/skips0, Checkstyle0, BUILD SUCCESS, завершён10.10.2026 22:17:34 +05:00. Основная сессия прочитала фактический exit, сводки лога и XML34 классов данного запуска; копии `final-run-xml-v2`, сводка `final-run-summary-v2.json`. CF-04: MembershipRequestIT9, TeamAdminRaceIT5, TeamIT6, TeamResourceIT4. Точные команды всех запусков и exits — `target/cf04/commands.md`.

При возобновлении11.10.2026 проверены221 записи: относительно v1 изменены ровно5 ожидаемых файлов (два service и три IT), остальные216 неизменны; исходники имеют mtime раньше завершения final verify. Новых изменений после freeze не обнаружено. Существующие changesets неизменны. Команда подготовки/проверки артефактов завершилась exit0. Включены untracked и прежние удаления; CF-04 новых удалений не добавляет. Полный CF-04 diff относительно baseline по-прежнему14 файлов.

| Артефакт target/cf04               | SHA256                                                             |
| ---------------------------------- | ------------------------------------------------------------------ |
| `review-manifest-v2.json`          | `e98de04139df07e89f5aa15fcae5f426f725014b47d2623e3b0e208bff997b8d` |
| `review-v2.patch` (baseline→final) | `3808f9b9926ccabfa248de7ca79fdb7ef1feb2564ff896a1fd117724aaba93d1` |
| `review-fix1.patch` (v1→v2)        | `f0b7de23c73cc9ce134f608fbe6c8edd860d6082ad48c0d22694e32bac68cdf7` |

Снимок: `review-snapshot-v2`. V1 и baseline сохранены неизменными. `secret-scan-v2.json`: CF-04 logs и final XML проверены на JWT и JSON credential values; matching files0, значения не выводились. Независимому reviewer переданы immutable v2 артефакты для узкой проверки R1–R3; результат ещё ожидается. CF-04 не объявлена done, общая интеграция остаётся координатору.

### Точный итоговый состав v2

| Файл                                                                         | Изменение относительно baseline | SHA256 final                                                       |
| ---------------------------------------------------------------------------- | ------------------------------- | ------------------------------------------------------------------ |
| `src/main/java/com/campusflow/team/MembershipRequestResource.java`           | added                           | `137a829eda7e5c06533dc213a29c9cf3dc6f461f182c5df8126453a3a4b863a8` |
| `src/main/java/com/campusflow/team/MembershipRequestService.java`            | added                           | `3388c1fe911c39c971fda136e54a93988912137516ebafce9ef582055d7a9255` |
| `src/main/java/com/campusflow/team/TeamCardDTO.java`                         | added                           | `8a30cdb68a801ad029e5044ec73af0be25506e09fad573e38d94c346a5e921e9` |
| `src/main/java/com/campusflow/team/TeamDtos.java`                            | added                           | `281debd1be596458a4f75ddbfbb42e7e8bb34004b2b4760da1896ff6f1231aa5` |
| `src/main/java/com/campusflow/team/TeamResource.java`                        | added                           | `368f7aa9a073a432658bb89e62e3bd3e35f608fef0864eca4754fecac58f0ca5` |
| `src/main/java/com/campusflow/team/TeamService.java`                         | added                           | `171b960daea13042bfabd6c9cbac6dc1b8878d63a24779d39fed31eaf78b1a32` |
| `src/main/resources/config/liquibase/changelog/20261010000100_cf04_team.xml` | added                           | `403e661b9f1eef4acbf9d76f5b68d78cfeb9190e3509f813e6fa7b5f2b2e3072` |
| `src/main/resources/config/liquibase/master.xml`                             | modified                        | `0bae535627c76f18b624de3df6018d747adb6fd608d7a630eb825377bbefa360` |
| `src/test/java/com/campusflow/TechnicalStructureTest.java`                   | modified                        | `772fe250202d8a9831843b77a43b8e020abe5123d9ca34f37f78902c4882b8e4` |
| `src/test/java/com/campusflow/team/MembershipRequestIT.java`                 | added                           | `54c46125354203cf373c5a20d730ea4491c8b30b09cadf6a8e746ff92566d485` |
| `src/test/java/com/campusflow/team/TeamAdminRaceIT.java`                     | added                           | `31ba8df1178ecf9b094cd5a3171315353aec7fb281005c12171609eaf282eff9` |
| `src/test/java/com/campusflow/team/TeamIT.java`                              | added                           | `3b99ddaef0ef5d15acd9c1c1e10b8d4c3f818d8e6683c9ed11871be9cb8a4ec1` |
| `src/test/java/com/campusflow/team/TeamResourceIT.java`                      | added                           | `e97bdfbc272390cc179bb1e1d26d30673cc78ae849cff895531f3ddaf1f87a8b` |
| `src/test/java/com/campusflow/team/TeamTestSupport.java`                     | added                           | `4d7cc73a44b5c4120e8a2e827a8fd96a812734c8e85878e2148b245c5d677572` |

## Передача координатору — 11.10.2026

**Независимое scoped review v2: PASS.** Отчёт `target/cf04/review-v2.md`; R1–R3 закрыты, новых обоснованных замечаний нет. Reviewer прочитал итоговые результаты56 unit +143 PostgreSQL IT (24 CF-04), проверил regressions и hashes до/после. Основная сессия прочитала verdict и повторно сверила все221 записи с manifest v2: drift0, HEAD прежний; команда exit0. Результат `target/cf04/handoff-verification.json`. Исходники после freeze не менялись. Полный Maven verify после исправлений уже выполнен; без новых изменений повторно не запускался.

Готово к приёмке: создание с одним LEADER и audit; scoped чтение/правки/многокомандность; приватный TeamCard/search по контракту; заявки/приглашения с раздельным согласием, одной PENDING на пару, отменой, версиями и историей; Team→User с актуальными полномочиями; вступление без ProjectMember/project access. Реальные PostgreSQL IT покрывают конкурирующее принятие/отмену, обе очередности вступления и создания против ADMIN смены роли, а также SUBMITTED/REVIEW/COMPLETED. Коммитов нет, постоянная demo-БД не изменялась, frontend/common queue/канонический OpenAPI этой сессией не редактировались.

Остатки для координатора:

- Интеграция с CF-15 и live UI проверка в этой сессии не выполнялись. Общую CF-04 приёмку/done устанавливает координатор.
- Контракт не предоставляет eligible-student lookup для InviteRequest.userId и TeamCard-by-ID/teamName для MembershipRequestDTO. Нужное UX/API решение и описание profile-locale categoryNames перечислены выше; новых полей/endpoints не добавлено.
- Новая миграция намеренно не исправляет прежние встречные PENDING автоматически. Если такие данные есть, перед применением требуется явное решение; постоянная БД не проверялась и не мигрировалась.
- Close/delete/leave/transfer остаются CF-08, проектный состав — CF-05. Заблокированный автор приглашения не отзывает прежнее согласие автоматически при сохранённом лидерстве; отдельный runtime blocked-initiator case не запускался, согласованное толкование сохранено.

Следующий точный шаг: координатор сверяет `review-manifest-v2.json` с текущей рабочей копией, принимает `review-v2.patch` относительно сохранённого baseline и проводит интеграцию CF-04↔CF-15. Общие PROJECT_STATE.md/TASKS.md/план не изменены этой сессией; очередь не закрывается.

## CF04-R4 — отдельная волна от переданного v2

Прочитан `docs/implementation/CF-04-review.md`, замечание независимо сверено с `TeamDtos.java`, прежними assertions и canonical схемами Instant/TeamDTO/MembershipRequestDTO. Optional `closedAt`/`decidedAt` отсутствуют при отсутствии значения; при наличии — строка ISO UTC date-time, не null. Входные DTO/global Jackson/контракт/generated не изменяются.

До запуска прежнего `/root/cf04_coder` проверены221 записи v2: drift0, HEAD502847f; `target/cf04/r4-start-check.json`, команда exit0. V2 manifest/patch/snapshot сохранены неизменными и являются baseline этой отдельной коррекции. Coder владеет только TeamDtos.java и относящимися Java tests, evidence r4-*; основная сессия ведёт этот report и готовит manifest/patch. Назначены HTTP regressions OPEN Team, PENDING JOIN/INVITATION, решённая заявка и populated closedAt без реализации CF-08; фактические JSON сверяются с каноническими схемами. R1–R3 повторно не открываются без конкретной регрессии.

После RED→GREEN и необходимых PostgreSQL/Java проверок конечной версии: freeze, точный v2→R4 patch, новый manifest с untracked/deletions, scoped независимое ревью R4. Общие документы/frontend/чужие процессы не затрагиваются, commits/CF-05 не разрешены.

R4 RED независимо прочитан: `JAVA_HOME="$PWD/.tools/jdk21" PATH="$PWD/.tools/jdk21/bin:$PWD/.tools/node24/bin:$PATH" ./mvnw -ntp -P '!webapp' -Dtest=TechnicalStructureTest -Dit.test=TeamResourceIT,MembershipRequestIT verify` → `r4-red.log/.exit`, exit1, ArchUnit1 pass;14IT/5failures/0errors/skips. Четыре failures воспроизводят null optional timestamp/exact-field mismatch; пятый — новый closed-team test fixture с leaderId:null, который canonical validator корректно отверг. Fixture исправлена на конкретный исторический ID; пять failures не выдаются за пять business-R4 дефектов.

В production внесены только два component-level `@JsonInclude(NON_NULL)` для закрытия R4. Тестовый helper читает реальные OpenAPI schemas и проверяет применимые $ref, required, additionalProperties, types, minimum, enum и UTC date-time; новые зависимости не вводились. ClosedAt проверяется через test-only HTTP controller и обычный configured Jackson; CF-08 production endpoint/workflow не добавлялся. Ожидается окончательный freeze после проверки точного значения timestamp.

## R4 — проверки конечной версии и freeze v3

Тот же coder завершил исправление и остановил запись исходников. Минимальная production правка — только две field-level `@JsonInclude(JsonInclude.Include.NON_NULL)` у `TeamDTO.closedAt`/`MembershipRequestDTO.decidedAt`. Глобальный Jackson, input DTO, canonical OpenAPI/generated types, dependencies, services, migrations не изменены. Новые тесты используют обычный HTTP/Jackson и канонические схемы; заполненный closedAt сравнивается с точным Instant фикстуры.

Все команды запускались из корня с `JAVA_HOME="$PWD/.tools/jdk21" PATH="$PWD/.tools/jdk21/bin:$PWD/.tools/node24/bin:$PATH" ./mvnw -ntp -P '!webapp'`:

| Аргументы после общих                                                               | Лог/exit в target/cf04      | Наблюдённый результат                                                                          |
| ----------------------------------------------------------------------------------- | --------------------------- | ---------------------------------------------------------------------------------------------- |
| `-Dtest=TechnicalStructureTest -Dit.test=TeamResourceIT,MembershipRequestIT verify` | `r4-red.log/.exit`          | exit1, ArchUnit1,14IT/5failures (4R4+1fixture),0errors/skips                                   |
| `-Dit.test=TeamIT,MembershipRequestIT,TeamAdminRaceIT,TeamResourceIT verify`        | `r4-final.log/.exit`        | exit0,56unit+25PostgreSQLIT,0failures/errors/skips,Checkstyle0                                 |
| `-Dit.test=TeamResourceIT verify`                                                   | `r4-closed-value.log/.exit` | exit0 после последней exact-value assertion,56unit+5HTTP IT,0failures/errors/skips,Checkstyle0 |

Основная сессия независимо прочитала exits/логовые счётчики и сверила XML по классам. `r4-verification-summary.json` разделяет два успешных запуска; `r4-final-xml` содержит последние XML каждого класса (unit/TeamResourceIT из последнего запуска; остальные3CF04IT — из r4-final). Суммы двух запусков не складываются. Остальной полный PostgreSQL suite повторно не запускался: production изменение ограничено двумя response annotations, все затронутые CF04IT и unit пройдены. Прежние56+143 остаются историческими доказательствами v2, не выдаются за запуск R4.

`secret-scan-v3.json`: совпадений JWT/JSON credential values в r4 logs/latest XML нет, значения не выводились. Подготовка snapshot/manifest/patch завершилась exit0. Новый manifest содержит222 записи, включая новый test helper и8 прежних удалений. Изменения от переданного v2 — ровно4 файла, прочие218 записей совпадают; CF04-R4 удалений не добавляет.

| Артефакт target/cf04                                                 | SHA256                                                             |
| -------------------------------------------------------------------- | ------------------------------------------------------------------ |
| `review-r4.patch` — точный v2→R4 patch                               | `64486f8e3257da270a1f53bb3dba3774ac0d424839436592c899a994e98b45ad` |
| `review-manifest-v3.json` — v2/final hashes, statuses, changed paths | `f8343391a8e3517e5fc9714d8b14406fad221aafaeb40f17385daff45a33d43d` |

Baseline этой коррекции — неизменный review-manifest-v2.json SHA256 `e98de04139df07e89f5aa15fcae5f426f725014b47d2623e3b0e208bff997b8d`; snapshot конечной версии — `review-snapshot-v3`. V1/v2 и исходный baseline не переписывались. Передано прежнему независимому reviewer на scoped R4; R1–R3 без регрессии не переоткрываются.

| Точный изменённый файл R4                                            | Изменение от v2 | SHA256 final                                                       |
| -------------------------------------------------------------------- | --------------- | ------------------------------------------------------------------ |
| `src/main/java/com/campusflow/team/TeamDtos.java`                    | modified        | `925c40e71323ccef3b2c24d2dd834008bded99be524942d4836475f0b9071a53` |
| `src/test/java/com/campusflow/team/CanonicalTeamResponseSchema.java` | added           | `edf8ad8492d66662a4e22006f9a2f1d3af5e4ab7552a6e43687d2d014545fdeb` |
| `src/test/java/com/campusflow/team/MembershipRequestIT.java`         | modified        | `329f0d674d3693cff0d849ddafd182aef65ec231352ac16e38e6ae87bd0ffce5` |
| `src/test/java/com/campusflow/team/TeamResourceIT.java`              | modified        | `6472a414647065dd280c0f53de55e5132792fc17e0fc42cb93d760af2929c814` |

## R4 — передача после независимого ревью

`target/cf04/review-r4.md`: **PASS**, R4 устранён, новых подтверждённых findings и регрессий R1–R3 в patch нет. Reviewer независимо сверил patch, все222 hash/status записи до/после, реальный canonical contract, HTTP assertions и оба финальных запуска. Основная сессия прочитала отчёт и снова проверила manifest: drift0, команда exit0; `target/cf04/r4-handoff-verification.json`. После freeze исходники не менялись.

Исполнительский результат R4 готов к приёмке координатором. Применять/сверять именно `review-r4.patch` от переданного v2 и `review-manifest-v3.json`; старый baseline→v2 patch не включает R4. Общий CF-04-review.md этой сессией не переписывался — координатор может закрыть R4 на основании отдельного scoped verdict. Общий done/очередь/интеграция остаются координатору. Frontend, PROJECT_STATE.md, TASKS.md, общий план, canonical/generated, постоянная БД и чужие процессы не менялись; коммитов нет, CF-05 не начиналась.

Ограничение раннего evidence R4: до сохранённого business-RED был первый запуск той же RED-команды с testCompile ошибкой generic AssertJ assertion в новом helper. Исполнитель сообщил наблюдённый exit1, однако отдельный исходный log/.exit не сохранился: r4-red файлы перезаписаны повторным запуском. Основная сессия не может независимо перечитать первоначальный output и не реконструирует его. Сохранённые RED и оба успешных финальных запуска имеют собственные фактические logs/exits; это ограничение ранней попытки не меняет подтверждённый финальный результат.
