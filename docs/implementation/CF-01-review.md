# CF-01 — независимое ревью

Текущее заключение приведено в разделе «Итоговое acceptance review после runtime-проверок» ниже: критерии основы CF-01 PASS, подтверждённых блокирующих замечаний нет. Исходный обзор от 08.10 и fix round 1 сохранены как история: их P1/BLOCKED относятся к прежним снимкам и доступности окружения, а ссылки на утраченные `/tmp`-артефакты описывают доступные в тот день доказательства.

Дата: 08.10.2026, Asia/Almaty. Reviewer: `/root/cf01_review`, gpt-6.1-sol/ultra. Рабочая копия: `/home/museki/Документы/CampusFlow`, ветка `campusflow/implementation`.

**Spec compliance: частично подтверждено, BLOCKED по обязательным PostgreSQL/runtime-проверкам. CF-01 не готова к `done`. Code quality: требуется исправление одного подтверждённого P1 перед принятием основы.** Остальных конкретных дефектов в проверенных адаптациях не обнаружено.

Ревью привязано к `.superpowers/sdd/2026-10-08-campusflow-implementation/cf01-review.diff`: BASE `cb16ea4d7a3c2ff9027783ee04f395ccf3fbeb8a`, SHA-256 `31195c0293f6ef486d5c5ae33567d37bf75d48d95a2444102a8b39231541c302`, 364 добавленных файла, включая lockfile. Исходники сверены со staged snapshot. Дополнения рабочего `CF-01-report.md` после снимка рассмотрены как новые доказательства, а не как изменение проверенного кода. Общие очередь, состояние, план, index и исходники reviewer не менял.

## Подтверждённое замечание

**P1 — обычная остановка PostgreSQL теряет подключение к ранее сохранённым данным.** Место: `src/main/docker/postgresql.yml:6–7`; связанный путь — `package.json:37–39`, обещание пользователю — `README.md:25`.

У сервиса нет действующего bind mount или именованного volume: обе строки `volumes` закомментированы. Пользователь запускает приложение по README, сохраняет данные, выполняет `npm run docker:db:down`, затем `npm run docker:db:up`. `down` удаляет контейнер. Анонимный volume образа физически остаётся, но следующий `up` автоматически его не подключает; PostgreSQL и Liquibase начинают работу с новым пустым хранилищем. Пользователь теряет доступ к своей локальной базе, хотя README и отчёт специально обещают сохранность данных и выделяют отдельный `docker:db:reset` для удаления. Старый volume можно восстанавливать вручную, если он ещё не удалён, но штатные команды этого не делают. Поведение анонимных volumes прямо описано в [документации Compose](https://docs.docker.com/reference/cli/docker/compose/down/).

Минимальное исправление: добавить именованный volume PostgreSQL и подключить его к `/var/lib/postgresql`; объявление этого volume должно присутствовать также в Compose-файлах `services.yml` и `app.yml`, которые используют сервис через `extends`. Compose не импортирует такие ресурсы автоматически, согласно [ограничениям extends](https://docs.docker.com/reference/compose-file/services/#extends). Сохранить `down` без `-v`, а удаление volume оставить в явно названном `reset`. Не следует просто раскомментировать старый путь `/var/lib/postgresql/data/`: официальный [Dockerfile PostgreSQL 18.6](https://raw.githubusercontent.com/docker-library/postgres/master/18/bookworm/Dockerfile) задаёт `PGDATA=/var/lib/postgresql/18/docker` и `VOLUME /var/lib/postgresql`.

После исправления: на доступном Docker записать контрольную запись, выполнить `down` → `up` и подтвердить её сохранность. Проверить разрешение volume во всех трёх Compose-конфигурациях. Сейчас Docker недоступен, поэтому воспроизведение на контейнере не выполнялось; замечание подтверждено фактической конфигурацией и контрактом Docker, а не предположением об ошибке приложения.

## Соответствие CF-01 и доказательства

| Критерий назначенной задачи | Вывод и фактическое доказательство |
| --- | --- |
| JHipster full-stack, Java 21, Boot 4, React/TS, PostgreSQL, JWT, Liquibase, i18n | Конфигурации `.yo-rc.json`, `pom.xml`, `package.json`, dev/prod YAML и `DatabaseTestcontainer` соответствуют выбранной основе: JHipster 9.4.0, target/release 21, Boot 4.1.1, React 19.3.0, TS 6.0.3, PostgreSQL 18.6. Связанные официальные [release notes 9.4.0](https://github.com/jhipster/generator-jhipster/releases/tag/v9.4.0) и [9.3.0](https://github.com/jhipster/generator-jhipster/releases/tag/v9.3.0) подтверждают Playwright/React/Vite и переход на Boot 4. |
| Реально исполненный JUnit 6 на Java 21 | Подтверждено: `/tmp/campusflow-test-final.log` заканчивается `BUILD SUCCESS`, 46 tests, 0 failures/errors/skips. Surefire XML дают те же 46/0/0/0; JVM Java 21.0.12.1, classpath содержит Jupiter engine 6.0.3. Effective POM и дерево `/tmp/campusflow-junit-dependency-tree.txt` согласуются с этим. |
| Исправление convergence без понижения основы | Pin `commons-text` 1.15.0 присутствует в dependency management; финальный unit-log после pin содержит `DependencyConvergence passed`. Boot и JUnit не понижены. |
| Настоящий PostgreSQL + Liquibase + защищённый API | **BLOCKED.** Failsafe summary: 117 tests, 108 errors, 0 failures/skips; `BootstrapIT`: 2 errors при создании контекста. `/tmp/campusflow-verify.log` содержит `Could not find a valid Docker environment` до выполнения assertions подключения/миграций/API. Это окруженческий отказ, который не доказывает дефект бизнес-логики и не подтверждает совместимость полного стека. |
| Полный `./mvnw verify` exit 0 | **Не выполнено.** Сохранённый запуск заканчивается `BUILD FAILURE`. Девять успешных IT относятся к отдельному JWT-контексту и не требуют PostgreSQL. Финальный `mvn test` после pin не заменяет `verify`. |
| UI-тесты | XML `target/test-results/TESTS-results-vitest.xml` независимо проверен: 17 файлов, 133 test cases, без failure/error/skipped. Проверки не повторялись. |
| `npm ci`, typecheck, build, lint, OpenAPI tools | Исполнитель сообщает exit 0, повторный `npm ci` и финальные lint/tools после правок. Скрипты/lockfile/configurations просмотрены; `tsconfig.typecheck.json` сохраняет include приложения и убирает только project references, aliases используют существующий стек. `target/classes/static` содержит index, assets и Swagger UI. Отдельных сохранённых журналов npm-команд для независимого подтверждения каждого exit code в предоставленных материалах нет; эти результаты остаются заявленными исполнителем, с подтверждёнными исходными настройками и артефактами. |
| Один origin и документация API | `SERVER_API_URL` относительный, Vite proxy направляет `/api`, `/management` и `/v3/api-docs` на `:8080`. `SecurityConfiguration` требует ADMIN для `/api/admin/**` и `/v3/api-docs/**`, а JWT decoder/encoder и тесты отрицательных JWT просмотрены. `scripts/openapi.mjs` добавляет Bearer header, получает и нормализует live JSON, `check` сравнивает его с сохранённым документом. |
| Runtime-доступ к OpenAPI разрешённого пользователя | **BLOCKED / не подтверждено.** `BootstrapIT` проверяет endpoint с `@WithMockUser` и явным включением springdoc, однако до assertions не дошёл. Локальные тесты скрипта используют искусственный HTTP-сервер; они не проверяют настоящий login/JWT/OpenAPI. Нужны работающий PostgreSQL, запуск приложения, действующий admin JWT и реальные `api:generate`/`api:check`. |
| Playwright | Alias и конфигурация присутствуют. Выполнение **не проверено**: приложение с PostgreSQL не запущено. Для CF-01 явно обязательным назван `verify`, но непроведённый e2e нельзя объявлять успешным. |
| README, baseline, пути, review, commit | Документы и реальные пути присутствуют. Указанное выше обещание сохранности базы требует исправления. Обновление путей основного плана и принятие commit принадлежат координатору; commit с названием «verified baseline» преждевременен до обязательных runtime gates. |

## Риск зависимостей и границы проверки

Доступные `/tmp/campusflow-npm-audit.json` и `/tmp/campusflow-npm-audit-prod.json` проверены: полный graph содержит 15 advisory-записей (9 high, 6 critical), `omit=dev` — 0. Прямые отмеченные dev roots: `concurrently@10.0.5`, `sass@1.77.6`, `generator-jhipster@9.4.0`, `vite-plugin-static-copy@4.1.1`. В текущих просмотренных командах/конфигурации не подтверждён путь от недоверенного runtime-ввода к указанным уязвимым операциям; количество записей не является количеством доказанных уязвимостей CampusFlow. Нулевой production graph также не заменяет аудит собираемых assets и серверных зависимостей.

Совместимые обновления concurrently 10.0.6 и sass 1.105.1 — обоснованные меры для инструментария, с проверкой затронутых команд и сборки. Audit предлагает major-откаты JHipster и static-copy; механический `audit fix --force` не обоснован принятой Java 21/Boot 4 основой. Эти рекомендации отдельно от единственного подтверждённого P1 и от обязательных BLOCKED-проверок.

Ревью охватывает критерии основы CF-01, собственные адаптации и связанные пути сборки, старта, данных, JWT/API docs. Полные suite повторно не запускались; исходные артефакты проверок прочитаны. Проверка не является полным аудитом всех 364 файлов, production deployment, всей транзитивной безопасности или готовой платформы. Предметная модель, роли CampusFlow, отзывная восьмичасовая сессия, бизнес-переходы и полный kk/ru/en относятся к CF-02…17; их отсутствие здесь не выдано за дефекты scaffold.

Следующий шаг координатору: вернуть исправление P1 тому же coder, проверить новую Compose-конфигурацию, затем после получения Docker-доступа выполнить PostgreSQL/runtime gates на итоговой версии. До этого оставить CF-01 незавершённой. Новые изменения не покрываются автоматически этим снимком ревью или предыдущими успешными проверками.

## Fix round 1 — повторное ревью

Дата: 09.10.2026, Asia/Almaty. Проверенный diff: `.superpowers/sdd/2026-10-08-campusflow-implementation/cf01-fix1-review.diff`, SHA-256 `3cd9f94b47a1cee053171b2682b0928e4a1022c2da1ddc705cb93b1a7b440aac`. База исправлений — staged snapshot исходного обзора. Содержимое всех восьми файлов fix diff сверено с его новыми blob IDs; исходный scaffold повторно целиком не проверялся.

**Code quality: исходный P1 исправлен в конфигурации; новых подтверждённых замечаний в fix1 нет. Spec compliance: BLOCKED, CF-01 по-прежнему не завершена.** Закрытие исходного дефекта конфигурации не означает прохождения ещё не выполненного runtime-теста сохранности данных.

| Проверенное изменение | Заключение |
| --- | --- |
| `postgresql.yml:6–7,20–21` | Действующий `postgresql-data:/var/lib/postgresql` и объявленный именованный volume устраняют причину создания нового анонимного хранилища при `down` → `up`. Путь соответствует PostgreSQL 18. |
| `services.yml:8–9`, `app.yml:32–33` | Обе конфигурации с `extends` явно объявляют этот же volume. Во всех трёх файлах `name: campusflow`; следовательно, при документированных командах используется одна область именования проекта/volume. |
| Команды и README | `docker:db:down` по-прежнему без `-v`, удаление через `docker:db:reset` явно обозначено. README сообщает именованный volume и описывает обычный `./mvnw` как запуск dev-профиля/клиентского build alias; расхождение терминов из прежнего текста устранено. |
| `package.json` и `package-lock.json` | Root dependency maps lockfile полностью совпадают с manifest. `concurrently` закреплён на 10.0.6, `sass` на 1.105.1; первые ведут соответственно к `shell-quote` 1.12.0 и `chokidar` 5.0.0/`immutable` 5.1.9. Новые Node requirements совместимы с принятой Node 24.21.0. Другие изменённые/добавленные lock entries относятся к этим цепочкам; JHipster 9.4.0 и static-copy 4.1.1 сохранены. |

Сохранённые `target/cf01/{npm-ci,typecheck,build-ui,test-ui,lint,test-tools}.log` прочитаны. `npm ci` установил 745 пакетов; typecheck и lint завершаются без диагностик; Vite сообщает успешную сборку 783 модулей; Vitest — 17 файлов/133 успешных теста; tools — 3 pass, 0 fail/cancelled/skipped. Отчёт прямо фиксирует наблюдённые исполнителем exit 0 этих шести команд 08.10. Логи согласуются с этим и не содержат признаков неуспешного завершения; сами численные exit codes для тихих npm-команд в stdout-логах не записаны. Установка/сборка/проверки заново reviewer не запускались.

Лог `target/cf01/compose-config.log` содержит отдельно все три команды `config --quiet`: sandbox-вызовы прекратились до разбора YAML, разрешённые внешние вызовы дали exit 0. Это подтверждение корректности Compose-модели, не соединения с daemon и не сохранности записи. Sass deprecation warnings и заблокированные необязательные lifecycle scripts явно отмечены исполнителем; сборка прошла, подтверждённого дефекта из этих предупреждений не выявлено. Сценарии `watch`/полного запуска через concurrently отдельно не исполнялись.

Сохранившиеся XML независимо перечитаны: Surefire — 9 файлов/46 тестов без failures/errors/skips; Failsafe — 14 файлов/117 тестов/108 errors, `BootstrapIT` 2 errors до assertions; UI XML — 17 файлов/133 test cases без failure/error. `/tmp`-toolchains и прежние журналы effective POM/Maven/audit утрачены. Это потеря временных артефактов, а не новый результат тестов; исторические свидетельства исходного обзора сохранены выше. Java/POM в fix1 не менялись, нового успешного полного `verify` нет.

Обязательные непроверенные требования остаются отдельными от замечаний к коду:

- **BLOCKED:** настоящий PostgreSQL/Liquibase, защищённые API assertions и полный `./mvnw verify` на итоговой версии. Доступ пользователя к уже установленному и работающему Docker daemon ещё не настроен.
- **BLOCKED:** контрольная запись → штатный `down`/`up` → сохранность записи; осознанный reset следует проверять отдельно на специально созданных тестовых данных.
- **BLOCKED:** login/действующий admin JWT и реальные `api:generate`/`api:check` на работающем приложении. Локальные HTTP tools-тесты их не заменяют.
- **Не запускалось:** Playwright против работающего сервера; эти результаты не объявлены PASS.
- **Не перепроверено после обновлений:** новый npm audit graph. Прежние 15 dev/build и 0 production advisory-записей — исторические значения; новые количества и полное устранение advisory здесь не заявляются.

Следующий шаг координатору — после штатного Docker-доступа и восстановления JDK 21/Node 24 toolchain выполнить перечисленные runtime-проверки на текущих файлах. В fix1 оснований возвращать coder новую правку не обнаружено. Общие документы/исходники/index reviewer не менял; изменён только этот отчёт.

## Итоговое acceptance review после runtime-проверок

Дата: 09.10.2026, Asia/Almaty. BASE — `11e15319c9f4e860f74688439483ebb2b8aceb5e`, содержащий первоначальную основу, fix1 и предыдущие этапы ревью. Финальный diff — `.superpowers/sdd/2026-10-08-campusflow-implementation/cf01-runtime-review.diff`, 50 221 bytes, SHA-256 `8fb577dafc1ff22e313faaeab48b5971b6a582c8b9043772aabf8a306da5073d`. Все пять файлов снимка сверены с его новыми blob IDs: `.gitignore`, README, CF-01-report, generation-baseline и новый OpenAPI. Runtime-исходники, POM и lockfile после fix1 не менялись.

**Spec compliance: PASS для назначенной основы CF-01. Code quality: исходный P1 закрыт также runtime-проверкой; новых подтверждённых замечаний в финальном снимке нет.** Оснований возвращать новую правку coder не обнаружено. Координатору остаётся зафиксировать результат/commit и собственные документы задачи; это не разрешение на merge или production deployment.

Доказательства проверены независимо от итогового текста исполнителя:

| Критерий | Проверенное свидетельство |
| --- | --- |
| Java 21 / Boot 4 / JUnit 6 и полный Maven gate | `target/cf01/verify-runtime.exit` содержит 0, `verify-runtime.log` — `BUILD SUCCESS` и `DependencyConvergence passed`. Surefire XML: 9 файлов/46 tests; Failsafe XML: 14 файлов/117 tests. В обоих наборах 0 failures/errors/skips. Bootstrap XML содержит JVM 21.0.12.1 и Jupiter engine 6.0.3; Boot 4.1.1 в неизменном POM. Ранний прерванный запуск не использован как успешная проверка. |
| Реальные PostgreSQL/Liquibase и защищённый API | Log фиксирует старт `postgres:18.6`, PostgreSQL 18.6 и JDBC `localhost:32769/campusflow`. Оба `BootstrapIT` теперь исполнены без failure/error/skip. Просмотренные assertions проверяют продукт/имя БД, записи `databasechangelog`, таблицу `jhi_user`, admin API/OpenAPI и отказ анонимному клиенту. |
| Закрытие P1 сохранности данных | `compose-persistence.log`: отдельный project `cf01-persistence-20261009`, CREATE/INSERT, `down` без удаления volume, повторный `up`, SELECT возвращает `cf01-20261009`, все операции exit 0. Затем явный `down -v` удаляет только именованный volume этого изолированного project; inspect ожидаемо exit 1. Это подтверждает поведение исправленной конфигурации при реальном запуске. |
| Настоящий admin JWT и live OpenAPI | Прочитаны `target/cf01/live-api.mjs`, `.log` и `.exit`: script делает настоящий POST `/api/authenticate`, получает JWT, отправляет Bearer на `/api/account`, `/api/admin/users` и `/v3/api-docs`, проверяет HTTP 200; анонимный docs HTTP 401. Общий exit 0. JWT не выведен в лог и не сохраняется в контракте. Это отдельное подтверждение реальной аутентификации, а не только `@WithMockUser`. |
| Документированные `api:generate` / `api:check` | Оба subprocess exit 0, проверенные script assertions, адрес `http://localhost:8080`. Новый JSON разбирается, содержит OpenAPI 3.1.0 и 12 paths базового API, с тем же localhost в `servers`. SHA-256 контракта `cfcc10ee4697868ae9ce7a13ec87502982345d0c32505f8a54daaea836da4822`. Проверка не выдаёт его за контракт будущей предметной модели CampusFlow. |
| Клиентские обязательные команды | Ранее проверенные fix1 npm ci/typecheck/build/UI/lint/tools-логи остаются применимы: клиентские исходники/lockfile с того этапа неизменны. React/TS версии сохранены. UI — 133 tests, tools — 3 tests; build завершён. Повторные suite без новых изменений reviewer не запускал. |
| Браузерный запуск scaffold | `target/cf01/playwright.exit` — 0; окончание лога — 41 passed (35.4s), Chromium против работающего :8080. Это тесты базового scaffold, а не будущих бизнес-сценариев CF-02…17. |
| Воспроизводимость и отчёты | `.gitignore` добавляет только `/.tools/`. README, baseline и CF-01-report согласуются с текущими свидетельствами и явно отделяют прежний отказ Docker/прерванный запуск от успешного завершения. Архивы toolchain и локальные `target`-логи не добавлены в Git. |

Обязательных непроверенных функциональных требований CF-01 в рассмотренном scope не осталось. Сохранённый demo dev-стенд и его обычный volume не очищались reviewer. Внешние system permissions reviewer не менял, запросы к стенду и suite повторно не запускал; выполнены только чтение фактических файлов/артефактов и изменение этого отчёта.

Ограничения остаются явными: полная бизнес-логика, роли/отзывная сессия и kk/ru/en относятся к следующим задачам. Production deployment, реальная доставка email и полный security audit не проверялись этим ревью. `verify-interrupted.log` показывает 12 npm advisory-записей (8 high/4 critical) после обновлений; детальный новый audit и их применимость к runtime не установлены. Это остаточный риск зависимостей, не подтверждённый дефект исполнения CF-01; прежнее значение 0 production advisories не объявлено новым результатом. Sass deprecations также остаются неблокирующим ограничением основы.

Заключение координатору: принять проверенную основу CF-01 и зафиксировать этот снимок вместе с результатом ревью. Новые изменения после снимка потребуют соразмерной проверки; это заключение не переносится автоматически на будущие CF-задачи.
