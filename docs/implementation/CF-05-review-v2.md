# CF-05 — итоговое независимое scoped review v3

12.10.2026, Asia/Almaty. Reviewer `/root/cf05_final_review`; рабочая копия `/home/museki/Документы/CampusFlow`, ветка `campusflow/implementation`. Это review реализации CF-05 и collection-only v3 после замечаний [первого review](CF-05-review.md), а не приёмка всей задачи. HEAD `502847f` не использован как baseline; исходники и общие файлы состояния reviewer не менял.

**Вердикт: PASS в проверенной области; блокирующих замечаний к конечному снимку CF-05 не найдено.** R1 и R2 из первого review закрыты. Новый collection-only fix корректен. Отдельный владелец выполнил полный live-прогон 31 запросов с runtime Ajv на изолированном стенде; его сохранённые лог, сводка и freeze-доказательства прочитаны ниже. Формальную приёмку CF-05 и общий проектный статус определяет координатор.

## Снимок и самостоятельная сверка

Выполнена свежая read-only сверка [verification.json](../../target/cf05-review/v3/verification.json) по [скрипту](../../target/cf05-review/v3/verify_snapshot.py): текущие 18/18 файлов совпали с v3 manifest, 17 Java/test файлов побайтно совпадают с v2 manifest, drift 0; отчёт автора совпал с сохранённым v3 report. Вся дельта v2→v3 collection — один placeholder request 29 `expectedVersion`: JSON string заменён на JSON integer. Прежний v2 collection и report сохранены. В этой проверке Maven, сервер и БД не запускались.

| Артефакт                                                               | SHA-256                                                            |
| ---------------------------------------------------------------------- | ------------------------------------------------------------------ |
| v2 source manifest                                                     | `4274f8b48a5694ca00f1a87f016a943180f693cfce37bd5a516eb7cd9ade5228` |
| [v3 source manifest](../../target/cf05/v3/source-manifest.json)        | `1223413631548650706065ca7ea5cac16bf7c419be60ef91207d4b27fe2d1718` |
| [v3 task patch](../../target/cf05/v3/task.patch)                       | `50871f684bf93d5dce7dc9d5960e3bee1b9ccadc97bf5440ba8bb0e797b73121` |
| [collection-only patch](../../target/cf05/v3/collection-only.patch)    | `d4425cf491078861f6219b6270afb8c43d8dab0610bace51e06382cb2ffee989` |
| [v3 collection](../api/CampusFlow.postman_collection.json)             | `fb50040c50987d21cb7e5906e099bda52c2ed010c47a27d6964b271a8a83f3fb` |
| [полный jar v2](../../target/cf05/runtime/campusflow-cf05-v2-full.jar) | `7ddc48899ba8557a80271dba4b99f4e24581910862697ac2e1184640cf377535` |

Свежий локальный запуск `node target/cf05/v3/check_collection_contract.mjs` завершился exit 0: 31 request, 21 развёрнутое JSON body, 13 проверок по canonical project request schema, 21 integer field и 13 version field/query. Он проверяет сохранённые запросы и подстановки, но не HTTP-ответы сервера.

## Исправления первого review

**R1/P2 — закрыто.** [ProjectResource.java](../../src/main/java/com/campusflow/project/ProjectResource.java) задаёт `@Min(1)` для всех `projectId` и `id`, `@Min(0)` для DELETE `expectedVersion`. [ProjectCrudIT.java](../../src/test/java/com/campusflow/project/ProjectCrudIT.java) проверяет negative/fractional/missing query version и нулевые path IDs как 400 без мутации. Сохранённый независимый [protocol harness v2](../../target/cf05-review/v2/protocol-harness.log) подтвердил 400 `request.validation` на DELETE -1, submit 0, add -1 и mentor 0; его сохранённый exit 0 проверен, но в этом review он не запускался заново.

**R2/P2 — закрыто.** [ProjectWriteGuard.java](../../src/main/java/com/campusflow/project/ProjectWriteGuard.java) блокирует actor/candidate Users по возрастанию ID и откладывает раскрытие отсутствия candidate до `requireLeader` или ADMIN gate в [ProjectMembershipService.java](../../src/main/java/com/campusflow/project/ProjectMembershipService.java) и [InitialReviewService.java](../../src/main/java/com/campusflow/project/InitialReviewService.java). После ожидания permission, version, состояние и пригодность candidate проверяются по текущим данным. `ProjectCrudIT` и сохранённый protocol harness дают одинаковые 403 для существующего/несуществующего кандидата при видимом запрещённом действии, 404 для скрытого проекта и 409 для отсутствующего кандидата при разрешённом действии. Lock order Team → Project → Users сохранён.

## Конкурентные критерии и проверки

Прочитаны production paths и все семь методов [ProjectConcurrencyIT.java](../../src/test/java/com/campusflow/project/ProjectConcurrencyIT.java). Тесты создают отдельные committed PostgreSQL-транзакции и контролируемое ожидание блокировки; ожидаемые исходы проверяются после commit:

1. Submit-first блокирует поздние update/add. Update/member-first заставляет submit со старой версией отказаться; повтор с прочитанной версией создаёт единственную последовательную историю и сохраняет раннюю правку/состав.
2. Assignment ↔ реальные CF-03 admin role/block/delete операции проверены в обеих очередностях. Admin-first исключает назначение уже неподходящего наставника; assignment-first сохраняет ссылку, запрещает позднюю role/delete и допускает предусмотренную срочную блокировку. Есть предварительно загруженный JPA User и отдельный SQL demotion-first probe.
3. Замена наставника ↔ approve/reject проверена для обоих решений и порядков. После замены прежний наставник не принимает решение; decision-first сохраняет единственные history/outbox и отклоняет stale замену.
4. Category create/use и смена категории ↔ delete/deactivate проверены в обеих очередностях, включая предварительно загруженный JPA Category. Ссылка на используемую категорию сохраняется при деактивации; удалённая/неактивная категория не выбирается после ожидания. `CategoryAdministrationService.lockedExisting` делает `refresh` после row lock.

Сохранённый [default verify log](../../target/cf05/logs/default-verify-v2.log) завершился `BUILD SUCCESS`. Самостоятельный повторный разбор сохранённых XML в `target/cf05/xml/default-verify-v2` дал 56 unit и 167 PostgreSQL IT, failures/errors/skips 0; внутри них ProjectConcurrencyIT 7, ProjectCrudIT 10, InitialReviewIT 5, ProjectQueryIT 1. Это **прошлый запуск конечного неизменного Java/test снимка v2**, а не свежая сборка v3. Проверки XML и hashes выполнены сейчас. Предыдущий targeted RED/GREEN и сопутствующие api/typecheck/tools подтверждены отчётом автора и сохранёнными логами; здесь не перезапускались.

## Граница заключения

Collection v2 получила HTTP 400 на request 29 из-за строковой версии после 28 успешных запросов; v3 исправила его тип. Владелец живого стенда `/root/live_integration` повторил [collection v3](../../target/cf05/logs/saved-collection-v3-live.log) на реальном backend jar: **31/31 request, 35 встроенных assertions, 20 canonical project JSON instances с Ajv, runner exit 0**. [Сводка](../../target/cf16-admin-live/run-20261012/collection-summary.json) содержит HTTP 200×20, 201×6, 204×1, ожидаемые 404×2 и 409×2. Я независимо прочитал лог/сводку и [freeze до](../../target/cf16-admin-live/run-20261012/freeze-before.json)/[после](../../target/cf16-admin-live/run-20261012/freeze-after-collection.json): errors `[]`, CF-05 Java/test 17/17 и CF-16 UI 13/13, jar/collection/runner digests совпадают до и после. Запуск сервера и очистка временного стенда принадлежат live-владельцу; стенд сейчас используется для ADMIN UI.

CF-03/04 и будущие CF-06–13, финальная сдача/оценка, child HTTP endpoints, delivery уведомлений и UI здесь не принимались. Формальную отметку `done` по совокупности этих доказательств ставит координатор.
