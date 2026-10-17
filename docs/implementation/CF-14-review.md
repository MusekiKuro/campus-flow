# CF-14 — независимое ревью замороженного frontend scope

## Финальное узкое ревью R3 — актуальное заключение 10.10.2026

Reviewer: `/root/cf14_review`, reviewer gpt-6.1-sol/ultra. Рабочая копия `/home/museki/Документы/CampusFlow`, ветка `campusflow/implementation`, base/HEAD `502847ff13c589c8434130306f01a0b0c050b8ee`. Проверены только исправление R3, связанные регрессии R1/R2 и новые доказательства этой версии. Код, другие документы и общая очередь не изменены; тесты, сборки, browser server, процессы и БД reviewer не запускал. Единственная запись — этот отчёт; заключение другого reviewer не использовано как доказательство.

**CF14-R3 ADDRESSED. CF14-R1/R2 остаются ADDRESSED. Code quality: PASS в границах этой узкой проверки; новых подтверждённых замечаний нет.** Исторический R3/P2 ниже закрыт этой версией и больше не является текущим blocker.

**Полная готовность требований CF-14: НЕ ПОДТВЕРЖДЕНА.** Новая browser fixture QA имеется, но реальная интеграция CF-03/CF-12 остаётся unverified. Это не препятствует закрытию R3 кода; полный PASS CF-14 и закрытие задачи не заявлены.

### Проверенная версия и стабильность

| Артефакт                                                    | SHA-256 before и after                                             |
| ----------------------------------------------------------- | ------------------------------------------------------------------ |
| `target/cf14/review-manifest-r3-final.sha256` — 39 entries  | `909713ecf5b8a55d84f90cae004dc402dc311533e5d0a8dd0a267ee7589c9395` |
| `target/cf14/cf14-r3-final.diff` — восемь source/test paths | `fd76387eb2197da8ae61aab40c6af0e96e47fc605b29a66622462ddc3f2fdf59` |
| Предыдущий `target/cf14/review-manifest-r1-r2.sha256`       | `82dca37f934d80bcc25bdbcb3d07a3f3efb82ec1d96e1304e966d84996eaf38a` |

Before: **10.10.2026 15:56:53 UTC**; after: **10.10.2026 16:00:29 UTC**. В обеих сверках **39/39 hashes совпали, 30/30 неизменных прежних entries сохранены; drift 0**. Из прежних 38 изменены ровно ожидаемые восемь: `axios-interceptor.ts`, campusflow `__tests__/locale.spec.tsx`, account `logout.spec.tsx`, `profile.spec.tsx`, `profile.tsx`, notifications `notifications.spec.tsx`, `shared/draft-state.ts`, reducer `authentication.ts`. Добавлена только 39-я запись `target/cf14/browser-check.mjs` (SHA `8006bd7e16c48f347ad8384b19fa7ac6b88ed5c8b800d7730a1a049a2bd1b3fe`). Фактические tracked/untracked frontend paths против базы не выходят за manifest. Patch проверен независимо в памяти: текущие additions/context и размеры hunks совпали; обратное восстановление всех восьми файлов дало точные старые SHA из manifest R1/R2. Patch не применялся к рабочей копии. HEAD и SHA обоих manifest/patch после проверки прежние.

### Закрытие R3 и сохранность R1/R2

`authentication.ts:109–112` при актуальном 401 удаляет credentials и вызывает `draftState.suspend(accountId)` перед очисткой auth/account. `draft-state.ts:15–24` сохраняет memory draft с suspended owner, а `get():31–34` запрещает чтение без active owner. Повторный `suspend(undefined)` сохраняет прежнего suspended owner. Возврат ввода разрешает только успешный `getSession` с enabled AccountDTO того же пользователя (`authentication.ts:47–50` → `activate():8–12`). Другой ID очищает Map; disabled account и explicit logout сохраняют явную очистку. Profile больше не активирует владельца при своём mount (`profile.tsx:30–41`), поэтому ожидание подтверждения аккаунта не открывает draft. Это согласует очистку закрытых серверных данных с сохранением собственного ввода после expiry, требуемым brief/планом: доступ до authenticated same-user confirmation не предоставляется.

Прочитан meaningful regression `profile.spec.tsx:90–196`: edit → настоящий axios PUT `/api/account` с Bearer A → 401 → очистка credentials/account и protected Profile unmount → отказ login → неизвестный outcome GET account → ожидающее подтверждение без Profile/draft → enabled same-user confirmation → восстановление ввода. Отдельный путь проходит повторный authenticated account 401 при уже неизвестном account ID и затем восстанавливает draft. `profile.spec.tsx:198–224` проверяет другой ID без прежнего ввода; logout и disabled-account tests проверяют уничтожение draft. Прямой regression `__tests__/locale.spec.tsx:30–42` проверяет сохранность suspended owner при `suspend(undefined)`.

`axios-interceptor.ts:29` допускает auth callback только для запроса с token и актуальной session identity. `notifications.spec.tsx:98–169` проходит list → mark-read 401 → follow-up tokenless GET 401 через реальные interceptors/custom adapter: Authorization `[Bearer A, Bearer A, undefined]`, auth callback ровно один, draft недоступен до enabled same-user login и восстанавливается после него. Tokenless response не уничтожает suspended draft. Прежний R1 regression удерживает 401 A до logout/login B и проверяет token/account/draft B; identity guard сохранён. Прежний R2 regression задерживает production dynamic import ru и после login B с loaded kk проверяет Redux, TranslatorContext, dayjs и `document.lang`; поздние side effects A по-прежнему отсечены. Подтверждённых новых рисков изменённых путей не обнаружено.

### Доказательства текущей версии и границы

Независимо прочитаны сохранённые команды, exit codes, stdout и существующие stderr, а также исходники assertions:

| Артефакты `target/cf14/`                                            | Наблюдённый результат                                                                                                                                                                                                                          |
| ------------------------------------------------------------------- | ---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `r3-followup-red.*`, `r3-followup-red-identity.*`                   | exit 1: реальные follow-up regressions — callback дважды вместо одного / draft не восстановлен после tokenless refresh и потеря suspended owner при неизвестном account. Это дополнительные R3 сценарии; не выдаются за fresh запуск reviewer. |
| `r3-followup-regression-final.*`                                    | exit 0, **7 spec / 39 tests**; assertions включают R1/R2 и перечисленные R3 цепочки.                                                                                                                                                           |
| `r3-followup-ui-final.*`                                            | exit 0, **11 spec / 59 tests**, целевой UI набор.                                                                                                                                                                                              |
| `r3-followup-typecheck-final.*`, `r3-followup-lint-final.*`         | exit 0, `tsc --noEmit` и `eslint .`.                                                                                                                                                                                                           |
| `r3-followup-build.*`                                               | exit 0, завершённая Vite сборка **750 modules**; прочитанный stderr содержит Sass/Bootstrap deprecation warnings.                                                                                                                              |
| `r3-followup-browser.*`, `r3-followup-browser/browser-results.json` | exit 0; JSON и stdout совпадают по содержанию, pageErrors `[]`. Fixture assertions подтверждают R3 restore после held account confirmation, other-user isolation и уничтожение ввода после SPA logout.                                         |

Пять заявленных stderr-файлов для final regression/UI/typecheck/lint/browser **отсутствуют**, поэтому они не названы прочитанными пустыми stderr. Само отсутствие не означает failure; положительные результаты взяты из имеющихся stdout/exit-code файлов. Последняя source правка — **10:31:10 UTC**, final regression завершён 10:31:39, UI 10:31:48, typecheck 10:31:55, lint 10:32:05, build 10:32:11. Browser script изменён 10:32:58, PNG/JSON записаны 10:33:35–41, freeze/patch — 10:36:19. Времена согласуются с проверками финальных inputs; manifest внутри процессов запусков не аттестован, поэтому криптографическое соответствие test/build inputs не доказано.

Просмотрены через `view_image` все восемь PNG именно `r3-followup-browser`: register/glyphs, shell 320/360/768/1440, profile conflict ru 360, notifications error kk 360. В этих артефактах новых визуальных дефектов не найдено; JSON содержит kk/ru/en и равенство document/body width viewport. R3 восстановление подтверждают assertions скрипта, отдельного PNG restored form нет. Все `/api` ответы browser suite подменены fixtures, поэтому ни browser assertions, ни компонентные tests не удостоверяют live CF-03/CF-12.

Дальнейшие действия для полной CF-14 остаются интеграционными: реальные CF-03 auth/profile/server logout, expiry/block/replay и CF-12 list/read с актуальными правами и unknown/conflict outcomes. Live stale responses и delayed translation chunks также не исполнялись reviewer. Bulk read-all и новые feature endpoints не требуются для закрытия R3. Полное неизменённое frontend ревью здесь не повторялось.

## История повторного ревью R1/R2 — manifest 82dca37f…

**Весь раздел ниже — архив до финального R3 fix. R1/R2 были закрыты тогда; найденный R3 теперь ADDRESSED заключением выше. Его прежний verdict и требования следующего fix не являются текущими blockers.**

Reviewer: `/root/cf14_review`, reviewer gpt-6.1-sol/ultra. Та же рабочая копия и ветка; base/HEAD `502847ff13c589c8434130306f01a0b0c050b8ee` (`502847f`). Проверена только итерация R1/R2 и её связанные auth/locale/draft пути. Код не изменён, сборки/тесты/browser servers/БД не запускались; единственная запись — этот отчёт. Рекомендация другого reviewer не использовалась как доказательство корректности.

**Закрытие прежних замечаний: CF14-R1 ADDRESSED, CF14-R2 ADDRESSED.** Старые findings ниже сохранены как история и больше не являются текущими blockers.

**Code quality: REQUIRES CHANGES — один новый подтверждённый P2 CF14-R3.** Обработка позднего 401 и translation import исправлена, но добавленная очистка drafts при актуальном 401 нарушает принятое восстановление ввода после истечения сессии и повторного входа тем же пользователем.

**Полная готовность CF-14: НЕ ПОДТВЕРЖДЕНА.** Кроме R3, остаются реальная интеграция CF-03/CF-12 и браузерная QA текущей версии. Отсутствие ещё не выполненных dependencies не мешает признать R1/R2 исправленными. Полный PASS CF-14 не выдан, задача/очередь/состояние не закрыты и не изменены.

### Freeze, scope и patch validation

Новый scope содержит 38 файлов: прежние 36 плюс новый `shared/reducers/auth-session.ts` и изменённый существующий tracked `shared/reducers/locale.spec.ts`. Из старых записей изменены только ожидаемые четыре: `config/axios-interceptor.ts`, его spec, `shared/reducers/authentication.ts`, `shared/reducers/locale.ts`; остальные **32 прежних файла совпадают со старым freeze**. Фактический frontend diff против базы — 13 tracked + 25 untracked paths, ровно новый manifest; frontend-путей вне него нет.

| Артефакт                                                  | SHA-256 before и after                                             |
| --------------------------------------------------------- | ------------------------------------------------------------------ |
| `target/cf14/review-manifest.sha256` — прежние 36 entries | `351d6455589964b0bce5cd03df8000ddbf980724627224d5e718315241ad8c8c` |
| `target/cf14/review-manifest-r1-r2.sha256` — 38 entries   | `82dca37f934d80bcc25bdbcb3d07a3f3efb82ec1d96e1304e966d84996eaf38a` |
| `target/cf14/cf14-r1-r2.diff` — шесть изменённых файлов   | `27daf45f04423e7c7d68a3d061b9f91261bc03f708b371a2eee2fc2d484e8a40` |

Before сверка: **10.10.2026 07:59:18 UTC**; 38/38 текущих source hashes совпали, старые 32 не изменены. Patch проверен в памяти: каждый context/addition и размеры hunks совпадают с текущими файлами; обратное применение восстановило точные старые SHA четырёх файлов, пустой исходник нового helper и точный `locale.spec.ts` из `git show 502847f:...`. Так проверено содержание patch включая untracked, без применения к рабочей копии и без доверия файлам snapshot исполнителя. SHA старого исходника `locale.spec.ts`: `c859f0a5b11d940ed1bb7d7cfbfb1a0ea0d463c3a4a7d94749eba46386131797`.

After сверка: **10.10.2026 08:01:43 UTC**; все три artifact SHA прежние, **38/38 source hashes и 32/32 неизменных прежних entries совпали**, HEAD прежний, frontend outside manifest `[]`. **Drift 0.** Эта сверка подтверждает reviewed freeze, а не отсутствие R3.

### Проверка закрытия R1

В `axios-interceptor.ts:15–19` request получает identity `{epoch, token}` одновременно с Authorization. На строках 27–30 response callback вызывается только для актуальной identity. Logout/login/clearToken изменяют epoch в единственном helper `auth-session.ts`; equality проверяет и epoch, и token. Старый 401 A после появления B больше не очищает B. Актуальный 401 по-прежнему очищает credentials/account, credential endpoints login/logout сохраняют исключение. Сравнение identity защищает и смену token без нового epoch; перенос epoch в отдельный модуль устраняет зависимость interceptor → полный auth reducer и не создаёт отдельный счётчик.

Regression `axios-interceptor.spec.ts:110–147` выполняет реальный axios request с custom adapter через подключённые request/response interceptors, удерживает config/401 A, проходит logout/login B и проверяет Authorization A, сохранность token B, auth/account B и draft B. API login/logout/account для B моканы, поэтому это meaningful interceptor regression, не live integration. В RED token B стал undefined; в final GREEN этот сценарий прошёл. Отдельный current-401 test проверяет logout handler, но его draft assertion содержит новую ошибку требований (R3).

Raw JWT теперь дополнительно присутствует в enumerable Axios metadata. В изменённых путях активного sink сериализации этого config/metadata не найдено; это не подтверждённая утечка и не отдельное finding.

### Проверка закрытия R2 и новых async-путей

`locale.ts:18–20` связывает выбор с latest sequence и auth identity. После dynamic import проверка на строке 24 стоит **перед** `TranslatorContext.registerTranslations` и `loaded`; строки 28–30 повторно проверяют актуальность перед изменением locale/document.lang. Поздний импорт A не меняет Redux, TranslatorContext, dayjs, lang или loadedKeys B. Для уже loaded языка B нет await: latest sequence и identity актуальны, поэтому preferred kk применяется сразу. В первоначальном prelogin `registerLocale` без смены сессии сохраняет нормальный путь; новая manual selection той же сессии отменяет более старую благодаря sequence. Устаревший thunk возвращает fulfilled без применения, а в текущих consumers нет extraReducer, повторно применяющего его payload. Проверены existing shell owner guards и profile/getSession consumers; новых подтверждённых дефектов в этом механизме не найдено.

`locale.spec.ts:109–151` действительно задерживает production dynamic import ru через module mock gate; после logout/login B с уже loaded kk отпускает A и проверяет Redux locale, TranslatorContext, dayjs и document.lang. RED показывает ru вместо kk, final GREEN проходит. Реальный browser chunk loading, same-session out-of-order choices и prelogin → profile preference не запускались: статическая проверка не подменяет эти дополнительные runtime scenarios.

### Исторический CF14-R3 — P2, теперь ADDRESSED: текущий 401 удалял ввод для повторного входа тем же пользователем

**Место:** `src/main/webapp/app/shared/reducers/authentication.ts:110` — новый `draftState.clear()` внутри `clearAuthentication`. Неверное regression expectation: `src/main/webapp/app/config/axios-interceptor.spec.ts:169`.

**Воспроизведение и цепочка:**

1. Пользователь B изменяет имя/почту в Profile, не сохраняя форму. `profile.tsx:44–49` кладёт ввод в memory-only draft с ключом B/profile/self.
2. Его восьмичасовая сессия истекает. GET account, notifications либо сохранение профиля получает актуальный 401. Новый identity guard корректно допускает callback для B.
3. `clearAuthentication:109–112` удаляет token, **очищает всю Map и activeUser**, затем очищает account/isAuthenticated. `routes.tsx:19` заменяет protected children на Navigate login; Profile размонтирован, локальный form state потерян.
4. Пользователь входит **тем же B**. `getSession:49` вызывает только `draftState.activate(B.id)`. Map уже пустая и activate её не восстанавливает. При возврате Profile effect `profile.tsx:31–41` не находит draft и подставляет серверные поля вместо несохранённого ввода.

**Ожидание:** при expiry отозвать credentials и закрытые server projections, не показывать draft во время unauthenticated состояния, но сохранить user-bound ввод только в памяти для восстановления **после authenticated входа тем же пользователем**. Вход другого пользователя и явный logout должны по-прежнему очищать чужой ввод.

**Последствие:** обычное истечение сессии во время редактирования уничтожает несохранённые изменения. Это новая регрессия данной итерации, а не прежний R1. Нормативное основание: принятый план `2026-10-08-campusflow-implementation.md:42` — ввод при expired сохраняется для того же пользователя; строка 63 — same-user re-login восстанавливает ввод, other-user очищает; `CF-14-brief.md:22` различает очистку закрытых серверных данных и возврат своего draft. `DraftState.clear():26–28` уничтожает Map, тогда как прежний `activate` уже обеспечивал очистку при другой identity.

В историческом R1 ожидаемая «очистка закрытых данных» при актуальном 401 **не означала удаления собственного memory draft после expiry**. Новое assertion на строке 169 смешивает эти требования. Его GREEN подтверждает исполнение кода, но закрепляет неправильное поведение. R3 подтверждён чтением реальной цепочки; отдельный новый same-user restore runtime/regression test не исполнялся в этом review.

**Минимальная проверка исправления прежним исполнителем:** сохранить отдельное поведение expiry и explicit logout/account change; current 401 должен очистить credentials/account и запретить protected route, но draft нельзя восстанавливать до same-user authenticated confirmation. Добавить meaningful regression: edit → current 401 → protected Profile unmount → same-user login → восстановление ввода; отдельно other-user login и explicit logout → отсутствующий старый draft. Не ослаблять stale-401 R1 guard и проверить прежние R1/R2 assertions. После fix — новые конечные checks/freeze и узкое повторное ревью; здесь исправлений нет.

### Фактические логи и границы доказательств

Прочитаны command/exit-code/stdout/stderr файлов, а не только отчёт автора:

| Артефакт                   | Наблюдённое содержание                                                                                                                                                                                                                           |
| -------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------ |
| `r1-r2-red.*`              | exit 1, 12 tests: 9 passed/3 failed. Два failure точно воспроизводят R1 (token B undefined) и R2 (ru вместо kk). Третий failure — сохранённый draft при актуальном 401; это неправильный expected результат относительно требований и основа R3. |
| `r1-r2-regression-final.*` | exit 0, 2 files / 12 tests; stderr пуст. Final sources содержат проверенные deferred assertions.                                                                                                                                                 |
| `r1-r2-10-spec-final.*`    | exit 0, **11 files / 54 tests**, stderr пуст. Несмотря на имя `10-spec`, лог показывает 11. Это целевой набор, не полный frontend suite.                                                                                                         |
| `r1-r2-typecheck-final.*`  | exit 0, `tsc -p tsconfig.typecheck.json --noEmit`; stderr пуст.                                                                                                                                                                                  |
| `r1-r2-lint-final.*`       | exit 0, `eslint .`, stderr пуст. Исторический attempt1 exit1 содержит style/no-shadow findings в тестах, финальные тесты изменены после него.                                                                                                    |
| `r1-r2-build.*`            | exit 0, Vite8.3.0, 750 modules, isolated `target/cf14/r1-r2-build`; Sass/Bootstrap deprecation/timing warnings, завершённая сборка.                                                                                                              |

Последнее source изменение — `locale.spec.ts` **07:43:26 UTC**; final regression завершён 07:43:35, final 54-test run 07:43:48, typecheck 07:43:53, lint 07:44:05, build 07:44:30. Manifest/patch созданы 07:46:48. Mtime согласуются с проверками после последних правок. Input manifest внутри запусков не записан, поэтому это version correspondence по временам + freeze, без криптографической аттестации входов тестового процесса. Собственный повторный test/build run не заявлен.

**Browser suite после R1/R2 не запускалась.** Старые browser-results/PNG из истории относятся к предыдущему freeze; в этом review они не названы fresh QA текущей версии. CF-03/CF-12 live auth/session/profile/notification integration по-прежнему unverified. Bulk read-all не требуется.

### Дальнейшие обязательные проверки

Сначала прежний исполнитель исправляет R3 и обновляет тест, сохраняющий правильное same-user восстановление. После конечных test/typecheck/lint/build и нового freeze требуется узкая перепроверка R3 без повторения всего прежнего review.

Полная CF-14 отдельно требует текущую browser QA, включая delayed real translation chunk/stale 401 и session expiry → same-user/other-user login + Back; реальные CF-03 register/login/profile/server logout/block/8h/replay и актуальную роль; реальные CF-12 list/read, локализованные тексты и приватность после отзыва доступа, 409/unknown/paging. Последующие feature routes и общий keyboard/mobile/языковой QA остаются ранее описанными интеграционными остатками. Новых дополнительных blockers помимо R3 не обнаружено.

## История первоначального ревью — прежний manifest 351d6455…

**Весь раздел ниже — архив первоначальной проверки. Его R1/R2 закрыты повторным ревью выше; прежние verdict и next step не являются текущими blockers.**

Дата: 10.10.2026, Asia/Almaty. Reviewer: `/root/cf14_review`, именованная роль reviewer, gpt-6.1-sol/ultra. Рабочая копия: `/home/museki/Документы/CampusFlow`, ветка `campusflow/implementation`. База и HEAD: `502847ff13c589c8434130306f01a0b0c050b8ee` (`502847f`).

### Исторические вердикты и границы

**Первоначальный Code quality: REQUIRES CHANGES — два подтверждённых P2 в обработке поздних результатов после смены аккаунта (теперь ADDRESSED).** Проверены фактические файлы, runtime-цепочки и тесты независимо от отчёта исполнителя. Findings ниже подтверждены статически; новый исполняемый regression test в первоначальном ревью не запускался и в тогда переданных доказательствах отсутствовал.

**Готовность требований всей CF-14: НЕ ПОДТВЕРЖДЕНА.** Оболочка, формы и fixture-проверки переданы, но остаются два замечания и обязательная реальная интеграция с CF-03/CF-12. Dependency на будущий notification endpoint не объявляется дефектом frontend. Feature routes, категории и email последующих задач также не считаются уже реализованными. Общая очередь и состояние проекта не изменялись; задача не закрыта.

Scope — ровно 36 frontend-файлов из `target/cf14/review-manifest.sha256`: 12 tracked diff paths и 24 untracked paths. Все они прочитаны как текущая реализация/тесты/словари; tracked diff сопоставлен с базой. Вне manifest frontend-изменений нет, неизменённых записей в manifest нет. Java, миграции, backend-тесты и изменения документов не включены в verdict. Для цепочек прочитан неизменённый `app/index.tsx`, подключающий interceptor и первоначальную локаль; это контекст, не расширение области изменений.

Прочитаны `PROJECT_STATE.md`, `TASKS.md`, CF-14 brief/report и релевантные критерии принятого плана, `CAMPUSFLOW_DESIGN.md`, `UI_UX_DESIGN.md`. Сохранённое состояние о приостановке сверено с фактическим наличием непринятых изменений. Применён `/home/museki/.codex/skills/frontend-design/SKILL.md`; принятое проектом Swiss-направление имеет приоритет. Review не изменяет код, не запускает Maven/npm сборки, browser server, БД или чужие процессы. Единственный записанный файл — этот отчёт.

### Исторические замечания (R1/R2 теперь ADDRESSED)

### CF14-R1 — P2: поздний 401 старой сессии удаляет credentials нового аккаунта

**Место:** `src/main/webapp/app/config/axios-interceptor.ts:24` (вызов `onUnauthenticated` на строке 25). Связанная очистка: `src/main/webapp/app/shared/reducers/authentication.ts:112` → `clearAuthToken` на строках 32–35 и `clearAuth` на строке 124. Подключение callback: `src/main/webapp/app/index.tsx:20`.

**Условия и воспроизведение:**

1. Аккаунт A выполняет защищённый запрос, например GET `/api/account` или `/api/notifications`. Request interceptor на строках 12–15 записывает Bearer A в `config.headers.Authorization`. Удержать ответ с HTTP 401; сессия A может быть отозвана/истечь либо ответ уже сформирован и задержан сетью.
2. Завершить logout A, затем login B. `authentication.ts:85–87` меняет epoch и сохраняет token B в sessionStorage; успешный GET account подтверждает B.
3. Доставить сохранённый 401 запроса A. Response interceptor проверяет лишь status и URL, не сравнивая Authorization/epoch исходного запроса с текущей сессией.
4. Callback безусловно вызывает `clearAuthentication`: token B удаляется, epoch увеличивается, account B очищается. Защищённый route переводит B на login с сообщением об истечении его сессии.

**Ожидание:** старый запрос A не меняет sessionStorage и auth state B. Актуальный 401 B по-прежнему должен очищать его сессию и закрытые данные.

**Последствие:** валидная новая сессия самопроизвольно прекращается после смены аккаунта/повторного входа. Epoch/requestId-проверки `getAccount` на строках 145–159 не защищают: interceptor удаляет B до обработки rejected action, после чего reducer лишь игнорирует устаревший action. GET/PUT account, notification list/read и reconciliation GET проходят этот handler; исключение для `api/auth/login` и `api/auth/logout` на строке 23 их не охватывает.

**Доказательства и пробел:** текущий interceptor spec проверяет обычный 401 и исключения login/logout, но не порядок A → logout → B → поздний 401. Auth spec с поздним GET проверяет успешный ответ через spy, обходя глобальный interceptor. Нужен deferred regression test именно подключённого interceptor с request token A и current token B, плюс проверка актуального 401 B. Исправление — прежнему frontend-исполнителю.

### CF14-R2 — P2: задержанный перевод A меняет язык уже вошедшего B

**Место:** `src/main/webapp/app/shared/reducers/locale.ts:25` после `await registerTranslations(locale)` на строке 22. Вызов выбора языка: `src/main/webapp/app/modules/campusflow/shell/app-shell.tsx:160`; проверка владельца на строке 165 происходит после завершения thunk.

**Условия и воспроизведение:**

1. Приложение открыто на kk, этот язык уже в `loadedKeys`: `index.tsx:17` ожидает `registerLocale` перед первым рендером. Аккаунт A выбирает ещё не загруженный ru в верхней панели.
2. Задержать загрузку translation module/chunk ru. `setLocale(ru)` остановлен на dynamic import; selector отключён, но logout остаётся доступным.
3. Выйти из A и войти B с `preferredLocale: kk`. `getSession` применяет kk. Поскольку kk уже загружен, `setLocale(kk)` сразу dispatch-ит `updateLocale(kk)` без отложенного import.
4. Отпустить ru chunk. Старый `setLocale(ru)` без generation/session-owner-проверки dispatch-ит `updateLocale(ru)`.

**Ожидание:** после входа B его профильный kk имеет приоритет; поздний выбор A не меняет B и `document.lang`.

**Последствие:** интерфейс B, `TranslatorContext`, dayjs и `document.lang` становятся ru при сохранённом kk. Это не только локальное состояние компонента: reducer на строках 34–41 непосредственно меняет глобальную локаль и document.lang; строка 26 thunk повторяет lang. Owner/epoch guard shell на строке 165 выполняется позднее и не отменяет `updateLocale`. Повторного effect, возвращающего `preferredLocale` B, нет: App fetch effect зависит только от dispatch, shell effect по account.id/isAuthenticated сбрасывает feedback, а не локаль.

**Доказательства и пробел:** существующий deferred shell test удерживает ответ language PUT, когда перевод уже применён; он не удерживает translation import. Кодовая цепочка подтверждена чтением, браузерный/regression прогон этого сценария отсутствует. Нужен контроль latest selection/session ownership внутри асинхронного применения локали и deferred regression test с задержанным module load A, быстрым kk B и проверкой `currentLocale`/`document.lang`. Исправление — прежнему исполнителю.

### Историческое сопоставление с критериями готовности

| Требование                                              | Checked / unverified                                                                                                                                                                                                                                                                                                                                                                                                                          |
| ------------------------------------------------------- | --------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| Swiss, белый/синий, sans, тонкие линии, честный контент | Checked: CSS и восемь сохранённых PNG визуально просмотрены. Палитра и структура соответствуют выбранному направлению; нет выдуманных показателей/этапов. Обзор честно сообщает о незавершённом feature. Реальная линия Milestone относится к CF-15.                                                                                                                                                                                          |
| Ролевая навигация, прямые routes, безопасный возврат    | Checked статически: STUDENT/MENTOR/ADMIN, без глобального LEADER; Access guards и `safeReturnUrl` блокируют внешний origin, `//`, backslash, login/logout возврат. Specs/браузер доказывают часть fixture-сценариев, включая запрет ADMIN для STUDENT. Реальные роли и feature-доступ unverified.                                                                                                                                             |
| Единый активный login, sessionStorage, logout, секреты  | Checked: routes используют CampusFlow login; legacy login не подключён к текущим маршрутам. Token берётся только из sessionStorage, local token удаляется; server logout вызывается и unknown исход сообщается честно. Logger не печатает action payload/meta с паролем/JWT. Свежий auth/session epoch защищает успешные account replies, но R1 остаётся. Реальные 8h/sid/block/replay unverified.                                            |
| Формы и пароль                                          | Checked: ввод сохраняется при смене locale; пароль отправляется без trim/truncate, подтверждение и 4–100 Unicode characters/72 UTF-8 bytes валидируются. Клиентские required/email ошибки имеют локализованный текст и ARIA-связь. Реальная server validation/normalization и полный mapping ошибок unverified.                                                                                                                               |
| Browser/profile locale, document.lang, даты/числа       | Checked: первый поддерживаемый региональный язык, kk fallback, ручной выбор и применение preferredLocale, Intl даты/числа. Текущие kk/ru/en имеют **84 одинаковых ключа**, прочитаны непосредственно. R2 остаётся. Полная языковая вычитка, все server errors, категории/notification системные тексты/email unverified.                                                                                                                      |
| loading/empty/error/denied/conflict/expired/unknown     | Checked: отдельные RequestState и 403/404 без раскрытия существования; unavailable API не подменяется empty. Profile/locale unknown исход сверяется GET, version rebase требует явного выбора; кнопка новой записи заблокирована до разрешения unknown. Полные runtime-сценарии с backend unverified.                                                                                                                                         |
| Черновики, смена аккаунта, истечение                    | Checked: memory-only Map с user/form/object key, очистка при activate другого user и explicit logout/disabled account, same-user восстановление через Profile. Locale switching сохраняет ввод. Browser Back и полный реальный 401 → повторный вход тем же/другим пользователем unverified; R1 нарушает изоляцию обработки старой сессии.                                                                                                     |
| Notifications list/read и гонки                         | Checked: canonical list/read без bulk; request identity/page guard, актуальная page ref после успешного delayed mark-read; unknown/conflict сопровождаются перечитыванием. Payload title/body не автопереводится клиентом. Fixture tests подтверждают известные paging races. Реальный CF-12, локализованный read, текущая приватность старого payload и переход к разрешённому объекту unverified.                                           |
| Keyboard/mobile/accessibility                           | Checked: skip target, семантические labels, error ARIA, focus-visible, menu focus/Tab loop/Escape/return, inert для закрытого меню, reduced-motion CSS. Browser script действительно проверяет Enter/open/Escape и widths 320/360/768/1440; PNG не показывают clipping на этих сохранённых состояниях. Screen reader, 200% zoom, все длинные runtime-строки, измерение контраста/всех touch targets и полная role/browser матрица unverified. |

### История исправлений до R1/R2

Текущие исходники и regression specs подтверждают закрытие переданных известных проблем: типизированные login outcomes; успешный поздний account reply после logout; versioned locale PUT и reconciliation; оба profile unknown пути; out-of-order notification GET; locale retry A → B; поздний language PUT после logout; успешный delayed mark-read после смены страницы; блокировка нового locale PUT до успешной сверки unknown.

Это узкое закрытие конкретных ранее обнаруженных путей. R1 расположен в глобальном error interceptor, R2 — внутри загрузки translation module; тесты успешных GET/отложенного PUT эти пути не покрывают.

### Доказательства предыдущего freeze (не текущий browser QA)

Изучены реальные stdout/stderr/meta, а не только таблица автора:

| Артефакт                                                                         | Что он действительно подтверждает                                                                                                                                                                                                                                                                                 |
| -------------------------------------------------------------------------------- | ----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `target/cf14/p2-10-spec.*`                                                       | meta exit 0; stdout: Vitest 5.0.0, **10 spec files / 46 tests**, без failures. Это целевой набор, не доказательство полного frontend suite.                                                                                                                                                                       |
| `target/cf14/p2-targeted.*`, `p2-reconciliation-regression-{red,green}.*`        | Последний targeted набор 14 тестов; RED содержит реальное падение disabled selector после failed reconciliation, последующий GREEN. Исторический RED не выдан за текущее падение.                                                                                                                                 |
| `target/cf14/p2-typecheck.*`                                                     | meta exit 0; stdout `tsc -p tsconfig.typecheck.json --noEmit`, stderr пуст.                                                                                                                                                                                                                                       |
| `target/cf14/p2-lint.*`                                                          | meta exit 0; stdout `eslint .`, stderr пуст.                                                                                                                                                                                                                                                                      |
| `target/cf14/p2-build.*`                                                         | meta exit 0; Vite 8.3.0, 749 transformed modules, завершённый isolated build. stderr содержит Sass/Bootstrap deprecation и timing warnings, не compilation failure.                                                                                                                                               |
| `target/cf14/browser-check.mjs`, `browser-check-final.*`, `browser-results.json` | meta exit 0, stderr пуст; final stdout JSON точно совпадает с results. `pageErrors: []`; 320/360/768/1440 без document/body horizontal overflow в измеренном overview. Все `/api/` запросы перехватываются; регистрационная форма и переключение языков проверены, но успешный реальный register POST не доказан. |
| Восемь PNG                                                                       | Просмотрены через view_image: register 320 kk, glyphs regular/bold, shell 320/360/768/1440, profile conflict 360 ru, notifications error 360 **ru**. Glyph fixture добавляется самим script, реальные формы отдельно содержат казахское имя.                                                                      |

Последнее изменение frozen source — `shell.spec.tsx`, 09.10.2026 **20:43:03 UTC** (10.10 01:43:03 Almaty). GREEN завершён 20:43:08 UTC, typecheck/lint 20:43:18, build 20:43:23, 10-spec 20:43:33. Final browser results/PNG обновлены 20:44:11–20:44:16; manifest создан 20:44:23. Эти времена согласуются с проверками после последних правок. Логи не содержат собственного input manifest для каждого запуска, поэтому связь версии устанавливается mtime + текущим frozen manifest, а не криптографической аттестацией входов того процесса. Review не заявляет свежего собственного npm/Maven/browser прогона.

Число «78 ключей» в отчёте автора устарело: в frozen словарях 84. Подпись автора «Ошибка уведомлений, kk» тоже не совпадает с просмотренным PNG (ru). Это уточнения границ доказательств, отдельными code-blockers не считаются. Fixture run не доказывает полную вычитку всех страниц/ошибок на всех языках.

### Hash before / after первоначального freeze

| Проверка                        | Результат                                                                                                                     |
| ------------------------------- | ----------------------------------------------------------------------------------------------------------------------------- |
| Before, 10.10.2026 07:10:25 UTC | SHA-256 manifest `351d6455589964b0bce5cd03df8000ddbf980724627224d5e718315241ad8c8c`; `sha256sum --check` exit 0, 36/36 OK.    |
| After, 10.10.2026 07:14:11 UTC  | Тот же manifest SHA-256; независимый SHA-256 расчёт 36/36 совпал; HEAD неизменён.                                             |
| Diff/untracked before и after   | Ровно 12 tracked + 24 untracked frontend paths; changed outside manifest = `[]`; manifest without change = `[]`. **Drift 0.** |

### Исторический следующий шаг первоначального review

Вернуть R1/R2 прежнему frontend-исполнителю; проверить исправления с meaningful deferred regression tests, затем обновить frozen manifest и повторить проверки на конечной версии. Не распространять этот verdict на будущий diff.

Для полной приёмки отдельно нужны: реальные register/login/profile/logout CF-03; eight-hour expiry, replay после server logout/block, актуальная роль и same-user/other-user drafts + Back; CF-12 list/read на kk/ru/en со снятием доступа к старому payload, 409/unknown и paging; доступные feature routes для всех targetType, включая MILESTONE/MEMBERSHIP_REQUEST (TASK сейчас ведёт в My Tasks). Затем complete runtime keyboard/mobile/языковая QA по утверждённым требованиям. CF-02 PASS и компонентные/API fixtures эти остатки не закрывают.

Необязательных улучшений, выдаваемых за блокирующие дефекты, нет. Код, очередь и состояние не изменялись.
