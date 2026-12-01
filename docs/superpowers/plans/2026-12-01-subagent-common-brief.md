# Общие правила для субагентов (поручение 01.12.2026)

Проект: CampusFlow — JHipster, Spring Boot 4 / Java 21, React + TypeScript, PostgreSQL, Liquibase. Языки UI: kk/ru/en (полноценный казахский). Стиль: белый/синий Swiss `#FFFFFF` / `#002FA7`, переиспользовать существующие компоненты, токены и паттерны модулей `src/main/webapp/app/modules/campusflow/`.

Перед работой прочитай: `AGENTS.md` (границы), `docs/planning/DOMAIN_AND_ACCESS.md` (права), соответствующий раздел `campusflow_features_roadmap.md` (если твоя задача FEAT-xx), и код соседних модулей, которые ты расширяешь.

## Окружение (Windows, Git Bash)

- Ты работаешь в изолированном git worktree. Первым делом: `cmd //c "mklink /J node_modules D:\\CampusFlow\\node_modules"` в корне worktree (не коммитить).
- `export JAVA_HOME="/c/Program Files/Eclipse Adoptium/jdk-21.0.13.10002-hotspot"` и `export MAVEN_OPTS=-Xmx1536m`.
- Maven всегда с `-ntp -Dskip.installnodenpm -Dskip.npm --batch-mode`. Компиляция: `./mvnw ... -DskipTests test-compile`. Прицельные unit-тесты: `./mvnw ... -Dtest='FooTest,BarTest' -Dsurefire.failIfNoSpecifiedTests=false test`. Также `TechnicalStructureTest` (архитектура) и `./mvnw -ntp checkstyle:check`.
- Docker здесь НЕТ: интеграционные тесты `*IT.java` (Testcontainers/PostgreSQL) локально не запускаются. Пиши их по образцу существующих IT и добейся компиляции; координатор прогонит их позже. Не выдавай непрогнанные IT за PASS.
- Параллельно работают ещё ~5 агентов на машине с 16 GB: не запускай полный набор тестов, только прицельные.
- UI: `npx vitest run <пути spec>`, `npm run typecheck`, `npx eslint <изменённые файлы>`, `npx prettier --check <изменённые файлы>` (при необходимости `--write`).
- OpenAPI: контракт `docs/api/campusflow.openapi.yaml` — добавляй только свои пути/схемы, затем `npm run api:generate` и `npm run api:check`.

## Общие файлы (правки минимальные и только добавлением)

`routes.tsx`, меню в `shell/app-shell.tsx`, `src/main/webapp/i18n/{en,ru,kk}/campusflow.json`, `docs/api/campusflow.openapi.yaml` и сгенерированные типы, `liquibase/master.xml`, `SecurityConfiguration.java`. Другие агенты меняют их параллельно, координатор сольёт ветки, поэтому не переформатируй и не переупорядочивай чужие участки.

## Запрещено

- Изменять `PROJECT_STATE.md`, `TASKS.md`, `AGENTS.md` (их ведёт координатор).
- Подключаться к Oracle VM, использовать или выводить секреты, делать сетевые вызовы к AI-провайдерам или Resend (только моки/фейки в тестах).
- `git push`, reset, stash, rebase, массовый checkout. Не трогать файлы вне своей задачи, кроме общих выше.

## Завершение

1. Отчёт `docs/implementation/<ID>_REPORT_2026-12-01.md` на русском: что сделано, файлы, какие команды запускались и их результат, что не проверено.
2. Коммит(ы) в ветку своего worktree, conventional commits, в конце сообщения строка `Co-Authored-By: Claude Sonnet 5.5 <noreply@anthropic.com>`. Не коммить `node_modules`.
3. Финальный ответ координатору: имя ветки, хеш коммита, команды проверок с результатами, известные ограничения и места, где возможны конфликты с другими агентами.
