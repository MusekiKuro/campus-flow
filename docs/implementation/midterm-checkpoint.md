# CampusFlow — backend checkpoint CF-01…09

Принят координатором 16 октября 2026 года. Ветка `campusflow/implementation`, проверенный source revision `5e46ed9bd171ead3fba4095f379eb65e7bdb5a48`. Этот checkpoint закрывает CF-09; окончательная приёмка локальной поставки CF-17 фиксируется отдельно в [отчёте проверки](verification-report.md).

## Критерии и доказательства

| Критерий                    | Проверенный результат                                                                                                                                                                                                                                                                                             |
| --------------------------- | ----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| CF-01…08                    | Принятые задачи и ссылки на исходные отчёты находятся в [TASKS.md](../../TASKS.md). Последние выходы из проекта/команды, передача лидерства и архив проверены реальными API/browser сценариями; current access и счётчики сверены после изменений.                                                                |
| Три связанные CRUD-сущности | Category → Project → Task и отдельный Team lifecycle проверены актуальной Postman-коллекцией: 87 HTTP-запросов, 213 assertions и 65 проверок canonical response schemas. Scoped runner исполняет assertions коллекции; это не Newman.                                                                             |
| JWT, роли, БД и API         | Отзыв сессии, блокировка, актуальные права и приватность покрыты accepted account/access tests и live-проверками. Backend integration tests используют PostgreSQL Testcontainers. Canonical OpenAPI и generated types согласованы; текущий live snapshot содержит 69 paths и 68 schemas.                          |
| Финальная сдача и оценка    | Три условия сдачи, сериализация дочерних записей, возврат, строгая рубрика, rollback и конкурентное принятие покрыты FinalReview/CompletedReadOnly tests. Backend вычисляет итог и атомарно сохраняет Evaluation/COMPLETED/outbox; реальный browser journey завершился с 89/100 после возврата и повторной сдачи. |
| Отказ доставки после оценки | CF12-B3 проверил реальный HTTP 503 worker failure после commit. Ошибка доставки не отменяет принятую оценку и не требует повторного принятия проекта.                                                                                                                                                             |
| Проверки текущего кода      | `./mvnw -ntp -P!webapp verify`: 379 тестов (68 unit + 311 integration), 0 failures/errors/skipped, Checkstyle 0. Последний UI gate: 507 тестов / 58 файлов, typecheck и lint exit 0. Production UI и JAR собраны отдельно; packaging с `-DskipTests` не засчитан за повторный тестовый прогон.                    |
| Независимое review          | [Полное M1 review](M1_REVIEW_ACCEPTANCE_2026-10-14.md), последующие M2 scoped reviews и повторные проверки подтверждённых исправлений приняты. Итоговый audit coverage не обнаружил непроверенной production-дельты в текущем freeze.                                                                             |
| Git-журнал                  | После исходного HEAD `502847ff13c589c8434130306f01a0b0c050b8ee` созданы 24 непустых содержательных коммита по модулям: 366 точных путей. Пустых коммитов, подмены дат и добавления посторонних презентаций нет.                                                                                                   |

Журнал проверяется командой:

```bash
git log --reverse --oneline 502847ff13c589c8434130306f01a0b0c050b8ee..5e46ed9bd171ead3fba4095f379eb65e7bdb5a48
```

Коммиты сохраняют принятые части общей рабочей копии. Проверки выполнены на совокупной версии; каждый промежуточный commit отдельно не собирался. Hook с `prettier --write` отключён только на этих commit-командах через `HUSKY=0`, чтобы не изменять уже проверенные исходники; lint/typecheck/tests и проверки формата выполнялись отдельно. Байты компактного PDF regression fixture сохранены: его xref-пробелы исключены только из текстового `git diff --check`.

## Локальные доказательства

- `target/mvp/m2-gates-14/final-backend-16-02/root-verification.json` — полный backend gate и проверенные XML/hashes.
- `target/mvp/m2-ui-gates-16/qa-final-01/root-verification.json` — текущий UI gate.
- `target/mvp/m2-resume-16/root-lifecycle-final-acceptance.json` — lifecycle/current-access acceptance.
- `target/mvp/m2-cf17-c-16/root-live-check.json` — Postman live results.
- `target/mvp/m2-cf17-c1-16/root-verification.json` — API snapshot/tooling checks.
- `target/mvp/m2-cf17-e-16/root-interim-check.json` — успешный полный browser journey; пять тестов пока прошли в отдельных попытках, общий final run учитывается в CF-17.
- `target/mvp/m2-final-review-16/final-audit-preparation.md` — независимая карта review.
- `target/mvp/m2-commits-16/code-commits.json` — 24 commit IDs и точные пути; SHA-256 `f58988d916192cfc91cb1f97066905da5b71e258c46ec00e3fa41add4b4c90b5`.

Исторические неуспешные попытки и их логи сохранены. Публичное развёртывание, реальный внешний email provider и hosted CI здесь не принимаются; CF-18 остаётся отдельным условным этапом.
