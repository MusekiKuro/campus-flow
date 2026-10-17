# CF-15 — текущее узкое повторное ревью T-R1/T-R2

Обновлено: 11.10.2026, Asia/Almaty. Reviewer `/root/cf15_teams_review`, gpt-6.1-sol / ultra. Рабочая копия `/home/museki/Документы/CampusFlow`, ветка `campusflow/implementation`, HEAD `502847ff13c589c8434130306f01a0b0c050b8ee`. HEAD не является baseline. Проверяется только переданный **v3→final**, manifest `5c216ea73aa6e617616d3cfbb2879842f37d4274cdc6d7b558214cd55e0d89a0`, patch `84edfac2686766491b96ebe8def940a575fc6ce850bd07cc04dd67737806b59b`.

## Текущий verdict

**Требования узкого поручения: CHANGES REQUESTED. Code quality в этом scope: CHANGES REQUESTED.** T-R1 **ADDRESSED**. T-R2 **NOT ADDRESSED полностью**: исправлены прежние ложные совпадения со старыми ID, но остаётся один подтверждённый P2 — автоматическое признание единственного нового совпадения результатом неизвестного POST без связи с этой операцией. Других новых обоснованных findings в проверенных пяти paths нет; необязательные улучшения не добавлялись.

Авторский отчёт признаёт невозможность исключить создание из другой сессии. Это честно описанный предел, однако он не снимает прямой критерий данного повторного поручения: «При невозможности достоверной сверки UI сохраняет unknown … Совпадение текста не уникальный идентификатор операции». Ранее сообщённый PASS автора/другого scoped review не заменяет независимую оценку этого критерия.

Полная CF-15, неизменённая оболочка CF-14 и backend CF-04 повторно не аудировались. CSS/строки/маршруты не изменены от v3, поэтому принятый frontend-design/Swiss не требовал нового визуального обзора. Код, tests, PROJECT_STATE.md, TASKS.md, план, БД и процессы не изменялись; создана только эта запись review. Новые тесты, builds, серверы и браузерные прогоны reviewer не запускал.

## T-R1 — ADDRESSED

`team-detail.tsx:149` вызывает `session.invalidateReads()` только после успешного PUT и проверки текущего аккаунта/ресурса. `team-session.ts:42` увеличивает read generation; ранее захваченный `capture()` возвращает false. Затем сохраняются новая TeamDTO, loadedKey и ready state. Сам write guard `current()` не зависит от read generation, поэтому новое чтение по-прежнему не теряет выполняющуюся запись. Owner/resource/lifecycle/auth identity checks сохранены; invalidateReads вызывается после них и не влияет на страницу другой команды.

Фактически прочитан deferred regression `teams.review.spec.tsx:138`: PUT остаётся pending → меняется locale → начинается GET со старой TeamDTO → приходит новый PUT DTO → старый GET заканчивается последним. Проверены новый heading, description и `expectedVersion: 3` следующего Save вместо прежней2. Существующие guard test и `/teams/3 → /teams/4` regression остаются в финальном 27/27 наборе; delayed create после locale-read дополнен ожиданием реального начала POST, а не ослаблен. Смена аккаунта/сессии защищена неизменёнными identity/lifecycle checks; отдельного нового deferred UI case «account switch во время PUT» не добавлено, новый live-тест не выполнен.

## T-R2 — частично исправлено, остаётся P2

**Место:** `src/main/webapp/app/modules/campusflow/teams/team-list.tsx:74`; связаны строки 67–79 и 100–122.

Свежий preflight `myTeams()` перед POST действительно исключает исходный незавершённый/errored/stale список как источник knownIds. При ошибке preflight POST не вызывается, ввод сохраняется; при pending preflight busy/disabled не допускают повторной отправки. В unknown-сверке прежние ID исключаются, а ноль либо несколько новых совпадений сохраняют pending/unknown, name/description и блокировку нового POST. Эти исправления подтверждены кодом и финальными regressions.

**Остаточный конкретный сценарий:**

1. Вкладка A получает успешный preflight с `knownIds = [3]` и отправляет создание с `wanted.name/description`.
2. POST A не доходит до сервера и возвращает network error, либо его результат остаётся неизвестным. Тем временем другая авторизованная сессия того же STUDENT создаёт отдельную команду ID4 с теми же name/description, после preflight A.
3. Сверка A возвращает `[3, 4]`. ID4 отсутствует в knownIds, `leaderId === accountId`, текст совпадает; `matches.length === 1`.
4. Строки 75–79 очищают draft/pending, ставят ready и переходят на `/teams/4`, хотя это не результат POST A. Если A всё же завершится позднее, его новая команда также остаётся отдельным объектом.

**Последствие:** ложное завершение неизвестной записи и потеря её черновика/unknown-защиты; открывается результат другой операции. Fresh ID доказывает появление объекта после preflight, но не принадлежность операции A. Backend разрешает несколько команд и сессий; TeamDraft/TeamDTO/POST-контракт не содержит связывающего client operation ID, а name/description не уникальны. Синхронный busyRef блокирует только данный экземпляр компонента.

Это оставшаяся часть прежнего T-R2, не новый scope и не требование добавить backend endpoint. При отсутствии достоверной связи допустимо консервативно сохранить unknown и ввод. Нужен regression с **одним** новым совпавшим ID от другой операции: unknown, оба поля и запрет повторного POST сохраняются, автоматических navigate/clear нет. Имеющийся `identifies the newly created duplicate by its ID after a reliable preflight` (`teams.review.spec.tsx:228`) намеренно ожидает успех при ровно тех же доступных клиенту ответах и не проверяет происхождение ID. Тест нескольких новых ID закрывает только множественную неоднозначность.

Сценарий статически подтверждён по актуальному клиентскому control flow, create/list сервера и контракту. Reviewer не запускал runtime-воспроизведение; сохранённые GREEN-тесты этот остаток не покрывают. Запись предела в отчёте автора не является доказательством выполнения критерия.

## Финальные tests, команды и evidence

Прочитаны актуальные CF-04/CF-15 reports/reviews, соответствующие criteria плана и canonical `TeamDraft`, `TeamUpdateRequest`, `TeamDTO`, `/api/teams`. Проведён только read-only разбор stdout/exits/source/patch. Суммы разных запусков не складывались.

| Прочитанный артефакт в `target/cf15-teams`                                      | Фактический результат и граница                                                                                                                                                                                                                                                                                |
| ------------------------------------------------------------------------------- | -------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `fix3-red.log/.exit`                                                            | exit1, 4 failed /13 skipped: точная PUT/locale/GET гонка, старое совпадение при pending list, выбор нового дубликата и POST при failed preflight. RED старого совпадения остановился на call-count assertion, но его DOM уже показывает ошибочный переход в TeamDetail; это не четыре отдельных новых дефекта. |
| `fix3-green-initial`, `fix3-targeted-initial`                                   | Первые исправления ещё не прошли: exit1 соответственно missing ready description и два старых теста с неучтённым preflight. Не выдаются за GREEN.                                                                                                                                                              |
| `fix3-green.log/.exit`                                                          | exit0, 4 passed /13 skipped после исправлений.                                                                                                                                                                                                                                                                 |
| `fix4-targeted-final.log/.exit`                                                 | exit0, 2 файла,27/27:19 review regressions +8 teams tests. Включены точный T-R1, old-only unknown, old+new, multiple-new ambiguous, failed/deferred preflight, draft и двойной click.                                                                                                                          |
| `coordinator-fix4-serial.log/.exit`                                             | exit0,27 файлов,193/193.                                                                                                                                                                                                                                                                                       |
| `coordinator-fix4-parallel.log/.exit`                                           | **exit1,192/193**, profile.spec.tsx:180 не нашёл Email. Teams27/27 не падали. Обычный параллельный набор остаётся непройденным.                                                                                                                                                                                |
| `fix3-full-parallel`, `fix3-full-parallel-repeat`, `coordinator-fix3-parallel`  | Также exit1: соответственно191/192,190/192 и191/192, прежние profile cases. Историческая проблема не закрыта последовательным набором.                                                                                                                                                                         |
| `fix3-profile-isolated.log/.exit`                                               | exit0,8/8; это isolated evidence, не успешный полный parallel run.                                                                                                                                                                                                                                             |
| `coordinator-fix4-typecheck`, `coordinator-fix4-lint`, `coordinator-fix4-build` | exit0; lint teams/**, typecheck; Vite built с output в target.                                                                                                                                                                                                                                                 |
| `fix4-prettier.log/.exit`                                                       | exit0, All matched files use Prettier code style. Это актуальное formatting evidence после дополнения tests, в отличие от более раннего fix3-prettier.                                                                                                                                                         |

Последнее изменение финальных tests —11.10 10:38:08 UTC. Targeted начал10:38:13 UTC, final parallel10:38:49, serial10:39:00; typecheck/lint/build также позже последней записи source/tests. Freeze создан10:38:34 UTC, CURRENT совпадает с ним. Это привязка по source hashes и времени; логи не содержат собственного source-manifest SHA.

`check-commands.txt` сохраняет конкретные команды targeted Vitest по двум teams specs, `tsc -p tsconfig.typecheck.json --noEmit`, ESLint teams/** и Vite build с отдельным outDir. Однако не сохраняет точные invocation/flags каждого RED/GREEN, полного serial/parallel, isolated profile и Prettier запусков, а stdout не печатает командные строки. Другой per-run command ledger для этих запусков в доступных CF-15 артефактах не найден. Поэтому результаты/exit-коды прочитаны фактически, но полная командная provenance непроверена; неизвестные flags не реконструировались по имени файла.

**Диагностика profile timing:** актуальный источник действительно сначала ждёт только отсутствия `.cf-profile` (строки163/208), затем синхронно ищет Email (180/217). Final failure DOM содержит пустой `div.view-routes`; первый аналогичный case ждёт `findByLabelText('Email')` и прошёл. Это подтверждает gap ожидания маршрута и обосновывает timing-гипотезу отчёта. Причинность «параллельная нагрузка» и достаточность конкретного исправления экспериментально не доказаны: профильные tests не изменены, rerun обычного parallel с исправлением отсутствует. Не заявляется ни устранение общей ошибки проверки, ни новый CF-14 product defect.

После T-R1/T-R2 новых browser/live запусков нет. Fixture QA и реальный CF-04 live относятся к **v3**, подтверждают прежние сценарии, но не эти изменения и не финальную schema-интеграцию. Прочитано обновлённое [companion CF-04 review](CF-04-review.md): **CF04-R4 ADDRESSED, требования/качество R4 PASS**, manifest `f8343391a8e3517e5fc9714d8b14406fad221aafaeb40f17385daff45a33d43d`, patch `64486f8e3257da270a1f53bb3dba3774ac0d424839436592c899a994e98b45ad`. Это отдельная backend canonical HTTP проверка; исторический R4 blocker из нижнего отчёта закрыт и не считается актуальным frontend finding. Backend tests не заменяют совместный live финальных frontend/backend.

Непроверены: runtime-воспроизведение и исправление остаточного T-R2; новый live/browser final; успешный ordinary parallel и экспериментальная проверка timing diagnosis; полные exact commands перечисленных прогонов. Ранее незавершённые языковая/accessibility QA и остальные CF-15 требования не проверялись повторно и не закрываются этой узкой итерацией.

## Before/after hashes и scope

Сверены **v3 snapshot32/32** с `review-manifest-v3.json` и **CURRENT final32/32** с `v3-to-final-manifest.json` до/после review: drift0. Независимо вычисленный в памяти patch snapshot-v3→CURRENT побайтово совпал с переданным patch. Inventory teams/** и весь набор исходных32 paths сверены, untracked включены через `git status --porcelain --untracked-files=all`; неожиданных/отсутствующих scope paths0, добавлений/удалений0.

| Артефакт                                          | Неизменный SHA-256 до/после                                        |
| ------------------------------------------------- | ------------------------------------------------------------------ |
| `review-manifest-v3.json` — baseline этого review | `0467870cf90f926cbf8d9df1fd1033e9b25cb7ec37b4cd3b97ebca0414e116a5` |
| `review-v3.patch`                                 | `fbf9932894dd698bbdaac65f9b3fcfb588034a616a911b6b6f4830cea937afe9` |
| `v3-to-final-manifest.json`                       | `5c216ea73aa6e617616d3cfbb2879842f37d4274cdc6d7b558214cd55e0d89a0` |
| `v3-to-final.patch`                               | `84edfac2686766491b96ebe8def940a575fc6ce850bd07cc04dd67737806b59b` |

Ровно5 изменённых paths, остальные27 совпали с v3:

| Path в `src/main/webapp/app/modules/campusflow/teams/` | Final SHA-256                                                      |
| ------------------------------------------------------ | ------------------------------------------------------------------ |
| `team-detail.tsx`                                      | `ff5e5ca57a01465c07e52905eb02a40ac0904740aa5aab01cb089ebb46192f4b` |
| `team-list.tsx`                                        | `3f9056c8e47c15b768ed4c5ee41e8146d3493c0659ab77b851e6a2dcee657fc7` |
| `team-session.ts`                                      | `f8f1ed44817d68dd7adaaa14142c6b0d6de617c68cdf5dabbb78c9131e74049b` |
| `teams.review.spec.tsx`                                | `87689d9969ede41ac3f752c350de35938e77f378b29a08e4580a88a0820557ff` |
| `teams.spec.tsx`                                       | `3a93c5695be7d1489afa3724f66085643f6e3890af6d8d6b34c4b32dc3447dfd` |

Следующий шаг координатора: вернуть остающийся T-R2 прежнему coder с regression происхождения единственного new ID; затем новая freeze/evidence и узкая повторная проверка. T-R1 повторно не открывать без регрессии. Общая очередь не изменена, следующая задача reviewer не взята.

---

# Исторический отчёт по v3 — прежний CHANGES REQUESTED

Ниже сохранён исходный обзор **v3**. Его line numbers, результаты tests/live и «текущая» версия относятся только к тому снимку. Старый T-R1 теперь ADDRESSED; старый T-R2 частично исправлен, актуальный остаток описан выше. Исторический CF04-R4 имеет отдельную последующую коррекцию и не переносится как текущий frontend blocker.

Дата: 11.10.2026, Asia/Almaty. Reviewer: `/root/cf15_teams_review`, gpt-6.1-sol / ultra. Рабочая копия: `/home/museki/Документы/CampusFlow`, ветка `campusflow/implementation`. Проверка исходников и сохранённых доказательств; новые Maven/npm/Vitest/браузерные прогоны, БД и серверы не запускались. Изменён только этот отчёт.

## Заключение

**Требования назначенной командной части: CHANGES REQUESTED.** Основные операции работают в сохранённом live-прогоне, однако два подтверждённых P2 нарушают отображение результата успешной записи и сверку неизвестного результата создания. Требуются адресные исправления и regressions ниже.

**Code quality: CHANGES REQUESTED.** Разделение API, компонентов и session guard понятно; текущие проверки не закрывают две оставшиеся границы read/write и создания до завершения исходного чтения. Обоснованных дополнительных frontend findings в проверенной области нет.

Полная CF-15 этим отчётом не принимается. Проверены только `/teams`, `/teams/find`, `/teams/:id`, создание/редактирование команды, заявки, приглашения, решения и отмена. Проекты, семь вкладок, задачи, этапы, файлы, обсуждение, оценка, CF-08 и остальной student/leader workspace вне назначения. CF-14 R1/R2/R3 повторно не открывались.

## Исторические замечания, блокировавшие приёмку v3

### T-R1 — P2: задержанное чтение возвращает старую команду после успешного PUT

**Место:** `src/main/webapp/app/modules/campusflow/teams/team-detail.tsx:65`; связаны строки 100–102 и 147–153, `team-session.ts:15–40`.

**Условия:** лидер сохраняет изменение команды и, пока PUT ещё выполняется, меняет язык в доступном переключателе оболочки. `AppShell.selectLocale` сначала обновляет locale, поэтому effect `[load, locale]` запускает новое чтение детали/состава/заявок. Этот GET может прочитать старую версию до commit PUT: `TeamService.get` — read-only без Team lock. Ответ самого GET или одна из других веток `Promise.all` задерживается до получения ответа PUT.

**Последовательность:** PUT возвращает новую TeamDTO/version и строка 149 сохраняет её в state. Завершение записи не инвалидирует ранее захваченный read guard. Проверка `capture()` остаётся true: аккаунт, ресурс, lifecycle и read generation не изменились. Затем строки 65–69 принимают старую TeamDTO как ready.

**Последствие:** заголовок и описание молча возвращаются к прежним значениям при успешно сохранённых новых данных в БД. Следующее Save отправляет старую `expectedVersion` и получает лишний 409. Серверные данные не откатываются; ошибка находится в клиентском принятии устаревшего ответа.

**Необходимая проверка исправления:** задержанный GET, начатый при незавершённом PUT вследствие смены locale, возвращает старую version после успешного PUT. Итоговые heading/description/version должны остаться новыми; последующее сохранение использует новую version. Исправление должно сохранить уже проверенное правило: новое чтение не теряет результат выполняющейся записи и смена `/teams/3 → /teams/4` не принимает ответ прежнего ресурса.

Статически подтверждено по полному пути UI → effect → guard → backend read → setters; отдельного runtime-воспроизведения в этой сессии нет. Существующий тест `settles a delayed create after locale change starts another team read` проверяет обратный порядок и создание, а route regression проверяет другой resourceId; они этот сценарий не покрывают.

### T-R2 — P2: сверка неизвестного создания может признать прежнюю команду новой

**Место:** `src/main/webapp/app/modules/campusflow/teams/team-list.tsx:110`; связаны строки 67–79, 87–99 и 153–174.

**Условия:** первоначальный `myTeams()/requests()` ещё загружается либо закончился ошибкой. Форма создания уже доступна, а её submit блокируется только `busyRef/pendingCreate`, без готового исходного списка. Пользователь вводит те же name/description, что у своей ранее созданной команды. Ответ POST неизвестен из-за transport/5xx ошибки.

**Последовательность:** обработчик submit захватывает `teams = []` или устаревший список; свежего preflight перед POST нет. В catch `knownIds` вычисляются из этой closure. Следующий успешный `myTeams()` включает прежнюю идентичную команду, которая отсутствует в `knownIds`. `find()` считает её результатом текущего POST, очищает ввод, снимает pending/unknown и открывает её detail. Backend возвращает список по возрастанию ID, поэтому при наличии также действительно созданного дубликата первой выбирается прежняя команда. Совпадение name/description не является уникальным ключом: ни контракт, ни таблица `cf_team`, ни create service такой уникальности не устанавливают.

**Последствие:** UI сообщает завершение и открывает неверный объект. Это возможно даже если POST не дошёл до сервера и новая команда вообще не создана. Если POST успел создать команду, пользователь оказывается в прежней детали, а созданный объект остаётся отдельно.

**Необходимая проверка исправления:** держать исходный список незавершённым, вернуть неизвестный результат POST и затем прежнюю идентичную команду. Она не должна подтверждать новое создание, очищать черновик или вызывать navigate. Проверить также старую плюс новую команды и недоступное исходное чтение. Для исправления не требуется самовольно добавлять новый backend idempotency endpoint; требуется достоверная исходная граница сверки либо сохранение unknown при невозможности её установить.

Статически подтверждено по доступности формы, замыканию `teams`, сравнению и серверной сортировке; отдельного runtime-воспроизведения в этой сессии нет. Имеющийся unknown-create тест начинает с успешно загруженного пустого списка, поэтому false positive со старой командой не проверяет.

## Адресная перепроверка исправлений и требований

История шести P2 v1 и дополнительной route/write гонки v2 описана в [отчёте автора](CF-15-teams-report.md). Отдельные сохранённые frontend review-v1/v2/v3 Markdown не найдены в `docs` и `target/cf15-teams`; сообщённый там прежний независимый v3 PASS нельзя непосредственно прочитать и проверить. Настоящее заключение основано на текущем коде, patches/manifests, tests и evidence.

Сопоставлены manifest v1→v2 (7 изменённых файлов) и v2→v3 (4: `team-detail.tsx`, `team-session.ts`, `teams.scss`, `teams.review.spec.tsx`). Неизменённая оболочка не проходила полный повторный аудит.

| Критерий                   | Проверенная граница и результат                                                                                                                                                                                                                                                                                                                                                                                                       |
| -------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| Маршруты и права           | `Access` допускает три командных маршрута только текущему STUDENT; leader edit/invite показаны при `leaderId === accountId`. Решение JOIN_REQUEST предлагается лидеру, решение INVITATION — адресату в My teams, отмена — инициатору. API не заменяется локальным успешным изменением.                                                                                                                                                |
| Контракт вызовов           | Paths, методы, `userId`, `decision`, `expectedVersion`, paging и PENDING/history запросы совпадают с каноническим OpenAPI. Generated types/канонический контракт не изменены. Строгое соответствие реальных JSON всему OpenAPI остаётся зависимостью CF-04, указанной ниже.                                                                                                                                                           |
| Приватный каталог          | UI выводит только TeamCardDTO: name, memberNames/count, categoryNames, mentorNames, teamActivity. Чужие проекты, ID/контакты/описание не выводятся; fixture добавляет лишние поля и проверяет отсутствие их на экране, live проверяет точный набор ключей. Join не представлен как доступ к проектам. Реальные ProjectMember/проектные ссылки не проверялись этой frontend-проверкой.                                                 |
| Честность недостающих API  | Приглашение использует явно подписанный числовой Student user ID; lookup не имитируется. В приглашении показывается `Team <teamId>`: MembershipRequestDTO не содержит teamName, доступного TeamCard-by-ID endpoint нет. Это известная граница контракта, не отдельный frontend defect.                                                                                                                                                |
| GET/write guard            | Новое чтение больше не инвалидирует write guard; stale response другого аккаунта/ресурса отвергается. Route-param fix и reset busy при смене команды подтверждены кодом и regression. Однако обратная граница — старый GET после успешного PUT — остаётся T-R1.                                                                                                                                                                       |
| Черновики и 401            | Создание, edit и invite пишут ввод в существующее user-bound memory draftState. Restore того же пользователя, отсутствие чужого draft и очистка при explicit logout имеют regressions; lifecycle/identity guard не принимает старый ответ. Новая реальная expiry/login проверка командных форм в live-прогоне отсутствует.                                                                                                            |
| 409                        | Catalog cancel сверяется с history и берёт новую version; invitation decision и leader decision обновляют данные; invite сохраняет userId и не повторяет уже известное PENDING приглашение. Компонентные regressions проверяют эти ветки. Live staleCancel409 выполнен прямым HTTP, не доказывает UI-recovery от 409.                                                                                                                 |
| Unknown outcome            | Join/invite используют history без фильтра PENDING и предшествующие knownIds; terminal acceptance/cancellation учтены. Update сравнивается с отправленным wanted, не поздним вводом. UI блокирует повторный submit во время unresolved outcome. Unknown create имеет T-R2.                                                                                                                                                            |
| Двойной submit и формы     | Синхронные busyRef и disabled защищают текущую отправку; формы имеют labels/required/maxLength, name/description trim и числовой safe integer для userId. Route busy regression проверяет доступность Save новой команды. Живые double-click/offline/500/401 сценарии не представлены. Полевые серверные ошибки и перенос фокуса к первой ошибке этими прогонами не подтверждены; текущий командный UI использует общий RequestState. |
| kk/ru/en                   | По фактическому сравнению JSON все три словаря имеют одинаковые 118 ключей, добавлено 34, удалений нет. Новые UI/ARIA подписи локализованы; enum не показан пользователю. Пользовательские имена/описания не переводятся. Catalog дополнительно перечитывается при изменении account.preferredLocale; regression проверяет обновление categoryNames после сохранения профиля. Полной языковой приёмки нет, см. пределы ниже.          |
| frontend-design            | Применён [frontend-design](/home/museki/.codex/skills/frontend-design/SKILL.md), проверены принятые UI_UX_DESIGN/UI_CONCEPT. Сохранены белые поверхности, синий `#002FA7`, sans-stack Helvetica/Arial, линии/сетка и прямоугольные controls; нет смешения anchor, ложных KPI/проектных данных, псевдоиконок или декоративных лозунгов. Проектная линия этапов вне командного scope. Принятую оболочку редизайнить не требуется.       |
| Адаптивность и доступность | По CSS, browser script/JSON и просмотренным PNG: перенос длинных имён, 320/360/768/1440 без horizontal overflow, labels, текстовые состояния, focus-visible существующей оболочки, keyboard Enter/Tab для поиска и открытия edit. Просмотрены `teams-1440.png`, `teams-find-320.png`, `detail-edit-kk-360.png`; последнее PNG не содержит всю форму и не заменяет полный визуальный review всех controls.                             |

## Фактически прочитанные доказательства и их пределы

Артефакты лежат в `target/cf15-teams/`; `target` не является коммитом. Результаты ниже — чтение существующих logs/exits, а не новые запуски reviewer.

| Финальная проверка                                                                          | Прочитанный результат                                                                                                                                                                                                                                                                                                      |
| ------------------------------------------------------------------------------------------- | -------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `fix2-targeted-final.log/.exit`                                                             | exit0, 2 файла, 21/21 командный тест. RED route regression `fix2-red` — exit1 с неверным heading; `fix2-busy-red` — exit1 с disabled Save. Финальный GREEN закрывает именно эти старые проблемы.                                                                                                                           |
| `coordinator-tests-serial.log/.exit`                                                        | exit0, 27 файлов, 187/187.                                                                                                                                                                                                                                                                                                 |
| `coordinator-tests.log/.exit`                                                               | exit1, 185 passed / 2 failed: два прежних profile.spec.tsx case после 401 не нашли Email login field.                                                                                                                                                                                                                      |
| `coordinator-profile-isolated.log/.exit`                                                    | exit0, 8/8. Последовательный и isolated PASS не устанавливают причину параллельного отказа и не превращают обычный параллельный режим в PASS. Причина неизвестна; нового CF-14 code finding из этого результата не выводилось.                                                                                             |
| `coordinator-typecheck`, `coordinator-lint`, `fix2-prettier-final` logs/exits               | exit0. Lint ограничен командами/маршрутом, не равен полному lint всей кодовой базы.                                                                                                                                                                                                                                        |
| `coordinator-build.log/.exit`                                                               | exit0, Vite built, output `target/cf15-teams/build`.                                                                                                                                                                                                                                                                       |
| `browser-v3.log/.exit`, `browser-check.mjs`, `browser/browser-results.json`, PNG            | exit0, 12 сочетаний route/width, 3 locale heading/input checks, 4 сценарных блока, pageErrors0. Скрипт перехватывает все `/api/`; **это fixture QA**, а не CF-04 интеграция.                                                                                                                                               |
| `live/live-v3.log/.exit`, `live/live-check.mjs`, `live/live-results.json`, `readiness.json` | exit0, health UP, 9 сценарных блоков, 20 сохранённых HTTP статусов, pageErrors0. Скрипт не содержит route mocks: реальные auth/Team/Membership API, browser UI на en, три STUDENT. Creation, каталог, outsider404, join/leader accept, edit, invitation accept/reject, cancel/rejoin/leader reject фактически assert-ятся. |

Финальные coordinator/typecheck/build/browser/live logs датированы 11.10 09:40–09:41 UTC, после последнего frontend изменения 09:38:43 UTC и freeze 09:39:51 UTC. Текущий source совпал с этим manifest. Это согласованная временная привязка evidence; сами browser/live JSON не сохраняют source manifest hash.

Live стенд использовал существующий CF-04 JAR и временную БД. Координатор независимо подтвердил, что CF-04 source предшествует JAR и 17 team class entries JAR совпадают с `target/classes`. В `live-results.json` нет JAR hash/start manifest, поэтому криптографическая привязка запущенного backend именно к reviewed snapshot непосредственно из live evidence не восстанавливается. Этот reviewer серверы/контейнеры не проверял и выводы об их остановке основаны на отчёте и подтверждении координатора.

### Зависимость CF-04 и конкретно непроверенные требования

Companion [CF-04 review](CF-04-review.md) выявило отдельный backend P2: OPEN/PENDING ответы сериализуют `closedAt`/`decidedAt` как null, хотя канонический optional Instant допускает строку либо отсутствие поля. Это владелец CF-04; frontend/generated types здесь менять не требуется. Успешный функциональный live-прогон не даёт **PASS строгой schema compatibility**. Замечание не дублируется как третий frontend defect.

Непроверенными остаются runtime regressions T-R1/T-R2 и их исправления; все ключевые операции и ошибки на каждом из kk/ru/en; ручная языковая вычитка носителем kk/ru/en; реальный session-expiry restore командных форм; live offline/500/unknown/double-submit/UI409 recovery; 200% zoom, screen reader и error focus/association, фактическое измерение contrast/touch targets/reduced motion. Fixture подтверждает казахские глифы и сохранение текста при смене языка, но не доказывает все эти требования. Дополнительных замечаний ради их количества не сформулировано.

## Baseline, scope и сверка версии до/после

HEAD `502847ff13c589c8434130306f01a0b0c050b8ee` — только контекст Git. **Baseline — сохранённые 24 файла принятой оболочки из `baseline/files.tar.gz` и `baseline/manifest.json`.** SHA каждого archive entry сверены с baseline manifest, drift0. Итоговый patch заново вычислен в памяти из archive→CURRENT и побайтово совпал с `review-v3.patch`.

| Артефакт                  | SHA-256 до и после review                                          |
| ------------------------- | ------------------------------------------------------------------ |
| `baseline/manifest.json`  | `0b747e049721bbadd5d59dfd16909f713991395799f923f751b16ca917810be9` |
| `baseline/files.tar.gz`   | `b568603dbcc1021d95b7dad990722b48d6069806e98b079c50572110cff3a4b6` |
| `review-manifest-v3.json` | `0467870cf90f926cbf8d9df1fd1033e9b25cb7ec37b4cd3b97ebca0414e116a5` |
| `review-v3.patch`         | `fbf9932894dd698bbdaac65f9b3fcfb588034a616a911b6b6f4830cea937afe9` |

**CURRENT до/после: 32/32 entries совпали, drift0.** 12 изменённых файлов: 8 `teams/**`, `routes.tsx`, 3 locale dictionaries; 20 baseline entries неизменны. Проверены before/after hashes и наличие/отсутствие файлов, untracked через `git status --porcelain --untracked-files=all`, полный текущий inventory teams и union baseline/маршруты/словарь: дополнительных и отсутствующих scope-файлов0, удалений0. Branch/HEAD не изменились. Производный SHA списка `path:after_sha256` в порядке manifest: `fd04e3c5b6768d646e2174a2180d4e4f8c67e2e75be07ef6afc9368e9b5f3703`.

В CF-15-teams-report.md:15 ошибочно напечатан suffix baseline SHA `...65bddba5b31f2`; настоящий SHA указан выше и правильно содержится в review manifest. Это документационная неточность, не дополнительный code defect и не подмена baseline.

Следующий шаг координатора: вернуть T-R1/T-R2 прежнему coder для узких исправлений и meaningful regressions, заморозить новую версию и проверить её актуальные evidence/hashes. Общая очередь, состояние проекта и следующие задачи этим reviewer не изменялись.
