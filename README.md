# CampusFlow

CampusFlow помогает студенческой команде пройти путь от заявки на проект до итоговой оценки: собрать участников, распределить задачи, согласовать этапы с наставником и сохранить результаты. Интерфейс и уведомления доступны на қазақша, русском и English.

Приложение использует Java 21, Spring Boot, PostgreSQL 18, Liquibase, React и TypeScript. Сервер проверяет текущую роль и участие в проекте; JWT-сессии можно отозвать. Задачи имеют историю переходов, файлы доступны через защищённый API, а итоговая оценка сохраняется вместе с завершением проекта.

## Запуск через Docker Compose

Нужны Docker с работающим daemon и Docker Compose v2 с поддержкой `--wait` и `depends_on.restart`. Java и Node на хосте для этого способа не нужны. Первый запуск скачивает образы и зависимости; приложение собирается из исходников, без готового jar из `target/`.

Из корня репозитория подготовьте локальный файл настроек, сохранив существующий, если он уже есть:

```bash
test -e .env || install -m 600 .env.example .env
docker compose -p campusflow-local config --quiet
docker compose -p campusflow-local up --build -d --wait
```

Откройте [CampusFlow](http://127.0.0.1:8080) и [Mailpit](http://127.0.0.1:8025). Первый запуск может занять несколько минут. Если порты заняты, измените `CAMPUSFLOW_HTTP_PORT` и `CAMPUSFLOW_MAILPIT_PORT` в `.env`, затем используйте выбранные адреса.

В новой БД штатная миграция создаёт локального администратора: email `admin@localhost`, пароль `admin`. Это демонстрационные данные для изолированного локального запуска. Compose включает профиль `secret-samples`, привязывает веб-порты только к `127.0.0.1` и не публикует PostgreSQL или gateway. Внешнее развёртывание требует отдельной конфигурации.

Стек содержит пять сервисов: `app`, `postgresql`, `gateway`, `mailpit-preview`, `mailpit`. БД, вложения, письма Mailpit и журнал preview хранятся в четырёх именованных volumes выбранного Compose-проекта. Проверка состояния и обычная остановка:

```bash
docker compose -p campusflow-local ps
docker compose -p campusflow-local logs --tail=100 app
docker compose -p campusflow-local down
docker compose -p campusflow-local up -d --wait
```

Обычный `down` сохраняет данные. Не добавляйте `-v`, если они нужны: этот параметр удаляет volumes. Используйте одно и то же имя проекта и `.env` при остановке и повторном запуске. Для обновления приложения вместе с сервисами, использующими его сетевое пространство:

```bash
docker compose -p campusflow-local up --build -d --force-recreate --wait app gateway mailpit-preview
```

Перед обновлением важного локального стенда сохраните его БД и файлы отдельно. Тесты и показ лучше выполнять в отдельном Compose-проекте.

## Роли и показ

| Роль    | Возможности                                                                                                                                                             |
| ------- | ----------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| STUDENT | Регистрация, вступление в команду, собственные задачи и доступные проекты. Лидер управляет составом и назначениями, отправляет проект на проверку и передаёт лидерство. |
| MENTOR  | Первичное рассмотрение назначенных проектов, проверка этапов, возврат результата на доработку и итоговая оценка.                                                        |
| ADMIN   | Пользователи, категории, назначение наставников, административные списки и закрытие команды при выполнении условий.                                                     |

Создайте студентов через регистрацию, наставника — через `/admin/users`. Лидер создаёт команду и проект; ADMIN назначает наставника в `/admin/projects`. Первичное решение принимает назначенный MENTOR. Дальнейший путь и объяснение собственной логики описаны в [сценарии защиты на 10–15 минут](docs/defense.md).

Итоговая оценка состоит из пяти целых компонентов с максимумами 15/30/20/20/15. Наставник обязан оставить отзыв. Сохранение оценки и перевод проекта в `COMPLETED` происходят одной транзакцией.

## Уведомления и почта

Приложение сохраняет уведомления после бизнес-событий и обрабатывает доставку отдельным worker. Email использует язык адресата, зафиксированный при подготовке сообщения. Напоминания требуют работающего приложения; локальная остановленная машина ничего не отправляет.

В Compose email поступает в локальный fake gateway, а `mailpit-preview` копирует принятые сообщения в Mailpit для просмотра. Внешняя почта и SMTP-пересылка не настроены. База Mailpit и журнал preview сохраняются при остановке; сам fake gateway хранит очередь и ключи только в памяти. Его перезапуск не доказывает устойчивость реального провайдера. Если Mailpit принял сообщение, а preview потерял ответ до записи журнала, возможен повтор в просмотре. Подробности — в [описании адаптера](scripts/mailpit-preview/README.md).

## Разработка и проверки

Для работы вне контейнеров нужны JDK 21, Node.js 24.21.0 или новее, npm 10+ и Docker для PostgreSQL/Testcontainers. Maven запускается через Wrapper.

```bash
npm ci
npm run docker:db:up
./mvnw
```

Этот dev-режим использует PostgreSQL из `src/main/docker/postgresql.yml` и приложение на `localhost:8080`. Для отдельного Vite запустите `npm start`: порт 9000 проксирует API на 8080. Не запускайте dev-режим поверх занятого порта Compose. Полный локальный email-стек описан выше.

```bash
./mvnw -ntp -P!webapp verify       # unit + реальные PostgreSQL integration tests
npm run lint
npm run typecheck
npm run test:ui
npm run test:tools
node --test scripts/notification-mail-fixture/test/*.test.mjs
node --test scripts/mailpit-preview/preview.test.mjs
npm run api:check
npm run build:ui
```

Tracked Playwright запускается против уже работающего отдельного локального стенда. Один раз установите браузер через `npm run playwright:install` (в Linux CI также нужны системные зависимости Chromium). Подготовьте вне репозитория файл seed-администратора формата `{ "email": "…", "password": "…" }` с правами `0600`, затем:

```bash
export E2E_BASE_URL=http://127.0.0.1:8080
export E2E_ADMIN_CREDENTIAL_FILE=/absolute/private/path/admin.json
export E2E_RUN_ID=local-demo-01
export E2E_FIXTURE_PREFIX=cf-demo
npm run test:e2e
```

Каждому запуску задавайте новый ID и используйте отдельную тестовую БД. Тесты создают данные через штатный API и UI, не очищают их и не подменяют backend. Правила отчётов и трассировок находятся в [docs/defense.md](docs/defense.md).

## API и устройство приложения

- [Канонический OpenAPI](docs/api/campusflow.openapi.yaml) и [снимок работающего API](docs/api/openapi.json).
- [Postman-коллекция](docs/api/CampusFlow.postman_collection.json), [ER-модель](docs/architecture/data-model.md), [модель доступа](docs/planning/DOMAIN_AND_ACCESS.md).
- [Спецификация](docs/planning/CAMPUSFLOW_DESIGN.md), [UI/UX](docs/planning/UI_UX_DESIGN.md), [план реализации](docs/superpowers/plans/2026-10-08-campusflow-implementation.md).

`npm run api:generate` создаёт TypeScript-типы из канонического YAML; `npm run api:check` проверяет их актуальность. Springdoc `/v3/api-docs` доступен ADMIN. Для экспорта фактического API передайте действующий JWT только через окружение:

```bash
export CAMPUSFLOW_API_BASE_URL=http://127.0.0.1:8080
export CAMPUSFLOW_API_TOKEN='<JWT локального ADMIN>'
npm run api:live:export
npm run api:live:check
unset CAMPUSFLOW_API_TOKEN
```

Снимок не содержит токен; автоматически сгенерированный адрес текущего сервера сохраняется относительным, чтобы смена локального порта не создавала ложное расхождение.

## Состояние разработки

Актуальные результаты, ограничения и следующий шаг находятся в [PROJECT_STATE.md](PROJECT_STATE.md) и [TASKS.md](TASKS.md). Для продолжения работы сначала прочитайте [AGENTS.md](AGENTS.md). Исторический MVP и его проверки описаны в [приёмке M1](docs/implementation/M1_REVIEW_ACCEPTANCE_2026-10-14.md).

В рабочем каталоге `target/` сохранены локальные доказательства проверок и сборки; они не входят в Git. Не удаляйте их командой `mvn clean` при передаче текущей рабочей копии. Публичная поставка CF-18 остаётся отдельным условным этапом с бюджетом 0 ₸.
