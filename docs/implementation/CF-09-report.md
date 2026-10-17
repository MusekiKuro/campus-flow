# CF-09 M1-B1 — FinalReview API

Дата: 13.10.2026, ветка `campusflow/implementation`. HEAD на начало работы: `502847ff13c589c8434130306f01a0b0c050b8ee`; фактический baseline рабочей копии зафиксирован отдельными SHA-256, поскольку доработки CF-01…08 уже лежали в незакоммиченном дереве.

## Реализация

Добавлены readiness, submit, return, accept, evaluation read и submission-members read. Submit проверяет только три утверждённых условия, сериализует дочерние записи Project lock, блокирует актуального актора и все ID действующих связей по возрастанию до фильтрации недоступных аккаунтов, повторно вычисляет участников и записывает immutable snapshot вместе со статусом, номером сдачи и историей. Return доступен текущему назначенному наставнику с причиной. Accept в одной транзакции сохраняет строгую рубрику и серверную сумму, переводит проект в `COMPLETED`, пишет историю и один безопасный outbox event. Чтение проходит текущую project access policy.

OpenAPI, существующие `ProjectWriteGuard`, `ProjectService`, `InitialReviewService`, `DomainEvents` и четыре готовых FinalReview теста не менялись. Миграция не понадобилась. Внесено шесть новых production-файлов, patch и manifest находятся в [снимке M1-B1](../../target/mvp/backend/cf09-m1b1/manifest.json).

## Проверки

Успешный backend-only прогон с выключенным Maven `webapp` profile:

```text
JAVA_HOME="$PWD/.tools/jdk21" PATH="$PWD/.tools/jdk21/bin:$PATH" ./mvnw -ntp -P\!webapp -Dit.test=FinalReviewIT,FinalReviewConcurrencyIT,CompletedReadOnlyIT,MembershipLifecycleIT,MembershipLifecycleConcurrencyIT,TeamArchiveIT verify
exit 0 — BUILD SUCCESS
Surefire: 56 tests, 0 failures, 0 errors
Failsafe: 26 tests, 0 failures, 0 errors (17 CF-09, 9 CF-08)
Checkstyle: 0 violations
```

Свежие Surefire/Failsafe XML и логи сохранены в `target/mvp/backend/`; итоговый combined log — `cf09-cf08-scoped-verify.log`, snapshot текущих XML — `cf09-m1b1/`. Первый запуск в sandbox завершился до Failsafe из-за запрета Byte Buddy self-attach, затем тот же scoped прогон прошёл с разрешённым JVM attach и Docker Testcontainers. Отдельный frontend/API npm check и full-webapp Maven build в эту backend проверку не входили.

Это завершает M1-B1 implementation и её scoped verification; полный CF-09 checkpoint и дальнейший независимый review остаются отдельными этапами координатора.
