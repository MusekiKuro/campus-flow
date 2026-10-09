# CF-01: генерация основы CampusFlow

Обновлено: 09.10.2026, Asia/Almaty. Рабочая копия: `/home/museki/Документы/CampusFlow`, ветка `campusflow/implementation`; исходный документальный commit координатора — `cb16ea4`. Этот файл описывает только результат CF-01. Фактические проверки и блокеры — в [отчёте CF-01](CF-01-report.md).

## Выбор и источники

- [Релиз JHipster 9.4.0](https://github.com/jhipster/generator-jhipster/releases/tag/v9.4.0) сообщает о Playwright и React/Vite; [релиз 9.3.0](https://github.com/jhipster/generator-jhipster/releases/tag/v9.3.0) объявляет Spring Boot 4 единственной генерируемой веткой.
- [Фактический `package.json` генератора 9.4.0](https://raw.githubusercontent.com/jhipster/generator-jhipster/v9.4.0/package.json) требует Node `^22.18.0 || >=24.11.0`, npm `>=10.0.0`. Локальные Node 22.23.2/npm 12.1.0 подходят для генератора.
- Генератору переданы явные параметры из `jhipster app --help`/`jhipster describe app --json`. Устаревшая общая страница JHipster не использовалась как единственный источник параметров.
- Сгенерированный `package.json` уже требует Node `>=24.21.0`; его собственный `pom.xml` закрепляет Node `v24.21.0` и npm `12.0.2` для frontend Maven plugin. Для проверок использован официальный portable Node 24.21.0 (локальный npm 11.19.0); это различие подтверждено файлами и фактическим запуском.

## Воспроизведение генерации

Во время генерации пакет `generator-jhipster@9.4.0` был установлен во временный каталог `/tmp/campusflow-tools`, JDK 21 был на PATH. Эти временные каталоги после смены дня уже отсутствуют; для воспроизведения команды нужно снова подготовить эквивалентные toolchain и пакет. Команда генерации (запускается в корне пустой прикладной части репозитория, с сохранением исходных документов):

```bash
node /tmp/campusflow-tools/node_modules/generator-jhipster/dist/cli/jhipster.cjs app \
  --defaults --base-name campusflow --package-name com.campusflow \
  --application-type monolith --auth jwt --database-type sql \
  --prod-database-type postgresql --dev-database-type postgresql \
  --database-migration liquibase --build maven --client-framework react \
  --enable-translation --native-language en --language en ru \
  --test-frameworks playwright --with-admin-ui --cache-provider no \
  --skip-git --skip-install --disable-blueprints
```

`--skip-git` сохранил имеющийся репозиторий и историю координатора; `--skip-install` отделил генерацию от контролируемого `npm ci`. Конфигурация генератора — [.yo-rc.json](../../.yo-rc.json): монолит, Maven, JWT, SQL/PostgreSQL для dev/prod, Liquibase, React, en/ru, Playwright и admin UI. Генератор сообщил Spring Boot **4.1.1** и React **19.3.0**. Казахского языка в стандартном каталоге генератора нет; полная локализация kk относится к CF-14, а текущая основа включает i18n и словари en/ru.

## Проверенные версии и пути

| Компонент | Фактическое значение | Источник |
| --- | --- | --- |
| JHipster | 9.4.0 | `jhipster --version`, `.yo-rc.json` |
| Java | Temurin 21.0.12.1+1, target/release 21 | `java -version`, `./mvnw -version`, `pom.xml` |
| Spring Boot | 4.1.1 | parent и effective POM |
| JUnit Jupiter | 6.0.3 | `junit-jupiter.version` effective POM; исполнение тестов см. отчёт |
| Maven Wrapper | 3.9.16 | `./mvnw -version` |
| Node / npm для проверки | 24.21.0 / 11.19.0 | portable toolchain, `node --version`, `npm --version` |
| React / TypeScript / Vite / Vitest | 19.3.0 / 6.0.3 / 8.3.0 / 5.0.0 | `package.json`, клиентские проверки |
| concurrently / Sass после fix round 1 | 10.0.6 / 1.105.1 | `package.json`, `package-lock.json`; повторные клиентские проверки в отчёте |
| PostgreSQL image | `postgres:18.6` | `DatabaseTestcontainer.java`, Docker Compose |

Главные пути: [сервер](../../src/main/java/com/campusflow), [клиент](../../src/main/webapp/app), [dev PostgreSQL конфигурация](../../src/main/resources/config/application-dev.yml), [Liquibase master](../../src/main/resources/config/liquibase/master.xml), [Testcontainers конфигурация](../../src/test/java/com/campusflow/config/DatabaseTestcontainer.java), [BootstrapIT](../../src/test/java/com/campusflow/BootstrapIT.java), [Docker PostgreSQL](../../src/main/docker/postgresql.yml). Production UI и `/api/**` идут через Spring Boot на одном origin `:8080`; отдельный Vite dev server `:9000` проксирует API.

`pom.xml` сохраняет Java 21, Boot 4 и JUnit 6; образ Jib выровнен на Temurin 21 JRE. `package.json` предоставляет `typecheck`, `test:ui`, `build:ui`, `test:e2e`, `api:generate`, `api:check`, `lint`. OpenAPI экспортируется из работающего защищённого `/v3/api-docs` через [скрипт](../../scripts/openapi.mjs) с JWT администратора и проверяется сравнением с сохранённым контрактом.

`postgresql.yml` использует именованный Compose volume `postgresql-data:/var/lib/postgresql` для PostgreSQL 18; `services.yml` и `app.yml` объявляют этот же volume для своих `extends`. `docker:db:down` сохраняет volume, `docker:db:reset` удаляет его через `down -v`. Все три Compose файла прошли `config --quiet` с exit 0. На отдельном тестовом Compose project контрольная запись пережила `down/up`; тестовый volume затем удалён явным `down -v`. Итоговый Maven `verify` прошёл с настоящим Testcontainers PostgreSQL 18.6: 46 unit и 117 integration tests, включая оба `BootstrapIT`. Live JWT/OpenAPI и 41 Playwright тест также прошли; точные логи и команды — в [отчёте CF-01](CF-01-report.md).

Portable JDK 21 получен с [Adoptium Temurin](https://adoptium.net/temurin/releases?version=21), SHA-256 `ce79869e1307ed8ee1e2baa86a412b1eb5b75d10a01006d788a6f968bcfaee94` совпал с официальными метаданными. Portable Node 24.21.0 получен из [официального каталога Node](https://nodejs.org/dist/v24.21.0/), SHA-256 `fd8e59d5a511510f6a298afb548f18c7d2b1be404d8b4a27d94fbe49f56cb2d6` совпал с `SHASUMS256.txt`. После потери временных каталогов 08.10 оба архива повторно скачаны 09.10, хеши вновь совпали, toolchain распакованы в игнорируемый `/.tools/` для runtime-проверок. Обычная среда должна предоставлять Java 21 и Node 24.21+ на PATH.
