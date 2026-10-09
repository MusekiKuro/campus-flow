# CampusFlow

CampusFlow — приложение для студенческих команд, проектов, задач и проверки наставником. Репозиторий сейчас содержит проверяемую основу JHipster; бизнес-модули и итоговый интерфейс добавляются по [плану реализации](docs/superpowers/plans/2026-10-08-campusflow-implementation.md). Правила предметной области находятся в [спецификации](docs/planning/CAMPUSFLOW_DESIGN.md).

## Основа и требования к среде

- JHipster 9.4.0, Java 21, Spring Boot 4.1.1, Maven Wrapper, JWT, Liquibase и PostgreSQL.
- React 19.3.0, TypeScript 6.0.3, Vite 8.3.0, Vitest 5.0.0 и Playwright.
- Node.js **24.21.0 или новее** и npm 10+ для сгенерированного клиента. Сам генератор допускает Node 22, но `package.json` приложения требует Node 24.21.0+.
- Рабочий Docker daemon с доступом текущего пользователя для PostgreSQL 18 и интеграционных тестов Testcontainers.

Настройки генератора закреплены в [.yo-rc.json](.yo-rc.json). Версии и фактические результаты проверок записаны в [generation-baseline.md](docs/implementation/generation-baseline.md) и [CF-01-report.md](docs/implementation/CF-01-report.md). На Java 21 и доступном Docker прошли Maven `verify` (46 unit и 117 integration tests), проверка сохранности PostgreSQL volume, live OpenAPI и 41 Playwright тест.

## Локальный запуск

```bash
node --version                 # >= 24.21.0
java -version                 # JDK 21
docker version                # клиент и доступный daemon
npm ci
npm run docker:db:up          # PostgreSQL из src/main/docker/postgresql.yml
./mvnw                       # сервер и dev-сборка клиента на http://localhost:8080
```

Сервер отдаёт клиент и `/api/**` с одного origin на порту 8080. Для разработки React отдельно запустите `npm start`: Vite использует порт 9000 и проксирует API к серверу. База из `application-dev.yml` находится по `localhost:5432/campusflow`; миграции Liquibase выполняются при старте. Именованный `postgresql-data` подключён к `/var/lib/postgresql` (PostgreSQL 18 хранит данные ниже этого пути). `npm run docker:db:down` останавливает контейнер, сохраняя volume. `npm run docker:db:reset` **удаляет volume и все локальные данные**.

## Проверки

```bash
./mvnw verify                # unit + PostgreSQL integration tests
npm run typecheck
npm run test:ui              # Vitest
npm run build:ui             # Vite production build
npm run lint
npm run test:tools           # canonical contract and live export/check scripts
```

`npm run test:e2e` запускает Playwright против уже работающего приложения. Первый запуск скачивает Chromium; для стабильного результата нужны доступные сервер, PostgreSQL и браузерные зависимости.

Плановый контракт [campusflow.openapi.yaml](docs/api/campusflow.openapi.yaml) задаёт DTO и будущие маршруты CF-03…16. Команды ниже проверяют этот YAML (включая ссылки) и детерминированно обновляют или сверяют с ним TypeScript-типы без запущенного сервера:

```bash
npm run api:generate          # src/main/webapp/app/shared/api/campusflow.ts
npm run api:check             # ошибка при неверном YAML или устаревших типах
```

Springdoc выдаёт `/v3/api-docs` пользователю с ролью `ROLE_ADMIN`. Отдельные команды экспортируют и сверяют только **фактически работающие** endpoints в [openapi.json](docs/api/openapi.json). Для них запустите сервер и передайте действующий JWT через переменную окружения:

```bash
export CAMPUSFLOW_API_TOKEN='<admin JWT>'
npm run api:live:export       # docs/api/openapi.json
npm run api:live:check        # сравнение снимка с текущим API
```

При другом адресе сервера задайте `CAMPUSFLOW_API_BASE_URL`. Токен не сохраняется в файле снимка. Наличие маршрута в плановом YAML не означает, что он уже доступен в live API. Базовый JHipster создаёт только английский и русский словари; полный казахский перевод, роли CampusFlow, восьмичасовой отзывной вход и предметные экраны входят в последующие задачи.
