# CF-01 — отчёт исполнителя

Обновлено: 09.10.2026, Asia/Almaty. Ветка `campusflow/implementation`, исходный commit документов `cb16ea4`. Ответственный за общие `PROJECT_STATE.md` и `TASKS.md` — координатор; эти файлы исполнитель не менял. Commit scaffold также сделает координатор после ревью.

**Статус: обязательные CF-01 runtime-проверки прошли; ожидается итоговое независимое ревью и фиксация координатором.** Основа JHipster 9.4.0 с требуемыми технологиями создана. После настройки штатного доступа к Docker полный `./mvnw -ntp verify` на Java 21 завершился exit 0: 46 unit и 117 integration tests без failures/errors/skips, в том числе `BootstrapIT` 2/2 на настоящем PostgreSQL 18.6. Отдельно прошли тест сохранности Compose volume, live JWT/OpenAPI и Playwright 41/41. Первоначальный отказ Testcontainers от 08.10 описан ниже как исторический результат до настройки Docker.

## Изменения

- Сгенерирован монолит JHipster 9.4.0: React/TypeScript, Java 21, Spring Boot 4.1.1, Maven, JWT, Liquibase, PostgreSQL dev/prod, Playwright, i18n en/ru и admin UI. Параметры и фактические пути — в [generation-baseline.md](generation-baseline.md). Исходные документы планирования сохранены.
- Добавлены `package-lock.json` и команды `typecheck`, `test:ui`, `build:ui`, `test:e2e`, `api:generate`, `api:check`, `test:tools`; существующий `lint` используется напрямую. `docker:db:down` сохраняет volume, удаление данных вынесено в явно названный `docker:db:reset`.
- Отдельный `tsconfig.typecheck.json` отключает project references только для проверки основного приложения без emit. Прямой `tsc --noEmit --project tsconfig.json` в генерации выдавал TS6305 по не созданным `.d.ts` для `tsconfig.vitest.json`; `tsc --build --noEmit` дополнительно выдавал TS6310. Исходные настройки сборки генератора не переписаны.
- `scripts/openapi.mjs` экспортирует защищённый `/v3/api-docs` по JWT администратора и сравнивает сохранённый JSON с работающим API. Три локальных теста написаны до реализации: RED из-за отсутствующего скрипта, затем GREEN на generate, расхождение и совпадение.
- `BootstrapIT.loadsContextAndMigratesPostgres` через существующий `DatabaseTestcontainer` проверяет продукт БД, имя базы, записи Liquibase, таблицу `jhi_user`, admin API и OpenAPI. Второй тест требует 401 для анонимного клиента. Оба прошли на настоящем PostgreSQL 18.6 в итоговом `verify`.
- Jib runtime image выровнен с Java 21, `.superpowers/` игнорируется Git, README описывает воспроизводимый запуск. Удалён неиспользуемый `eslint-disable` из сгенерированного `routes.tsx`.
- В `pom.xml` закреплён `commons-text` 1.15.0 для обеих цепочек Liquibase 5.0.3 и opencsv 5.12.0. Это устраняет обнаруженный Maven Enforcer `dependencyConvergence` без отключения правила и без понижения версии прямой зависимости Liquibase.
- По замечанию независимого ревью PostgreSQL получил именованный Compose volume `postgresql-data:/var/lib/postgresql`; этот volume объявлен в `postgresql.yml`, `services.yml` и `app.yml`, так как последние два используют `extends`. Скрипт `docker:db:down` не использует `-v`, а удаление данных остаётся явной командой `docker:db:reset`. README исправлен: стандартный `./mvnw` запускает dev-сборку клиента.
- Совместимые dev-зависимости обновлены до `concurrently@10.0.6` и `sass@1.105.1` с новым lockfile. `generator-jhipster@9.4.0` и `vite-plugin-static-copy@4.1.1` не понижались.
- Portable Temurin 21.0.12.1+1 и Node 24.21.0 восстановлены из официальных архивов в игнорируемом `/.tools/`, оба SHA-256 совпали с baseline; системные Java/Node не менялись. Из живого разрешённого API сохранён [OpenAPI 3.1 контракт](../api/openapi.json) без JWT.

## Проверки и доказательства

Первоначальные npm-команды 08.10 запускались с Node 24.21.0/npm 11.19.0; Maven — с Temurin 21.0.12.1+1/Maven Wrapper 3.9.16. Portable инструменты тогда находились в `/tmp/campusflow-node24` и `/tmp/campusflow-jdk21`, а генератор 9.4.0 — в `/tmp/campusflow-tools`. Для итогового runtime-прогона 09.10 Temurin 21.0.12.1+1 и Node 24.21.0/npm 11.19.0 восстановлены в `/.tools/`. Скачанные архивы сверены с официальными SHA-256 (см. baseline); обычный запуск требует эквивалентные версии на PATH.

| Проверка | Результат |
| --- | --- |
| `jhipster --version` из установленного пакета | `9.4.0`, exit 0; генерация завершилась сообщениями Boot 4.1.1 и React 19.3.0 |
| `./mvnw -version` на JDK 21 | Maven 3.9.16, Java 21.0.12.1, exit 0 |
| `./mvnw -ntp help:effective-pom -Doutput=/tmp/campusflow-effective-pom.xml` | exit 0; `java.version=21`, Boot `4.1.1`, `junit-jupiter.version=6.0.3` |
| `./mvnw -ntp dependency:tree -Dincludes=org.junit.jupiter,org.junit.platform` | exit 0; `spring-boot-starter-test:4.1.1` ведёт к Jupiter API/engine/params `6.0.3` и Platform `6.0.3`; дерево `/tmp/campusflow-junit-dependency-tree.txt` |
| `./mvnw -ntp validate` после pin `commons-text` | exit 0; Maven Enforcer `DependencyConvergence passed` |
| `npm install --package-lock-only --ignore-scripts --no-audit --no-fund`, затем `npm ci --no-audit --no-fund` до fix round | exit 0; тогда 740 пакетов установлено по lockfile. Итоговая установка после fix round приведена ниже |
| `./mvnw -ntp test` | exit 0; Java 21 release 21, JUnit Platform provider; **46 tests, 0 failures/errors/skips**. Повтор после pin `commons-text` также exit 0; XML в `target/surefire-reports/` |
| `npm run typecheck` | exit 0 с `tsconfig.typecheck.json` |
| `npm run build:ui` | exit 0; Vite 8.3.0, 783 modules, production bundle в `target/classes/static` |
| `npm run test:ui` | exit 0; Vitest 5.0.0, **17 files/133 tests passed**; отчёт `target/test-results/TESTS-results-vitest.xml` |
| `npm run lint` после последней правки | exit 0, **0 errors/0 warnings**. Первый прогон дал одно generated предупреждение `eslint-disable`, оно исправлено; промежуточная ошибка форматирования нового скрипта также исправлена и проверена повторно |
| `npm run test:tools` после последней правки | exit 0, **3/3 tests passed** с локальным HTTP API и проверкой JWT-заголовка |
| `./mvnw -ntp verify` 08.10 до настройки Docker | **exit 1**, unit **46/46**, Failsafe **117 tests: 9 passed, 108 context errors**; `BootstrapIT` 2 errors до выполнения assertions. Причина — `Could not find a valid Docker environment`. Итоговый успешный прогон 09.10 приведён ниже |

После fix round 1 (08–09.10.2026) выполнены следующие **затронутые клиентские проверки** на обновлённом `package-lock.json`. Все шесть exit codes ниже наблюдались непосредственно при запуске 08.10; 09.10 логи прочитаны повторно, suite без новых исходных изменений не запускались. Логи сохранены в `target/cf01/`.

| Команда | Exit code и свидетельство |
| --- | --- |
| `npm ci` | **0**, 745 пакетов; [`npm-ci.log`](../../target/cf01/npm-ci.log) |
| `npm run typecheck` | **0**, [`typecheck.log`](../../target/cf01/typecheck.log) |
| `npm run build:ui` | **0**, Vite собрал 783 модуля за 46.33 с; [`build-ui.log`](../../target/cf01/build-ui.log) |
| `npm run test:ui` | **0**, Vitest 17 файлов/133 теста; [`test-ui.log`](../../target/cf01/test-ui.log), XML `target/test-results/TESTS-results-vitest.xml` |
| `npm run lint` | **0**, ошибок и предупреждений ESLint нет; [`lint.log`](../../target/cf01/lint.log) |
| `npm run test:tools` | **0**, 3/3 теста; [`test-tools.log`](../../target/cf01/test-tools.log) |

Сборка с Sass 1.105.1 успешна, но генерирует deprecation warnings для `@import`, устаревших функций цветов и синтаксиса `if()` в существующих SCSS приложения и Bootstrap (312 повторов скрыты Sass). Конкретной несовместимости с этой версией не обнаружено. `npm ci` предупредил о трёх неразрешённых lifecycle scripts (`@parcel/watcher`, `@scarf/scarf`, `unrs-resolver`); последующие проверки прошли без их разрешения.

Статическая проверка Compose после исправления: `docker compose -f src/main/docker/{postgresql,services,app}.yml config --quiet` выполнена **отдельно для каждого файла**, все три команды дали **exit 0** вне sandbox, без вывода. Точные команды и exit codes сохранены в [`target/cf01/compose-config.log`](../../target/cf01/compose-config.log). Внутри sandbox snap-confine прекращает каждый вызов до разбора YAML; в разрешённом внешнем вызове статическая проверка успешна. Это не доказывает сохранность контрольной записи при реальном `down/up`.

До настройки Docker сохранённые XML были повторно прочитаны координатором 09.10: Surefire 9 файлов/46 тестов без failures/errors/skips, JVM 21.0.12.1 и Jupiter engine 6.0.3; прежний Failsafe 14 файлов/117 тестов/108 errors, оба теста `BootstrapIT` остановились до assertions. Временные `/tmp/campusflow-*` с JDK, Node, effective POM, dependency tree, Maven и audit логами после смены дня исчезли. Эти факты относятся только к первому прерванному окружением этапу; успешный runtime-прогон ниже создал новые XML.

Ранее Docker в sandbox завершался ошибкой snap `read-only XDG_RUNTIME_DIR`, а внешний клиент 29.8.0 получал `permission denied` для `unix:///var/run/docker.sock`. Пользователь настроил штатный доступ; 09.10 `docker info` вне sandbox вернул daemon 29.8.0 с exit 0. Внутри sandbox snap-confine по-прежнему не запускает Docker, поэтому runtime-команды выполнены разрешённым внешним способом. Исполнитель не менял системные права или группы.

## Итоговые runtime-проверки 09.10.2026

После восстановления toolchain первый `verify` был прерван вместе с предыдущим turn на этапе Surefire, без Failsafe и без итогового exit code; его лог сохранён как `target/cf01/verify-interrupted.log`. Повторный **непрерванный** прогон дал следующие результаты:

| Проверка | Фактический результат и свидетельство |
| --- | --- |
| `docker info` вне sandbox | exit 0, Docker daemon 29.8.0 |
| `./mvnw -ntp verify` с `JAVA_HOME=.tools/jdk21` | **exit 0, BUILD SUCCESS**; Enforcer `DependencyConvergence passed`, Surefire **46/46**, Failsafe **117/117**, ноль failures/errors/skips. [`verify-runtime.log`](../../target/cf01/verify-runtime.log), [`verify-runtime.exit`](../../target/cf01/verify-runtime.exit) |
| `BootstrapIT` внутри Failsafe | **2/2 passed** на Testcontainers `postgres:18.6`; контейнер реально стартовал с JDBC `localhost:32769/campusflow` в этом прогоне, Liquibase и assertions БД/API исполнены. XML `target/failsafe-reports/TEST-com.campusflow.BootstrapIT.xml` содержит JVM 21.0.12.1 и `junit-jupiter-engine-6.0.3.jar` |
| Актуальные XML | Surefire 9 файлов/46 тестов; Failsafe 14 файлов/117 тестов; в обоих наборах 0 errors/failures/skips |
| Изолированная проверка Compose volume | Project `cf01-persistence-20261009` создал только свой volume `cf01-persistence-20261009_postgresql-data` на `/var/lib/postgresql`. `up --wait`, CREATE/INSERT, обычный `down`, повторный `up --wait` и SELECT дали exit 0; SELECT вернул контрольный `cf01-20261009`. Затем **только этот тестовый project** удалён `down -v` exit 0; `docker volume inspect` подтвердил отсутствие его volume (ожидаемый exit 1). [`compose-persistence.log`](../../target/cf01/compose-persistence.log) |
| Live JWT и OpenAPI | На локальном dev-приложении анонимный `/v3/api-docs` вернул 401; вход администратора вернул 200 и JWT (не выведен и не сохранён); с JWT `/api/account`, `/api/admin/users` и `/v3/api-docs` вернули 200. API выдаёт OpenAPI 3.1.0 с 12 paths. `npm run api:generate` и `npm run api:check` оба exit 0 через документированный `http://localhost:8080`; контракт [docs/api/openapi.json](../api/openapi.json). [`live-api.log`](../../target/cf01/live-api.log), [`live-api.exit`](../../target/cf01/live-api.exit) |
| `npm run test:e2e` | **exit 0, Playwright Chromium 41/41 passed** против работающего :8080. Браузер скачан только в игнорируемый `.tools/playwright-browsers`. [`playwright.log`](../../target/cf01/playwright.log), [`playwright.exit`](../../target/cf01/playwright.exit) |

Dev PostgreSQL `campusflow-postgresql-1` и приложение на `:8080` оставлены работающими для последующих локальных демонстрационных/API-проверок координатора; старт БД — [`demo-db.log`](../../target/cf01/demo-db.log), сервер — [`demo-app.log`](../../target/cf01/demo-app.log). Это отдельный обычный dev volume `campusflow_postgresql-data`; его **не** очищали. Архивы JDK/Node и браузерный кеш находятся в игнорируемом `/.tools/`, не в Git.

В ходе Maven frontend `npm install` на итоговом lockfile показал сводку **12 advisories (8 high, 4 critical)**. Это вывод установщика, а не детальный повторный `npm audit`/доказательство уязвимости runtime. Расклад старого audit ниже остаётся историей до обновления `concurrently` и Sass.

Read-only `npm audit --json` **до fix round** завершился ожидаемым exit 1: **15 dev/build graph advisories (9 high, 6 critical)**. `npm audit --omit=dev --json` тогда завершился exit 0 с **0 production advisories**. Это историческая классификация npm graph до обновления двух зависимостей; временные JSON в `/tmp/campusflow-npm-audit*.json` более не доступны. Аудит после fix round не запускался, поэтому его численные результаты здесь не заявляются.

| Прямая dev-зависимость | Advisory и аудит исправления |
| --- | --- |
| `concurrently@10.0.5` до fix round | Critical через `shell-quote` [GHSA-pqg4-j6r4-53mv](https://github.com/advisories/GHSA-pqg4-j6r4-53mv); совместимое обновление до `10.0.6` применено и проверено клиентскими командами выше |
| `sass@1.77.6` до fix round | High через `chokidar`/`braces` [GHSA-vfj7-8cjw-p6xm](https://github.com/advisories/GHSA-vfj7-8cjw-p6xm); обновление до `1.105.1` применено, build проходит с deprecation warnings |
| `generator-jhipster@9.4.0` | Critical/High через `simple-git`, Yeoman и glob-пакеты; audit предлагает только откат на `7.9.4`, несовместимый с утверждённой Spring Boot 4 основой |
| `vite-plugin-static-copy@4.1.1` | High через `chokidar`/`braces`; audit предлагает `0.2.0`, несовместимый major-откат |

Остальные 11 записей прежнего audit — транзитивные звенья этих цепочек. Автоматическое `npm audit fix --force` не применялось; откат JHipster/Vite plugin менял бы выбранную основу. Исходное предупреждение Maven Enforcer для `commons-text` через Liquibase/opencsv устранено управлением версией 1.15.0 и повторным `validate`. Оставшиеся длинные Ant property warnings исходят из generated Maven plugin и не являются ошибкой проверок.

## Передача координатору и границы CF-01

Обязательные проверки основы CF-01 теперь выполнены на итоговых файлах: Java 21/Boot 4/JUnit 6, реальный PostgreSQL/Liquibase, Compose persistence, live OpenAPI и Playwright. Существенных новых исходных ошибок при runtime-прогонах не обнаружено. Нужны финальное независимое ревью добавленного OpenAPI контракта, изменений `.gitignore` и этого отчёта, затем фиксация координатором. Локальные `target/cf01/` и `/.tools/` игнорируются Git; численные результаты и команды продублированы здесь для сохранения свидетельств после очистки временных файлов.

Полный казахский словарь, восьмичасовая отзывная сессия, роли CampusFlow и бизнес-функции относятся к последующим CF-задачам. Сводка npm advisories требует отдельного планового разбора, если координатор включит его в будущий scope; она не меняет результат функциональных CF-01 gates.
