# CF-15 — начальная часть: команды

Обновлено: 11.10.2026, Asia/Almaty. Рабочая копия /home/museki/Документы/CampusFlow, ветка campusflow/implementation, исходный HEAD 502847ff13c589c8434130306f01a0b0c050b8ee. Общий координатор проекта остаётся в исходном чате.

## Область

Командная часть включает «Мои команды», создание, приватный поиск по TeamCardDTO, деталь и редактирование лидером, заявки и приглашения с решениями и отменой. Сохранены kk/ru/en, бело-синий Swiss-стиль и принятые generated types. Каталог не показывает скрытые project IDs или контакты; членство в команде не открывает все проекты. Остальные разделы CF-15, уведомления CF-14 и операции CF-08 вне поручения. Production auth/profile/locale, backend, OpenAPI и generated TypeScript в этой итерации не менялись.

## Версия и границы patch

Изначальный baseline принятой оболочки CF-03/CF-14 хранится в target/cf15-teams/baseline/files.tar.gz и baseline/manifest.json. **Проверенный SHA-256 baseline manifest: 0b747e049721bbadd5d59dfd16909f713991395799f923f751b16ca917810be9.** Ранее напечатанный в этом отчёте suffix был ошибочным; архив не заменялся.

Предыдущая командная версия заморожена в target/cf15-teams/v3-to-final.patch и v3-to-final-manifest.json. Перед текущей правкой сохранён target/cf15-teams/tr2-base-snapshot/ с 33 путями: прежняя область, явно включая src/main/webapp/app/modules/campusflow/account/profile.spec.tsx, и этот отчёт. Её manifest — target/cf15-teams/tr2-base-manifest.json. Новый patch относительно этого снимка — target/cf15-teams/tr2-to-final.patch, manifest — target/cf15-teams/tr2-to-final-manifest.json. Файлы проверки, точные команды, полный stdout/stderr и exit-коды находятся в target/cf15-teams/fix5-_, fix6-_, coordinator-fix5-* и coordinator-fix6-*; перечень итоговых запусков — coordinator-fix6-commands.json. HEAD, ветка и чужие файлы не сбрасывались.

## Исправления

- **T-R2.** Fresh preflight перед POST остаётся. Если POST вернул неизвестный результат, чтение актуального списка обновляет отображаемые команды, но всегда оставляет unknown, оба поля черновика и запрет повторного POST. Даже единственная новая команда с тем же name/description и другим ID не считается результатом этой операции: её могла создать другая сессия. Перечитывание не очищает ввод и не вызывает navigate. Только обычный успешный ответ исходного POST открывает возвращённую TeamDTO. Backend endpoint и idempotency key не добавлялись.
- **Параллельный Vitest.** Только в profile.spec.tsx два теста после 401 теперь ждут появления поля Email через findByLabelText перед вводом. Раньше проверка отсутствия .cf-profile могла завершиться при пустом контейнере маршрутов до появления Login. Проверки credentials, черновика и изоляции пользователей сохранены; production CF-14 не менялся.
- **T-R1 и guards.** Инвалидация старого GET после успешного PUT, новая version для следующего Save, защита аккаунта/ресурса и переход /teams/3→/teams/4 остались в коде и текущем регрессионном наборе.

Новый RED в target/cf15-teams/fix5-tr2-red-final.log/.exit (exit 1) воспроизвёл ложный переход в TeamDetail команды ID4, созданной другой сессией после preflight A и неизвестного POST A. Предварительный RED с ошибкой fixture сохранён отдельно как fix5-tr2-red.log/.exit и не считается доказательством дефекта. GREEN regression проверяет unknown, name+description, отсутствие navigate, blocked second POST и повторное чтение. Прежний тест, ожидавший автоматического успеха по одному новому ID, заменён консервативным ожиданием. Отдельный deferred preflight regression проверяет, что подтверждённый ответ исходного POST открывает деталь именно возвращённого ID.

Изменены только team-list.tsx, teams.spec.tsx, teams.review.spec.tsx и account/profile.spec.tsx; их exact diff и хеши фиксирует manifest. Тот же coder выполнил production и тестовые правки.

## Проверки текущей версии

| Проверка                                | Фактический результат                  | Артефакт                                               |
| --------------------------------------- | -------------------------------------- | ------------------------------------------------------ |
| Targeted teams + profile                | 36/36 PASS                             | target/cf15-teams/coordinator-fix6-targeted.log/.exit  |
| Обычный полный parallel Vitest отдельно | 27 файлов, 194/194 PASS                | target/cf15-teams/coordinator-fix6-parallel.log/.exit  |
| TypeScript typecheck                    | exit 0                                 | target/cf15-teams/coordinator-fix6-typecheck.log/.exit |
| ESLint teams/** + profile.spec.tsx      | exit 0                                 | target/cf15-teams/coordinator-fix6-lint.log/.exit      |
| Prettier изменённых files               | exit 0                                 | target/cf15-teams/coordinator-fix6-prettier.log/.exit  |
| Vite production build                   | exit 0; output target/cf15-teams/build | target/cf15-teams/coordinator-fix6-build.log/.exit     |

Есть также **неуспешный** full parallel run: target/cf15-teams/fix5-full-parallel-final.log/.exit (exit 1, 192/194) во время одновременных targeted/typecheck/lint/build проверок. Два падения относятся к неизменённому shell.spec.tsx: ожидаемые call counts для locale update/read. Отдельный shell run 8/8 и четыре самостоятельных ordinary full parallel run 194/194 на той же production-версии прошли; после тестового дополнения coder получил ещё один самостоятельный полный PASS в fix6-full-parallel.log/.exit. Точный механизм этого отказа под конкурентной нагрузкой не установлен; shell/auth production и shell.spec.tsx не менялись, этот красный запуск не скрывается успешными.

Компонентные тесты используют mock API. Chromium fixture и live CF-04 сценарии относятся к более ранней версии; после текущего T-R2 они не повторялись. Backend CF04-R4 закрыт его владельцем и здесь не исправлялся. Общий CF-15 не объявляется готовым.

## Ревью и передача

Узкое независимое ревью T-R2 и синхронизации profile.spec.tsx завершилось **PASS без подтверждённых замечаний**. Reviewer сверил 33/33 хеша manifest с рабочими файлами и побайтное соответствие patch исходному снимку. После ревью изменён только этот абзац отчёта; исходники остались заморожены. Общему координатору передаются этот отчёт, patch, manifest и логи. Новые live-сценарии CF-04 после исправления не выполнялись.
