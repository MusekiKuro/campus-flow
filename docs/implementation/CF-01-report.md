# CF-01 — отчёт исполнителя

Обновлено: 09.10.2026, Asia/Almaty. Ветка `campusflow/implementation`, исходный commit документов `cb16ea4`. Ответственный за общие `PROJECT_STATE.md` и `TASKS.md` — координатор; эти файлы исполнитель не менял. Commit scaffold также сделает координатор после ревью.

**Статус: частично проверено, обязательный PostgreSQL gate заблокирован доступом к Docker daemon.** Основа JHipster 9.4.0 с требуемыми технологиями создана; Java unit, npm install/typecheck/build/UI tests проходят. Полный `./mvnw verify` запущен и завершился exit 1: Testcontainers не получил доступ к Docker, поэтому `BootstrapIT` скомпилирован, но его проверки PostgreSQL, Liquibase, защищённого API и OpenAPI не исполнились. CF-01 нельзя считать завершённой.

## Изменения

- Сгенерирован монолит JHipster 9.4.0: React/TypeScript, Java 21, Spring Boot 4.1.1, Maven, JWT, Liquibase, PostgreSQL dev/prod, Playwright, i18n en/ru и admin UI. Параметры и фактические пути — в [generation-baseline.md](generation-baseline.md). Исходные документы планирования сохранены.
- Добавлены `package-lock.json` и команды `typecheck`, `test:ui`, `build:ui`, `test:e2e`, `api:generate`, `api:check`, `test:tools`; существующий `lint` используется напрямую. `docker:db:down` сохраняет volume, удаление данных вынесено в явно названный `docker:db:reset`.
- Отдельный `tsconfig.typecheck.json` отключает project references только для проверки основного приложения без emit. Прямой `tsc --noEmit --project tsconfig.json` в генерации выдавал TS6305 по не созданным `.d.ts` для `tsconfig.vitest.json`; `tsc --build --noEmit` дополнительно выдавал TS6310. Исходные настройки сборки генератора не переписаны.
- `scripts/openapi.mjs` экспортирует защищённый `/v3/api-docs` по JWT администратора и сравнивает сохранённый JSON с работающим API. Три локальных теста написаны до реализации: RED из-за отсутствующего скрипта, затем GREEN на generate, расхождение и совпадение.
- `BootstrapIT.loadsContextAndMigratesPostgres` через существующий `DatabaseTestcontainer` проверяет продукт БД, имя базы, записи Liquibase, таблицу `jhi_user`, admin API и OpenAPI. Второй тест требует 401 для анонимного клиента. Оба зависят от настоящего PostgreSQL и пока не прошли из-за Docker.
- Jib runtime image выровнен с Java 21, `.superpowers/` игнорируется Git, README описывает воспроизводимый запуск. Удалён неиспользуемый `eslint-disable` из сгенерированного `routes.tsx`.
- В `pom.xml` закреплён `commons-text` 1.15.0 для обеих цепочек Liquibase 5.0.3 и opencsv 5.12.0. Это устраняет обнаруженный Maven Enforcer `dependencyConvergence` без отключения правила и без понижения версии прямой зависимости Liquibase.
- По замечанию независимого ревью PostgreSQL получил именованный Compose volume `postgresql-data:/var/lib/postgresql`; этот volume объявлен в `postgresql.yml`, `services.yml` и `app.yml`, так как последние два используют `extends`. Скрипт `docker:db:down` не использует `-v`, а удаление данных остаётся явной командой `docker:db:reset`. README исправлен: стандартный `./mvnw` запускает dev-сборку клиента.
- Совместимые dev-зависимости обновлены до `concurrently@10.0.6` и `sass@1.105.1` с новым lockfile. `generator-jhipster@9.4.0` и `vite-plugin-static-copy@4.1.1` не понижались.

## Проверки и доказательства

Все npm-команды ниже запускались с Node 24.21.0/npm 11.19.0; Maven — с Temurin 21.0.12.1+1/Maven Wrapper 3.9.16. Portable инструменты находились в `/tmp/campusflow-node24` и `/tmp/campusflow-jdk21`; обычный запуск требует эквиваленты на PATH. Генератор 9.4.0 установлен в `/tmp/campusflow-tools`. Скачанные JDK/Node сверены с официальными SHA-256 (см. baseline).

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
| `./mvnw -ntp verify` | **exit 1**, unit **46/46**, Failsafe **117 tests: 9 passed, 108 context errors**; `BootstrapIT` 2 errors до выполнения assertions. Причина — `Could not find a valid Docker environment`; XML в `target/failsafe-reports/` |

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

Сохранившиеся XML отчёты повторно прочитаны координатором 09.10: Surefire 9 файлов/46 тестов без failures/errors/skips, JVM 21.0.12.1 и Jupiter engine 6.0.3; Failsafe 14 файлов/117 тестов/108 errors, оба теста `BootstrapIT` остановлены до assertions. Файлы `target/` доступны в этой рабочей копии. Временные `/tmp/campusflow-*` с JDK, Node, effective POM, dependency tree, Maven и audit логами после смены дня отсутствуют; их команды и исторические результаты приведены выше, но исходные временные файлы более не доступны для повторного просмотра. Новый Maven run 09.10 не выполнялся, так как Java/POM не менялись после успешного unit прогона, а Docker gate остаётся закрытым.

Docker в sandbox завершился ошибкой snap `read-only XDG_RUNTIME_DIR`; в разрешённом внешнем запуске клиент Docker 29.8.0 ответил `permission denied` для `unix:///var/run/docker.sock`. Testcontainers 2.0.5 в `verify` обнаружил тот же недоступный socket и остановил контекст до подключения/миграций. Диагностика координатора 09.10 показала уже установленный Docker snap 29.8.0 (rev 3613) и работающий `docker.dockerd`; socket принадлежит `root:root` с mode `660`, группа `docker` отсутствует. Требуется штатно настроить доступ текущего пользователя к существующему daemon; переустановка Docker не нужна. Обычный sudo без пароля и rootless runtime недоступны. Права/группы исполнитель не менял.

Read-only `npm audit --json` **до fix round** завершился ожидаемым exit 1: **15 dev/build graph advisories (9 high, 6 critical)**. `npm audit --omit=dev --json` тогда завершился exit 0 с **0 production advisories**. Это историческая классификация npm graph до обновления двух зависимостей; временные JSON в `/tmp/campusflow-npm-audit*.json` более не доступны. Аудит после fix round не запускался, поэтому его численные результаты здесь не заявляются.

| Прямая dev-зависимость | Advisory и аудит исправления |
| --- | --- |
| `concurrently@10.0.5` до fix round | Critical через `shell-quote` [GHSA-pqg4-j6r4-53mv](https://github.com/advisories/GHSA-pqg4-j6r4-53mv); совместимое обновление до `10.0.6` применено и проверено клиентскими командами выше |
| `sass@1.77.6` до fix round | High через `chokidar`/`braces` [GHSA-vfj7-8cjw-p6xm](https://github.com/advisories/GHSA-vfj7-8cjw-p6xm); обновление до `1.105.1` применено, build проходит с deprecation warnings |
| `generator-jhipster@9.4.0` | Critical/High через `simple-git`, Yeoman и glob-пакеты; audit предлагает только откат на `7.9.4`, несовместимый с утверждённой Spring Boot 4 основой |
| `vite-plugin-static-copy@4.1.1` | High через `chokidar`/`braces`; audit предлагает `0.2.0`, несовместимый major-откат |

Остальные 11 записей прежнего audit — транзитивные звенья этих цепочек. Автоматическое `npm audit fix --force` не применялось; откат JHipster/Vite plugin менял бы выбранную основу. Исходное предупреждение Maven Enforcer для `commons-text` через Liquibase/opencsv устранено управлением версией 1.15.0 и повторным `validate`. Оставшиеся длинные Ant property warnings исходят из generated Maven plugin и не являются ошибкой проверок.

## Оставшиеся критерии и следующий шаг

- После настройки штатного доступа текущего пользователя к уже работающему Docker daemon или предоставления разрешённого совместимого endpoint повторить **полный** `./mvnw verify` на JDK 21 и устранить подтверждённые ошибки `BootstrapIT`/исходных IT, если они проявятся после старта PostgreSQL. Проверить в отчётах реально запущенный JUnit 6, Liquibase и соединение PostgreSQL. Пока совместимость полного стека не `PASS`.
- На доступном Docker daemon проверить `docker:db:up`, контрольную запись в PostgreSQL, `docker:db:down`/`docker:db:up` и сохранность записи в именованном volume; затем отдельно проверить осознанный reset. Статический `config --quiet` этого runtime gate не заменяет.
- На работающем приложении под действующим JWT администратора исполнить `npm run api:generate`/`api:check` и проверить доступность `/v3/api-docs`; локальные тесты скрипта не заменяют этот runtime gate.
- `npm run test:e2e` не запускался: для Playwright нужен работающий сервер с PostgreSQL. Полный казахский словарь, восьмичасовая отзывная сессия и бизнес-функции относятся к последующим CF-задачам.
- Независимое ревью scaffold и данного отчёта делает координатор с reviewer; подтверждённые замечания по CF-01 исправит тот же исполнитель и повторит затронутые проверки.
