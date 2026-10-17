# CF-04 — актуальное узкое ревью CF04-R4, версия v3

11.10.2026, Asia/Almaty. Reviewer `gpt-6.1-sol/ultra`; рабочая копия `/home/museki/Документы/CampusFlow`. **CF04-R4: ADDRESSED. Требования R4: PASS. Качество изменения R4: PASS.** Новых подтверждённых findings в четырёх изменённых путях и связанных границах сериализации нет. Это заключение только о R4; полный обзор CF-04 и интеграция CF-15 заново не выполнялись. Исторический R4 blocker ниже закрыт этим заключением.

Версия: **v3**; SHA-256 manifest: `f8343391a8e3517e5fc9714d8b14406fad221aafaeb40f17385daff45a33d43d`; SHA-256 R4 patch: `64486f8e3257da270a1f53bb3dba3774ac0d424839436592c899a994e98b45ad`.

## Исправление и проверенные критерии

В [TeamDtos.java:15](/home/museki/Документы/CampusFlow/src/main/java/com/campusflow/team/TeamDtos.java:15) и [строке25](/home/museki/Документы/CampusFlow/src/main/java/com/campusflow/team/TeamDtos.java:25) `@JsonInclude(NON_NULL)` применён только к response-компонентам `closedAt`/`decidedAt`. Null опускается, заполненные значения сохраняются. Входные DTO, global Jackson, services, миграции и R1–R3 paths не изменены; конкретного связанного regression risk не обнаружено, прежнее ревью этих бизнес-путей не повторялось.

Фактические HTTP assertions [TeamResourceIT.java:50](/home/museki/Документы/CampusFlow/src/test/java/com/campusflow/team/TeamResourceIT.java:50) проверяют каноническую TeamDTO schema и отсутствие `closedAt` при OPEN create; update также проходит schema check. [Строка93](/home/museki/Документы/CampusFlow/src/test/java/com/campusflow/team/TeamResourceIT.java:93) проверяет PENDING JOIN без `decidedAt`, [строка133](/home/museki/Документы/CampusFlow/src/test/java/com/campusflow/team/TeamResourceIT.java:133) — PENDING INVITATION; после ACCEPT присутствует строковый UTC `decidedAt`. [Строка184](/home/museki/Документы/CampusFlow/src/test/java/com/campusflow/team/TeamResourceIT.java:184) проверяет HTTP-сериализацию заполненного `closedAt`, включая точное значение `2026-10-11T13:45:00Z`. Последний сценарий использует controller только из src/test и обычный configured Jackson: это доказательство сохранения значения в wire response, не проверка CF-08 закрытия команды. Прежняя ошибочная exact-field assertion MembershipRequestIT обновлена на отсутствие неопределённого поля.

Новый [CanonicalTeamResponseSchema.java:23](/home/museki/Документы/CampusFlow/src/test/java/com/campusflow/team/CanonicalTeamResponseSchema.java:23) читает реальный `docs/api/campusflow.openapi.yaml`, разрешает relevant `$ref`, проверяет required/declared fields, non-null, типы, minimum, enum и формат UTC date-time. Критерий R4 покрыт; helper не является универсальным полным JSON Schema validator. Canonical `Instant` остаётся string/date-time без nullable, timestamps — optional; ослабления схемы не найдено. SHA-256 прочитанного canonical YAML до/после: `05ba59bb907eb37e5fa50eb7ce92c22190147dc952b54c9cfe13475c4b6fd270`; Git изменений этого файла не показывает.

## Версия и hashes до/после

Baseline коррекции — сохранённые `review-manifest-v2.json`/`review-snapshot-v2`, **не HEAD**. V2 snapshot221/221 совпал с manifest; v3 snapshot и CURRENT — **222/222**,214 present/8 прежних deletions, drift0 и unmanifested0 до/после review. V3 добавляет test helper; остальные218 записей неизменны. Четыре изменения: TeamDtos.java, MembershipRequestIT.java, TeamResourceIT.java и новый CanonicalTeamResponseSchema.java. Untracked/deletions учтены. `v2_sha256`/`v2_status`, reference hash и changed_files сверены; patch полностью пересобран в памяти из v2→v3 и побайтово совпал.

| Артефакт target/cf04    | SHA-256 до/после                                                   |
| ----------------------- | ------------------------------------------------------------------ |
| review-manifest-v2.json | `e98de04139df07e89f5aa15fcae5f426f725014b47d2623e3b0e208bff997b8d` |
| review-manifest-v3.json | `f8343391a8e3517e5fc9714d8b14406fad221aafaeb40f17385daff45a33d43d` |
| review-r4.patch         | `64486f8e3257da270a1f53bb3dba3774ac0d424839436592c899a994e98b45ad` |

Manifest подтверждает CURRENT на момент сверок, но не блокирует чужие будущие записи. После нового drift это заключение не является PASS новой версии.

## Доказательства и конкретные пределы

Независимо прочитаны актуальные CF-04/CF-15 reports/reviews, relevant критерии плана, canonical schema, patch, [исполнительское R4 review](../../target/cf04/review-r4.md), фактические logs/exits/XML. Заключение основано на исходниках/assertions и evidence, не на заявленном автором PASS. Точные команды из корня: `JAVA_HOME="$PWD/.tools/jdk21" PATH="$PWD/.tools/jdk21/bin:$PWD/.tools/node24/bin:$PATH" ./mvnw -ntp -P '!webapp'` с аргументами ниже.

| Аргументы                                                                           | Evidence target/cf04      | Наблюдённый результат                                                                                                                         |
| ----------------------------------------------------------------------------------- | ------------------------- | --------------------------------------------------------------------------------------------------------------------------------------------- |
| `-Dtest=TechnicalStructureTest -Dit.test=TeamResourceIT,MembershipRequestIT verify` | r4-red.log/.exit          | exit1; ArchUnit1,14IT/5 failures:4 воспроизводят R4,1 — некорректный leaderId:null нового fixture;0 errors/skips. Fixture отдельно исправлен. |
| `-Dit.test=TeamIT,MembershipRequestIT,TeamAdminRaceIT,TeamResourceIT verify`        | r4-final.log/.exit        | exit0,56 unit+25 PostgreSQL IT,0 failures/errors/skips, Checkstyle0/BUILD SUCCESS; конец15:32:22+05:00.                                       |
| `-Dit.test=TeamResourceIT verify`                                                   | r4-closed-value.log/.exit | exit0 после последней exact-value assertion,56 unit+5 HTTP IT,0 failures/errors/skips, Checkstyle0/BUILD SUCCESS; конец15:33:25+05:00.        |

Пересчитаны17 XML из `r4-final-xml`:56 unit+25 CF-04 IT,0 failures/errors/skips. **Это latest-per-class набор двух запусков**, не один полный verify и не сумма дублирующихся тестов. XML `it.test` и JVM identities подтверждают: MembershipRequestIT9/TeamAdminRaceIT5/TeamIT6 из r4-final; TeamResourceIT5 и13 unit-классов из r4-closed-value. Java21.0.12.1, Testcontainers PostgreSQL18.6 подтверждены XML/logs. Единственная последняя правка TeamResourceIT exact-value сделана15:32:26, после первого успешного запуска и до второго; остальные R4 source mtimes предшествуют первому. Сохранённый secret-scan-v3:20 evidence files, matches0.

Непроверено этим узким аудитом: новый общий PostgreSQL verify после R4 (предыдущие56+143 относятся к v2); реальный CF-08 closed-team workflow/endpoint; полная response-schema матрица всех list/get/decision/cancel вариантов; новый live/browser CF-04↔CF-15 прогон после R4 и frontend исправлений. HTTP доказательства R4 — MockMvc integration через реальный configured Jackson/PostgreSQL, а filled closedAt — test-only fixture. Эти ограничения не оставляют непроверенного обязательного критерия назначенного R4 и не дают PASS всему CF-15. Сохранённые доказательства R1–R3 остаются прежними; дополнительные assertions/их успешные прогоны не заменяются старым PASS.

Reviewer изменил только этот отчёт; builds/servers, БД, процессы, source/tests, queue/state/plan и коммиты не затрагивались. Следующий шаг — координаторская приёмка этого frozen R4; общую CF-04 очередь reviewer не закрывает.

---

## Историческое ревью v2 — CHANGES REQUESTED, прежний R4 blocker закрыт выше

Ниже сохранён прежний текст. Его версия, выводы и следующий шаг относятся к v2 до исправления R4; они не являются актуальным отказом в приёмке v3.

# CF-04 — независимое ревью переданной версии v2

11.10.2026, Asia/Almaty. Reviewer `gpt-6.1-sol/ultra`; рабочая копия `/home/museki/Документы/CampusFlow`, ветка `campusflow/implementation`, HEAD `502847ff13c589c8434130306f01a0b0c050b8ee`.

**Требования: CHANGES REQUESTED. Качество: CHANGES REQUESTED.** Бизнес-критерии CF-04 подтверждены в рассмотренной области, R1–R3 устранены. Найден один дополнительный подтверждённый **P2 / CF04-R4**: обычные ответы Team/request нарушают канонический контракт отсутствующих значений. До его исправления окончательный PASS CF-04 не даётся. Других обоснованных блокирующих замечаний и необязательных улучшений в отчёт не добавлено.

## Подтверждённое замечание

**CF04-R4 / P2 — null вместо отсутствия необязательных timestamp-полей.** Место: [TeamDtos.java:13](/home/museki/Документы/CampusFlow/src/main/java/com/campusflow/team/TeamDtos.java:13), `TeamDTO.closedAt`; также [TeamDtos.java:22](/home/museki/Документы/CampusFlow/src/main/java/com/campusflow/team/TeamDtos.java:22), `MembershipRequestDTO.decidedAt`.

Условие воспроизведения — любое успешное создание/чтение открытой команды либо создание/чтение PENDING-заявки или приглашения. `TeamService.rawTeam` читает NULL `closed_at` и передаёт Java null; `MembershipRequestService.map` делает то же для NULL `decided_at`. DTO не задают исключение null, общей настройки `NON_NULL` для ответов нет. Поэтому сериализация включает `closedAt: null` и `decidedAt: null`.

Это подтверждено существующими проверками итоговой версии: [TeamResourceIT.java:44](/home/museki/Документы/CampusFlow/src/test/java/com/campusflow/team/TeamResourceIT.java:44) требует `closedAt` среди HTTP-полей только что созданной открытой команды; [MembershipRequestIT.java:163](/home/museki/Документы/CampusFlow/src/test/java/com/campusflow/team/MembershipRequestIT.java:163) требует `decidedAt` при сериализации новой PENDING-заявки. Оба testcase присутствуют в успешных final-run XML. Их assertions закрепляют ошибочную форму ответа.

Канонический OpenAPI определяет [Instant:126](/home/museki/Документы/CampusFlow/docs/api/campusflow.openapi.yaml:126) как строку без `nullable`; [closedAt:584](/home/museki/Документы/CampusFlow/docs/api/campusflow.openapi.yaml:584) и [decidedAt:676](/home/museki/Документы/CampusFlow/docs/api/campusflow.openapi.yaml:676) необязательны, но при наличии должны соответствовать Instant. [Принятое контрактное ревью:44](/home/museki/Документы/CampusFlow/docs/implementation/CF-02-contract-review.md:44) отдельно фиксирует: optional означает отсутствие свойства, а не JSON null. Следствие — обычные успешные ответы не проходят строгую валидацию response schema и выходят за типы канонического клиента. Рабочий UI-сценарий без schema validation этого не опровергает.

Минимальное исправление в рамках текущего контракта: исключать null для этих response DTO, обновить assertions на отсутствие неопределённых полей и наличие ISO timestamp после решения заявки. Контракт расширять до nullable для обхода несоответствия не требуется. Это дополнительный дефект CF-04, пропущенный предыдущим обзором; он не является регрессией fix1 и не переоткрывает CF-14.

## Сверка требований

| Критерий                                         | Вывод и доказательство                                                                                                                                                                                                                                                                                                                                                                                                 |
| ------------------------------------------------ | ---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| Один лидер; создание атомарно; многокомандность  | Подтверждено. `create` вставляет Team, блокирует User, повторно проверяет STUDENT, заполняет creator/updater и вставляет один LEADER в транзакции. Исходные unique/deferred DB-инварианты сохранены. TeamIT проверяет audit, actual version, отдельные роли/права команд; несколько команд одного студента допускаются. ADMIN/create и warmed JPA races подтверждают rollback при отказе.                              |
| Чтение/правки только по текущему scope           | Подтверждено. list/detail/roster используют действующее TeamMember, назначенного текущего MENTOR либо ADMIN. Правки выполняет текущий лидер; visible MEMBER получает403, outsider404; stale version409. Лидерского delete/close обхода нет.                                                                                                                                                                            |
| Согласие и решения                               | Подтверждено. JOIN решает текущий лидер, INVITATION — адресат; принятие требует доступного текущего STUDENT. Self-accept JOIN и принятие приглашения инициатором отклоняются. Отказ/отмена сохраняют отдельную запись, решение и version; повторное принятие не создаёт второе членство.                                                                                                                               |
| Одна PENDING на team–student, независимо от kind | Подтверждено сервисом и PostgreSQL partial unique index из нового changeset. Встречная заявка/приглашение даёт409. Прямой SQL regression проверяет запрет второй PENDING. Новая попытка после отмены имеет другой ID, старая сохраняется.                                                                                                                                                                              |
| Текущие роли, блокировка, порядок блокировок     | Подтверждено. Team → участвующие User по возрастанию ID → свежие SQL-проверки роли/доступности/членства/заявки. CF-03 сохраняет ROLE_ADMIN → User и не захватывает Team. Реальные IT проверяют обе очередности role-change против create/accept и warmed L1. Актуальные ADMIN/MENTOR create/join403, тот же JWT продолжает открывать account200; stale/disabled actor401.                                              |
| Приватность заявок                               | R2 устранён. Общая visibility student/initiator/currentLeader применяется до action/version/status ошибок. HTTP regression проверяет unknown/invisible404, ADMIN без override, видимое запрещённое действие403 и отсутствие частичных изменений.                                                                                                                                                                       |
| Вступление без ProjectMember                     | Подтверждено. ACCEPT вставляет только TeamMember/MEMBER; Project writes/locks отсутствуют. Для SUBMITTED/REVIEW/COMPLETED тест проверяет неизменный status, отсутствие ProjectMember и чтение проекта404 новым членом команды. CF-05/CF-08 не требуются этим срезом.                                                                                                                                                   |
| TeamCard и поиск                                 | Подтверждено. Только7 канонических полей; имена/число текущих членов, уникальные категории/наставники без проектных связей. Пустой/смешанный набор ACTIVE, непустой полностью COMPLETED — COMPLETED. Closed teams скрыты. Фильтр до pagination, устойчивый порядок ID, буквальные `%`/`_`, profile locale категорий. Project text/description/contact не участвуют в поиске. DTO/SQL и privacy assertions рассмотрены. |
| HTTP DTO и канонический wire contract            | **Не выполнено: R4.** Пути и поля соответствуют CF-04, но nullable timestamps в обычных ответах расходятся с OpenAPI.                                                                                                                                                                                                                                                                                                  |

Предыдущие [review-v1](../../target/cf04/review-v1.md) и [scoped review-v2](../../target/cf04/review-v2.md) использованы как подтверждённые результаты: не повторялся полный обзор неизменённых216 manifest entries. Адресно сверены пять fix1 paths, связанные сервисы/DTO, транзакционные пути, критерии baseline→v2 и финальные evidence. R1 audit, R2 visibility и R3 forbidden-role исправления закрыты; expectedVersion-гипотеза и согласованное правило blocked invitation initiator повторно не открывались.

## Baseline, версия и стабильность

HEAD не является baseline CF-04: принятые CF-03/CF-14 уже находятся в незакоммиченной рабочей копии. Основа — [baseline-manifest](../../target/cf04/baseline-manifest.json) и `target/cf04/baseline/`: **209 записей, 201 present и8 удалений**. Final v2 — [review-manifest-v2](../../target/cf04/review-manifest-v2.json) и `review-snapshot-v2/`: **221 запись, 213 present и8 удалений**; добавлено12 файлов, изменены14 paths относительно baseline. Untracked включены. CF-04 новых удалений не добавляет.

Независимые read-only сверки **до и после аудита**: baseline209/209, snapshot221/221 и CURRENT221/221 совпали по status/hash, **drift0**, неожиданных файлов в трёх manifest roots нет. Baseline hashes в v2 metadata и ссылка на baseline manifest совпали. Baseline→v2 patch полностью пересчитан в памяти из файлов snapshots и побайтово совпал; changed_files совпали,14 paths. Относительно v1 изменены только два service и три IT, остальные216 entries прежние. Все14 CF-04 source/resource/test mtimes предшествуют завершению final verify.

| Артефакт                | SHA-256 до/после                                                   |
| ----------------------- | ------------------------------------------------------------------ |
| baseline-manifest.json  | `54bb6a840fa3eaee64cdd8116e304e7e8d935e600209bfcbca50c27e091e7ce6` |
| review-manifest-v2.json | `e98de04139df07e89f5aa15fcae5f426f725014b47d2623e3b0e208bff997b8d` |
| review-v2.patch         | `3808f9b9926ccabfa248de7ca79fdb7ef1feb2564ff896a1fd117724aaba93d1` |
| review-fix1.patch       | `f0b7de23c73cc9ce134f608fbe6c8edd860d6082ad48c0d22694e32bac68cdf7` |

Эта проверка удостоверяет прочитанный freeze и совпадение CURRENT на момент последней сверки. Она не блокирует дальнейшие записи другого исполнителя; после любых исправлений нужны новый manifest и проверка итоговой версии. PASS прежнего scoped v2 не покрывает R4.

## Проверки и пределы доказательств

Независимо прочитаны [commands.md](../../target/cf04/commands.md), фактические `.exit` и summary-строки logs: fix1 RED exit1 с19 IT/5 business assertion failures, GREEN exit0 с24 CF-04 IT, финальный `./mvnw -ntp -P '!webapp' verify` exit0, BUILD SUCCESS, Checkstyle0, окончание `2026-10-10T22:17:34+05:00`. В этой review-сессии Maven/npm не запускались.

Все34 XML из `target/cf04/final-run-xml-v2/` пересчитаны независимо: **56 unit +143 PostgreSQL IT**, failures/errors/skips0. CF-04 —24: MembershipRequestIT9, TeamAdminRaceIT5, TeamIT6, TeamResourceIT4. XML подтверждают Java21.0.12.1; log подтверждает Testcontainers `postgres:18.6`. Assertions concurrency рассмотрены: самостоятельные соединения/транзакции, Team/User FOR UPDATE, `pg_stat_activity.wait_event_type='Lock'`, затем release и проверка результата. Это реальные DB-гонки, а не только синхронизация потоков. Сохранённый secret-scan-v2 сообщает49 evidence files, matches0; полного security scan этим review не заявлено.

Прочитаны PROJECT_STATE.md, TASKS.md, критерии/связанные ограничения плана, MAIN/DOMAIN/UI и статичный UI_CONCEPT, канонический OpenAPI, CF-04 и CF-15 teams reports. UI-концепт не рассматривается как работающий интерфейс. Реальная CF-04↔CF-15 интеграция проверяется координатором/отдельным frontend reviewer; этот backend review не выдаёт её за собственный повторный runtime-прогон. В прочитанном live-results зафиксированы9 сценарных блоков/20 статусов HTTP и0 page errors; response schema validation они не подтверждают. Связь live JAR с source основана на timestamps/classes/stable manifests, immutable deployment attestation в live JSON отсутствует.

Конкретно непроверено этим аудитом: отдельная полная HTTP missing/null expectedVersion matrix (предыдущий mapper/Boot probe принят), runtime принятие приглашения с blocked инициатором при сохранённом LEADER, миграция существующих legacy встречных PENDING в постоянной demo-БД, полный frontend/mobile/языковой/runtime набор CF-15 и будущие CF-05/CF-08. Миграция намеренно останавливается при legacy duplicates, не удаляет пользовательские решения автоматически. Известные eligible-student lookup/teamName/profile-locale contract уточнения остаются координатору и не объявляются дополнительными findings.

БД и процессы не менялись. Создан только этот отчёт; source/tests, PROJECT_STATE.md, TASKS.md и общий план не изменены reviewer. Следующий шаг координатора: передать подтверждённый R4 прежнему coder, получить адресное исправление и regression evidence, затем новый freeze и scoped re-review. Общую очередь и статус задачи reviewer не закрывает.
