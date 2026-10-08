# CampusFlow Инструменты для разработки полной версии

Дата проверки: 8 октября 2026 года.

Полный объём CampusFlow сохраняется: студенты, наставники и администраторы; команды, проекты, задачи, этапы, комментарии, файлы, оценки, поиск, фильтрация, пагинация, кабинеты, уведомления, тесты, Docker, CI/CD и публичный стенд. Готовые инструменты должны сокращать повторяющуюся работу и помогать агентам согласованно реализовать эту функциональность.

Практический рекомендуемый набор: существующий Codex, отдельные задачи исполнителям и проверяющему, Spring Initializr либо JHipster, React и TypeScript с Refine CORE и shadcn/ui, генерация API-клиента из OpenAPI, PostgreSQL в интеграционных тестах, Playwright, Docker Compose и GitHub Actions. Выбор основы backend зависит от буквального требования JUnit 5.

## 1 Проверенные изменения и совместимость

| Компонент | Подтверждённое состояние | Следствие для CampusFlow |
| --- | --- | --- |
| Spring Boot | В актуальной stable-документации — 4.1.1; официальный релиз от 20 августа 2026 года | Java 21 поддерживается. Версии Spring, Hibernate и основных библиотек брать из выбранного Boot BOM. [Релиз](https://spring.io/blog/2026/08/20/spring-boot-4-1-1-available-now/), [требования](https://docs.spring.io/spring-boot/system-requirements.html) |
| Spring Boot 3.5 | 3.5.16 от 25 июня 2026 года — последний OSS релиз поколения, OSS поддержка завершена | Это возможный учебный вариант при строгом JUnit 5, но его нельзя называть современной поддерживаемой OSS веткой. [Объявление](https://spring.io/blog/2026/06/25/spring-boot-3-5-16-available-now/) |
| JUnit и Spring | Boot 4.1.1 управляет Jupiter 6.0.3; Framework 7 поднял минимальное требование до JUnit 6 | Не понижать JUnit в Boot 4 наугад. Для буквального требования JUnit 5 подходит Boot 3.5 со своим BOM; переход на JUnit 6 требует согласования требования курса. [Boot BOM](https://docs.spring.io/spring-boot/appendix/dependency-versions/coordinates.html), [Framework 7](https://raw.githubusercontent.com/wiki/spring-projects/spring-framework/Spring-Framework-7.0-Release-Notes.md), [BOM 3.5](https://docs.spring.io/spring-boot/3.5/appendix/dependency-versions/coordinates.html) |
| JHipster | Подтверждённый текущий stable — 9.4.0 от 17 сентября 2026 года | В 9.3 генератор полностью перешёл на Boot 4.1.1 и React/Vite; в 9.4 появилась генерация Playwright E2E. [9.3](https://www.jhipster.tech/2026/08/30/jhipster-release-9.3.0.html), [9.4](https://www.jhipster.tech/2026/09/17/jhipster-release-9.4.0.html) |
| MapStruct | Официальный каталог: stable 1.6.3, 1.7.0.Beta2 — предварительная версия | Для DTO mapping брать stable, предварительная версия для этого проекта не нужна. [Каталог](https://mapstruct.org/documentation/reference-guide/) |
| Refine CORE | Официальная документация v5 содержит интеграцию shadcn/ui и preset vite-shadcn | CRUD-интерфейсы можно строить на существующих компонентах и hooks. [Интеграция](https://refine.dev/core/docs/ui-integrations/shadcn/introduction/) |
| Refine React Table | Upstream peer dependency требует TanStack Table ^8.2.6 | Версии фиксировать по совместимому preset, даже если документация отдельной библиотеки уже перешла на следующий major. [package.json](https://github.com/refinedev/refine/blob/main/packages/react-table/package.json) |
| MinIO Community | Upstream архивирован 25 апреля 2026 года и больше не поддерживается | Для нового проекта выбирать хранилище осознанно, а не копировать старый Compose с MinIO. [Upstream](https://github.com/minio/minio) |

Номер релиза не заменяет проверку совместимости. После выбора основы нужен один короткий запуск приложения, теста на БД, OpenAPI endpoint и frontend build. Затем фиксируются Maven dependency management, package lockfile и версии контейнеров.

## 2 Готовая основа приложения

### Spring Initializr

Официальный генератор проекта создаёт конфигурацию сборки, структуру JVM приложения и набор зависимостей. Подходит для Java 21, Spring MVC, JPA, PostgreSQL, Validation, Security, Mail и Actuator. Доменные сущности, сервисы, REST API и страницы реализуют агенты. [Spring Initializr](https://docs.spring.io/initializr/docs/current/reference/html/), [официальный сервис](https://start.spring.io/).

Рекомендация при сохранении буквального JUnit 5: Initializr либо эквивалентная стандартная Maven-основа на Boot 3.5.16, Flyway, MapStruct, springdoc совместимого поколения. Это сохраняет полный функциональный объём и даёт больше контроля над кодом и интерфейсом. Наличие Boot 3.5 в текущем интерфейсе сервиса генерации не следует предполагать; версия доступна через Maven.

### JHipster и JDL

JDL описывает сущности, отношения и параметры генерации. Опции включают DTO с MapStruct, сервисы, фильтрацию и пагинацию. JHipster значительно расширяет scaffolding: создаёт серверные слои и клиентскую основу, миграции и тестовые заготовки. [JDL options](https://www.jhipster.tech/jdl/options/), [генератор](https://github.com/jhipster/generator-jhipster).

Для CampusFlow разумная конфигурация — монолит, Spring MVC/JPA, PostgreSQL, React/TypeScript, JWT. Сохранять предложенный генератором Liquibase; одновременно внедрять Flyway не нужно. Пользовательские роли, права внутри команды, процесс согласования, оценки и уведомления требуют реализации правил CampusFlow.

Рекомендация при разрешённом JUnit 6: JHipster 9.4 — сильный кандидат, если приоритетом является быстрое получение большой работающей основы. Перед принятием достаточно сгенерировать один пример со связанными сущностями и проверить сборку. Генерацию следует отделять от добавленной предметной логики, чтобы последующая регенерация не затирала изменения.

Смена всей клиентской основы JHipster на Refine — самостоятельная работа. Чтобы ускорение сохранилось, выбрать один основной путь: адаптировать созданный JHipster frontend или сразу создавать собственный Refine frontend со стандартной Spring-основой.

## 3 Агенты и среда разработки

| Инструмент | Подтверждённые возможности | Рекомендация |
| --- | --- | --- |
| Codex | Параллельные subagents, отдельный контекст задач, Git worktrees, MCP, skills и review | Основной выбор, поскольку он уже используется. Делегировать независимые задачи и собирать результаты. [Subagents](https://learn.chatgpt.com/docs/agent-configuration/subagents), [worktrees](https://learn.chatgpt.com/docs/environments/git-worktrees), [review](https://learn.chatgpt.com/docs/code-review) |
| Claude Code | Настраиваемые subagents, skills, MCP и worktree isolation | Альтернативный основной агент или независимый reviewer. Agent Teams остаются experimental и выключены по умолчанию. [Subagents](https://code.claude.com/docs/en/sub-agents), [Agent Teams](https://code.claude.com/docs/en/agent-teams) |
| Cursor | Parallel/nested subagents, MCP и изоляция задач при соответствующем запросе | Вариант для работы через редактор. Изоляцию изменений запрашивать явно. [Subagents](https://cursor.com/docs/subagents), [MCP](https://cursor.com/docs/mcp) |
| GitHub Copilot cloud agent | Выполнение задач в среде GitHub Actions, тесты и draft PR | Полезен для небольших issues после создания основы. Потребляет ресурсы тарифного плана и Actions. [Официальное руководство](https://docs.github.com/en/copilot/tutorials/cloud-agent/pilot-cloud-agent) |
| IntelliJ IDEA и Junie | Junie выполняет задачи в IDE; MCP IntelliJ предоставляет сборку, inspections и структурные refactorings | Полезно, если основная IDE — IntelliJ. Второй агент внутри IDE не обязателен. [Junie](https://www.jetbrains.com/help/ai-assistant/junie-agent.html), [IntelliJ MCP](https://www.jetbrains.com/help/idea/mcp-server.html) |
| Spring Tools | Embedded MCP и контекст Spring; Claude plugin содержит diagnostics, поиск beans/mappings и validate/quickfix skills | Конкретный ускоритель Java/Spring для VS Code, Cursor или Claude Code. Plugin требует Java 21+ и Maven/Gradle. [Spring Tools](https://spring.io/tools/), [plugin](https://github.com/spring-projects/spring-tools/tree/main/claude-plugins/spring-tools), [релиз 5.4](https://spring.io/blog/2026/09/09/spring-tools-5-4-0-released/) |

Организация работы: координатор фиксирует модель и API-контракт; backend и frontend исполнители получают независимые задачи; reviewer проверяет результат и требования. Для параллельных изменений использовать отдельные ветки/worktrees. Миграции и изменения общих DTO согласуются перед параллельной работой. Начать с двух исполнителей, увеличивать число при наличии независимых задач.

Не требуется покупать все среды разработки одновременно. Сравнительный рейтинг качества моделей здесь не утверждается: официальный перечень возможностей не является бенчмарком.

## 4 MCP и skills

| Инструмент | Что экономит | Приоритет |
| --- | --- | --- |
| Context7 | Поиск документации и примеров с учётом версии библиотеки | Подключить для агентской разработки. При отсутствии нужной версии использовать официальные docs. [Upstash upstream](https://github.com/upstash/context7) |
| GitHub connector или официальный GitHub MCP | Чтение issues, PR и CI; работа с репозиторием | Использовать уже имеющийся connector. Дополнительный сервер нужен только для недостающих возможностей. [GitHub MCP](https://github.com/github/github-mcp-server) |
| shadcn MCP | Поиск и добавление настоящих registry components и blocks | Подключить при выборе shadcn UI. [Документация](https://ui.shadcn.com/docs/mcp) |
| Playwright CLI и skills | Проверка интерфейса агентом, screenshots, запись действий | Основной browser-инструмент coding agent. MCP — вариант для длительной исследовательской сессии. [Официальное сравнение](https://playwright.dev/docs/getting-started-cli) |
| Spring Tools или IntelliJ MCP | Структурный анализ Spring/Java и IDE-действия | Выбрать по основной среде разработки |
| Codex Security | Поиск и проверка возможных уязвимостей с доказательствами | Подключить для проверки авторизации, файлов и изменений перед запуском. [Официальный quickstart](https://learn.chatgpt.com/docs/security/plugin) |

Проверка подключённого Context7 прошла: поиск библиотек и получение документации Spring Boot и Refine работают. Refine возвращает официальную инструкцию preset vite-shadcn. В перечне индексированных версий Spring Boot присутствует 4.1.0, но 4.1.1 не указана; даже запрос с версией может возвращать часть ссылок на main. Точный patch-релиз и состав BOM подтверждать непосредственно по официальной документации Spring, не считать выдачу Context7 гарантией точного совпадения версии.

Из существующего набора навыков полезны frontend-design и Superpowers: планирование, диагностика ошибок, worktrees, разработка и review, проверка результата. Повторная установка этих навыков не требуется. [Superpowers upstream](https://github.com/obra/superpowers).

Дополнительно рассмотреть Vercel skills react-best-practices, web-design-guidelines и, при необходимости, composition-patterns. Для Vite SPA применять соответствующие React правила, а правила Next.js — только при наличии Next.js. [Официальная коллекция](https://github.com/vercel-labs/agent-skills).

В инструкциях проекта достаточно фиксировать команды запуска и тестов, структуру приложения, контракт API и матрицу доступа. Отдельный CampusFlow skill имеет смысл как повторяемая проверка фичи по требованиям, миграциям и тестам. Установка десятков общих Java expert skills не гарантирует ускорения: лишние инструкции могут конфликтовать и занимать контекст. [Build skills](https://learn.chatgpt.com/docs/build-skills), [официальные рекомендации сентября 2026](https://developers.openai.com/blog/rethinking-skills-and-prompts-for-gpt-6-astra).

## 5 Frontend и согласование API

**Рекомендуемый самостоятельный frontend:** React, TypeScript, Vite, Refine CORE v5 и shadcn/ui. Официальный preset даёт основу CRUD, auth forms, layout и таблиц. Предметные страницы проекта, обсуждений, проверки наставником и кабинетов строятся поверх этой основы. [Refine и shadcn](https://refine.dev/core/docs/ui-integrations/shadcn/introduction/).

Refine использует TanStack Query; не создавать второй независимый слой загрузки и кеширования тех же CRUD ресурсов. Формы удобно собирать через React Hook Form и Zod в пределах совместимых зависимостей preset. Таблицы, фильтры и пагинацию делать через существующие адаптеры.

**Orval** генерирует типы и API-функции из OpenAPI, а также React Query hooks. При Refine функции используются внутри dataProvider; специальные проектные операции могут иметь отдельные hooks. Альтернатива — OpenAPI Generator typescript-fetch. [Orval](https://orval.dev/docs/guides/react-query/), [OpenAPI Generator](https://openapi-generator.tech/docs/generators/typescript-fetch/).

Один адаптер должен согласовать Spring Page и результат Refine, нумерацию страниц, фильтры, сортировку, ошибки, загрузку файлов и JWT. Автоматическая генерация DTO этого соглашения не заменяет. Права на backend проверяются независимо от видимости кнопок на frontend.

**Альтернативы:** React-admin для преимущественно административного интерфейса; Refine с Ant Design или MUI, если команда уже использует соответствующую UI-систему. Для CampusFlow Refine/shadcn — моя рекомендация по гибкости предметных страниц. [React-admin security](https://marmelab.com/react-admin/SecurityGuide.html).

**v0** можно использовать для прототипов кабинета, карточки проекта и панели задач. Он ориентирован на React/Next.js и позволяет экспортировать код. Использовать его как дополнительный UI-инструмент; Java/Spring backend сохраняется по требованиям курса. [v0 FAQ](https://v0.app/docs/faqs), [full-stack defaults](https://v0.app/docs/full-stack-apps).

## 6 Backend без повторной реализации инфраструктуры

| Задача | Готовый компонент | Работа CampusFlow |
| --- | --- | --- |
| JWT и Bearer authentication | Spring Security OAuth2 Resource Server, JwtDecoder и JwtEncoder | Регистрация/вход, назначение ролей, доступ к конкретной команде и проекту. Resource Server сам не создаёт token endpoint. [Custom JWT](https://docs.spring.io/spring-security/reference/7.0/servlet/oauth2/index.html) |
| DTO mapping | MapStruct | Выбрать безопасные поля запросов/ответов и правила обновления. [Документация](https://mapstruct.org/documentation/reference-guide/) |
| Миграции БД | Flyway для Initializr; Liquibase при JHipster | Связи и ограничения предметной модели. Версии согласовать с Boot. [Boot database initialization](https://docs.spring.io/spring-boot/how-to/data-initialization.html) |
| OpenAPI и Swagger | springdoc совместимого поколения | Описания операций, auth и ответов; экспорт контракта для клиента. Для Boot 4 — поколение springdoc 3, для Boot 3 — springdoc 2; точную пару проверить запуском. [springdoc 3](https://springdoc.org/), [springdoc 2](https://springdoc.org/v2/) |
| Email | Spring Mail и JavaMailSender | События отправки, получатели, содержание писем, обработка повторов. [Spring Boot Mail](https://docs.spring.io/spring-boot/reference/io/email.html) |
| Файлы | AWS SDK Java 2.x и S3-совместимое хранилище | Метаданные, разрешения, связь с задачей/проектом, ограничения загрузки. [S3 presigned URLs](https://docs.aws.amazon.com/sdk-for-java/latest/developer-guide/examples-s3-presign.html) |
| Границы модулей | Spring Modulith как дополнительный инструмент | Проверка архитектуры и тесты модулей; обычное разделение на пакеты тоже допустимо. [Spring Modulith](https://docs.spring.io/spring-modulith/reference/index.html) |

In-app уведомления, правила переходов проекта, оценивание, прогресс и права команды — предметная логика. Strategy и Factory из документации следует применять к действительно реализованным каналам уведомления, сохраняя проверяемое поведение.

## 7 Тестирование и review

**Backend:** JUnit Jupiter выбранного поколения, Mockito, Spring Test и Testcontainers PostgreSQL. Проверять миграции и работу с реальной БД; Spring Boot поддерживает ServiceConnection. [Spring Testcontainers](https://docs.spring.io/spring-boot/reference/testing/testcontainers.html).

**Frontend:** Vitest и React Testing Library для важных форм, ошибок и состояний компонентов; Playwright Test для полного сценария от студента до оценки наставником. CLI/MCP помогает агенту исследовать приложение, сохранённые E2E тесты в репозитории дают повторяемую проверку. [Vitest](https://vitest.dev/guide/), [Playwright](https://playwright.dev/docs/getting-started-cli).

Первые содержательные сценарии: посторонний студент не читает чужие материалы; участник не повышает себе роль; наставник оценивает только назначенный проект; запрещённые переходы статуса отвергаются; прогресс корректен при нуле задач; файл доступен только разрешённым пользователям; повторная отправка операции не создаёт некорректный результат.

**GitHub Actions:** сборка и тесты backend, frontend typecheck/build/component tests, E2E поднятого приложения. Проверять отсутствие изменений после регенерации API-клиента. При падениях сохранять Playwright traces и отчёты.

**CodeQL и Dependabot:** автоматический анализ Java/TypeScript и обновления зависимостей. Доступность функций зависит от типа репозитория и плана; не считать AI review заменой тестов. [CodeQL](https://docs.github.com/en/code-security/concepts/code-scanning/codeql/codeql-code-scanning), [Dependabot](https://docs.github.com/en/code-security/concepts/supply-chain-security/dependabot-version-updates).

## 8 Локальные сервисы и публичный стенд

**Docker Compose:** backend, frontend, PostgreSQL и Mailpit. Для проверки файлового адаптера возможно добавить отдельный Adobe S3Mock container. Mailpit показывает письма в браузере; стандартные порты SMTP 1025 и UI 8025. [Mailpit Docker](https://mailpit.axllent.org/docs/install/docker/).

S3Mock предназначен для разработки и тестов и поддерживает только часть S3. Он не проверяет подпись и срок presigned URL, поэтому перед публичным запуском нужна проверка файлов на настоящем выбранном bucket. [S3Mock README](https://github.com/adobe/S3Mock/blob/main/README.md).

| Вариант hosting | Применимость | Что учитывать |
| --- | --- | --- |
| Railway | Быстрый запуск Docker/Spring и PostgreSQL | План и ресурсы оплачиваются; бюджет считать по действующим условиям. [Планы](https://docs.railway.com/pricing/plans) |
| Render | Backend service, БД и frontend hosting | Free service засыпает после 15 минут простоя; free PostgreSQL истекает через 30 дней; локальные файлы не являются постоянным storage. Для устойчивой защиты выбрать соответствующий тариф и bucket. [Ограничения Free](https://render.com/docs/free) |
| VPS с Coolify | Подходит при наличии своего или университетского сервера | Docker Compose остаётся конфигурацией; сервер, backup и обслуживание обеспечиваются отдельно. [Compose deployment](https://coolify.io/docs/applications/builds/docker-compose) |

Для полного CampusFlow рекомендую выбирать публичный стенд после проверки локального Compose. В интерфейсе проекта не обещаны AI-функции, поэтому LangGraph, CrewAI или Spring AI не являются необходимой частью приложения. Coding agents работают с репозиторием независимо от наличия таких библиотек в продукте.

## 9 Что уже доступно в текущей среде

Локальная проверка 8 октября 2026 года:

| Инструмент | Результат |
| --- | --- |
| Codex CLI | 0.158.0 |
| Java по умолчанию | OpenJDK 25.0.4.1; для требований курса нужен отдельный JDK/toolchain 21 |
| Node.js | 22.23.2 |
| pnpm | 12.6.0 |
| Git | Исполняемый файл доступен |
| Docker | Исполняемый файл установлен через Snap; запуск ограничен текущей sandbox-средой, работа daemon не подтверждена |
| Maven, Gradle, javac, psql | Не обнаружены в текущем PATH; это не доказывает отсутствие других установок. Maven Wrapper позволяет не ставить системный Maven |
| GitHub plugin | Каталог подтвердил installed |
| Context7 | Установка и подключение подтверждены; поиск библиотек и запросы документации Spring Boot и Refine выполнены успешно |
| Codex Security | Последняя проверка каталога подтвердила installed; запуск scan в этом исследовании не выполнялся |
| Superpowers и frontend-design | Доступны в текущем наборе skills |

Этот список описывает текущий PATH и доступность в сеансе. Версии frontend runtime выбирать по выбранному preset/генератору; в частности, выпуск JHipster 9.4 обновил собственное build tooling до Node 24.21.0. Наличие Node 22 на машине само по себе не подтверждает совместимость с этим генератором.

## 10 Рекомендуемый порядок подготовки

Уточнение пользователя от 8 октября 2026 года: преподаватель разрешил JUnit 6. Для CampusFlow выбран Spring Boot 4 с JUnit 6; Java остаётся 21 по требованиям курса. Ограничение JUnit 5 больше не определяет выбор основы. JHipster 9.4 предлагается как следующий вариант для согласования и проверки генерации; сам генератор ещё не выбран пользователем и не запущен.

1. Зафиксировать согласованный набор Java 21, Spring Boot 4 и JUnit 6. Разрешение преподавателя на JUnit 6 получено со слов пользователя.
2. Выбрать один путь scaffolding: Initializr с самостоятельным Refine frontend либо JHipster с адаптацией созданной основы.
3. Настроить JDK 21, согласованный Node runtime и работающий Docker; использовать Wrapper и lockfile.
4. Использовать установленные Context7 и Codex Security, имеющийся GitHub connector; добавить shadcn/browser/IDE инструменты по выбранной среде.
5. Зафиксировать модель данных, матрицу прав и API-контракт, затем раздать агентам независимые задачи.
6. Проверить одну вертикальную цепочку: login, защищённая операция, запись в PostgreSQL, отображение на frontend и тесты.
7. Реализовать все модули документации на общей проверенной основе; выполнять review и CI по мере интеграции.

Рекомендации выше сохраняют полный объём CampusFlow. Они определяют способы повторного использования инфраструктуры и организации работы агентов; настройки проекта и зависимости ещё предстоит применить после выбора совместимой основы.
