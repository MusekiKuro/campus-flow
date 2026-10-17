# CF-07 — этапы и проверка наставником

Обновлено 12.10.2026, Asia/Almaty. Ветка `campusflow/implementation`; рабочая копия содержит результаты других задач. Этот отчёт описывает область CF-07, а не приёмку всей ветки.

## Результат

- Добавлены project-scoped GET/list и лидерские create/update/delete этапа. До начала работы этап остаётся `NOT_STARTED`; при Project `IN_PROGRESS` лидер проводит `NOT_STARTED → IN_PROGRESS → COMPLETED` и `COMPLETED → IN_PROGRESS`. Переходы требуют причины. Обычный участник, наставник и ADMIN не меняют этап от имени лидера.
- Текущий назначенный наставник может отдельно отметить проверку только `COMPLETED`-этапа при Project `IN_PROGRESS`. Повторная проверка создаёт новое событие. Правка или переоткрытие лидером сбрасывает текущую отметку; повторное завершение её не восстанавливает. Проверка не меняет статус этапа и не вводит барьер сдачи.
- В ответе `overdue` вычисляется по началу следующего дня Asia/Almaty; `COMPLETED` всегда возвращает `false`. GET/list исключают логически удалённое, список упорядочен по deadline/id. Необязательные completed/check поля опускаются до появления факта.
- Добавлена `cf_milestone_history`: события, актор, время, причина, переходы и снимки прежней/новой проверки и завершения. Запись происходит в той же транзакции, триггер PostgreSQL запрещает UPDATE/DELETE истории. История сохраняется после правки, переоткрытия, повторной проверки и логического удаления.
- Все writes используют блокировки Team → Project → Actor User → Milestone, после ожидания перепроверяют текущую роль, видимость, статус и версию этапа. Дедлайн этапа не может быть позже актуального дедлайна проекта. Project.version от дочерней команды не меняется.
- Для архивной закрытой команды ADMIN и текущий наставник сохраняют GET/list доступ к завершённым этапам; бывший лидер и посторонний студент получают 404. До CF-08 workflow закрытия нет, поэтому этот read scope проверен committed SQL-фикстурой с закрытой командой, завершённым проектом, задачей DONE и оценкой; это не E2E проверка закрытия.

## Файлы и интеграция

Собственная область: `src/main/java/com/campusflow/milestone/`, `src/test/java/com/campusflow/milestone/`, `src/main/resources/config/liquibase/changelog/20261012070100_cf07_milestone_history.xml`, `target/cf07/postman-additions.json`. Исходные `domain/Milestone.java` и `repository/MilestoneRepository.java` не менялись. Снимок и SHA до работы находятся в `target/cf07/baseline/`, итоговый перечень — `target/cf07/manifest-draft.json`, патч — `target/cf07/patch.diff`.

Общую интеграцию `liquibase/master.xml`, `TechnicalStructureTest` и основную Postman collection ведёт `/root/cf05_projects`. Путь миграции и отдельные 15 Postman requests переданы ему; `target/cf07/postman-additions.json` вставляется после `Start approved work` и добавляет переменные `milestoneId`, `milestoneVersion`.

## Проверки и статус

- RED до реализации: общий запуск с 28 ожидаемыми поведенческими отказами из-за отсутствующих endpoints, без ошибок компиляции; unit/ArchUnit прошли. Запуск выполнял интегратор.
- Общий GREEN3 до новых evidence-тестов: 56/56 unit и 36/36 scoped integration PASS. После двух новых проверок владелец общей сборки выполнил `./mvnw -ntp verify`: 56/56 unit, 208/208 integration, ArchUnit/checkstyle, `BUILD SUCCESS`/exit 0. В CF-07: `MilestoneIT` 7/7, `MilestoneConcurrencyIT` 8/8, `MilestoneClockIT` 1/1. Источник прочитанного лога: `target/cf06/logs/final-default-verify.log`; запуск выполнял `/root/cf05_projects`, не автор этого отчёта.
- Гонки используют две транзакции и наблюдение реального `pg_stat_activity.wait_event_type='Lock'`, затем проверяют committed результат и число audit-событий победителя/проигравшего. Миграция разобрана XML parser. Предварительное независимое production review не выявило блокирующих замечаний; новые тесты и итоговые материалы переданы на отдельную проверку. Реальный HTTP на временном стенде, финальное review и приёмка CF-07 ещё не подтверждены.
