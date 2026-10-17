# Историческая приёмка локального показа M1 — 14 октября

Для актуального полного MVP используйте [README](../../README.md), [сценарий защиты](../defense.md) и [итоговую верификацию](verification-report.md). Ниже сохранены результаты M1 и команды на момент той приёмки; старые runtime URL/артефакты и раздел «Что оставалось» не определяют текущую готовность.

Обновлено14.10.2026. Функциональная D1 принята по composite T2; его ограничения описаны ниже. Временный стенд очищен по явному разрешению пользователя. Полное независимое review и исправления шести P2 завершены; [приёмка M1](M1_REVIEW_ACCEPTANCE_2026-10-14.md).

## Артефакт M1 после review

Для показа M1 был принят `target/mvp/review/final-gates-14/package/campusflow-review-fixed.jar` (SHA256 `dbe8e9c687f5a984f0ca0affd6ee49bbb7643e27f2e5d8e0dfd469f35efa0084`) и [review lock](../../target/mvp/integration/harness/freeze-lock-review-20261014.json) (SHA256 `7cccee0ed095b28c5ce55a823d1e28fedfe8bb5cc2053be92714a2bff5c82ff3`).325backend/403UI/tools9, package и scoped12API+64browser assertions прошли. Source612/33static/317classes сверены. Новый стенд `run-20261014T081511Z-8aeb9d332061` также очищен: один run-local blob, app и собственная DB/volume; URL не работает. Новый запуск требует нового run и отдельного attachments/. Следующая разработка M2 не меняет этот сохранённый jar.

Ниже сохранены исходная F1 приёмка полного сценария и её ограничения; новый scoped прогон подтверждает именно дельту исправлений, а не новый полный journey.

## Проверенная конфигурация и изолированный прогон

Проверенный артефакт — F1 jar из замороженного локального снимка (HEAD сам по себе его не описывает): JDK 21.0.12.1, Node 24.21.0, PostgreSQL 18.6; lock [freeze-lock-f1.json](../../target/mvp/integration/harness/freeze-lock-f1.json), SHA-256 `3a897ca6c55049d2065584ac2731cc1667995816120ed02c7d26ffcc02115af4`. В lock закреплены frontend manifest `382b01182d0ccabc293e535c93e53ffe57abcf98166792aa2030e849026433e2`, backend manifest `67f1be86e573703b3566d32b3c9179983dc0c9fccec3c5d2c9d877487e7e704f`, OpenAPI `3772e8ef81dc20a2a63d059879bc924b23c5ddc2475c03cd914e727ca043a0db` и generated API `d8753788d4e2d9c815b963e463048fdb657fc2943292f2eebbfc5ab484d6acf6`. Упакованный UI+backend jar `campusflow-final-notification-nullable.jar`, SHA-256 `7cf02bde2236a9079bafeabeaa46d3dd59efe816f907b1dd6843bdcf8105bcc9`; сверены 301 frontend и 338 backend source hashes, а также 33 packaged assets. Подробные результаты — в [отчёте T1](../../target/mvp/integration/harness/report.md).

Пути `.tools/node24` и `.tools/jdk21` и версии проверялись 13.10; сохранённый вывод — [toolchain check](../../target/mvp/integration/harness/evidence/d1-doc-delta/toolchain-check.stdout.log), exit `0`. Перед любыми командами разработки из корня проекта задайте этот toolchain:

```bash
export JAVA_HOME="$PWD/.tools/jdk21"
export PATH="$PWD/.tools/node24/bin:$JAVA_HOME/bin:$PATH"
node --version
java -version
```

В изолированном run `20261013T140510Z-7aa9a3cb2ef7` временная PostgreSQL и упакованное приложение достигли `APP_READY` (HTTP 200); постоянная база `campusflow` не использовалась. Runtime provenance proof от 14.10 связывает PID/SID `40954`, loopback port `43567` с readiness 200, точный jar SHA-256 `7cf02bde2236a9079bafeabeaa46d3dd59efe816f907b1dd6843bdcf8105bcc9` и принадлежащую run DB. Это сохранённое подтверждение, не обещание текущей доступности URL. Browser и Java остановлены; после явного разрешения пользователя временные DB, volume,49 файлов и private fixtures удалены. Accepted collection прошла: 74 запроса, 179 assertions, 57 canonical validations. На F1 jar HTTP workflow проекта 7 подтверждён объединёнными prefix и corrected suffix: итог 89, проверки чтения после завершения и доставка/прочтение уведомления. Prefix имел exit `1` из-за лишнего `projectId` в теле harness-запроса; исправленный suffix завершился с exit `0`. Это две связанные записи одного проекта и jar, а не один успешный запуск.

T2 принят root как composite evidence. Полный journey `browser-journey-full-20261014-01` дошёл через 13 шагов до проекта `COMPLETED` с оценкой 89: 225 assertions, 0 page errors. Его summary имеет статус `FAIL`; runner завершился exit `1` из-за 48 `GET ERR_ABORTED` без request timestamps, поэтому исходную полноразмерную причинность этим артефактом восстановить нельзя. Snapshot исходника full runner не сохранён; доступны source hashes в manifest, stdout/stderr, exit code и screenshots.

Focused `browser-causal-checkpoint-20261014-02` на том же проекте (ID 45, итог 89) и отдельном fixture проекта (ID 46) завершился PASS, exit `0`: 36 assertions, 44 UI checkpoints, 274 API events. Все 54 наблюдавшиеся отмены классифицированы по причинной трассе; HTTP errors, non-abort failures и page errors — 0. Проверены upload `201`, последующий read `200`, delete `204` и соответствующие UI изменения; browser остановлен. Копия checkpoint source сохранена, SHA-256 `97b624f24935f0405c96b925f118bf47fa5b8a7ffe7bb0a21d2976f877455a1a`. Эти два результата принимаются вместе, не как один whole-green full run.

Evidence: [финальный composite T2 report](../../target/mvp/integration/browser-journey/report.md), [composite manifest](../../target/mvp/integration/browser-journey/composite-manifest.json) (SHA-256 `423557e8aea3501f2c35a45e5a3d40938953a624ecc11809e85b4d1a81ab90ea`), [runtime provenance proof](../../target/mvp/integration/runtime/run-20261013T140510Z-7aa9a3cb2ef7/logs/final-cleanup-runtime-provenance-20261014.json) (SHA-256 `0cecc7b578713d2a74a4512e1cef7cf69c279bb7e67194ac18af99866290676d`), [full journey summary](../../target/mvp/integration/runtime/run-20261013T140510Z-7aa9a3cb2ef7/browser-journey-full-20261014-01/browser-journey-summary.json), [его manifest](../../target/mvp/integration/runtime/run-20261013T140510Z-7aa9a3cb2ef7/browser-journey-full-20261014-01/browser-journey-manifest.json), [runner exit](../../target/mvp/integration/runtime/run-20261013T140510Z-7aa9a3cb2ef7/browser-journey-full-20261014-01/runner.exit.txt), [stdout](../../target/mvp/integration/runtime/run-20261013T140510Z-7aa9a3cb2ef7/browser-journey-full-20261014-01/runner.stdout.log), [stderr](../../target/mvp/integration/runtime/run-20261013T140510Z-7aa9a3cb2ef7/browser-journey-full-20261014-01/runner.stderr.log), [causal checkpoint summary](../../target/mvp/integration/runtime/run-20261013T140510Z-7aa9a3cb2ef7/browser-causal-checkpoint-20261014-02/checkpoint-summary.json), [checkpoint manifest](../../target/mvp/integration/runtime/run-20261013T140510Z-7aa9a3cb2ef7/browser-causal-checkpoint-20261014-02/checkpoint-manifest.json), [checkpoint exit](../../target/mvp/integration/runtime/run-20261013T140510Z-7aa9a3cb2ef7/browser-causal-checkpoint-20261014-02/checkpoint.exit.txt), [checkpoint source copy](../../target/mvp/integration/runtime/run-20261013T140510Z-7aa9a3cb2ef7/browser-causal-checkpoint-20261014-02/checkpoint-causality.mjs), [checkpoint screenshots](../../target/mvp/integration/runtime/run-20261013T140510Z-7aa9a3cb2ef7/browser-causal-checkpoint-20261014-02/screenshots/overview-en-mobile.png). Визуальные кадры полного journey: [overview EN](../../target/mvp/integration/runtime/run-20261013T140510Z-7aa9a3cb2ef7/browser-journey-full-20261014-01/screenshots/completed-overview-en-desktop.png), [overview KK](../../target/mvp/integration/runtime/run-20261013T140510Z-7aa9a3cb2ef7/browser-journey-full-20261014-01/screenshots/completed-overview-kk-desktop.png), [overview RU](../../target/mvp/integration/runtime/run-20261013T140510Z-7aa9a3cb2ef7/browser-journey-full-20261014-01/screenshots/completed-overview-ru-desktop.png), [tasks mobile](../../target/mvp/integration/runtime/run-20261013T140510Z-7aa9a3cb2ef7/browser-journey-full-20261014-01/screenshots/completed-tasks-en-mobile.png).

Не переиспользуйте run-папку для нового прогона. Cleanup завершён14.10 после явного разрешения пользователя: удалены ровно49 test blobs, отдельные DB/container/volume и временные учётные файлы. Общий каталог вложений сохранён; постоянная demo-БД не затронута. [Final verification](../../target/mvp/integration/runtime/run-20261013T140510Z-7aa9a3cb2ef7/final-cleanup-verification-20261014.json), SHA-256 `ba8334f9c906ecc4f2602c8bbf3e7857c40cfe66fbc420fb41e4464b71e01cd3`, все4 exit0. Для нового стенда задавайте `CAMPUSFLOW_ATTACHMENTS_DIR` в его отдельной run-папке.

Чтобы подготовить новый изолированный показ, используйте только существующие helpers и порядок запуска из [README harness](../../target/mvp/integration/harness/README.md), с новым run-каталогом и lock для выбранного артефакта. Текущая run-папка использована для принятого composite T2 и не является шаблоном для повторного запуска; старые URL, аккаунты и секреты не копировать. Изолированный путь поднимает временную базу и приложение с UI внутри jar, без постоянной `campusflow` базы и отдельного Vite server.

## Обычная разработка

Это команды из `package.json`, приведены как инструкция; в рамках подготовки этого документа они не запускались. Путь подключает локальную постоянную базу разработки и volume, поэтому используйте его для своей обычной разработки, когда нужен именно этот стенд. Не сбрасывайте базу или volume.

Из корня проекта после установки toolchain:

```bash
npm ci
npm run docker:db:up
npm run app:start
```

Backend доступен на `http://localhost:8080`. Если нужна отдельная Vite-сборка с горячим обновлением, во втором терминале задайте тот же toolchain и выполните `npm start`; UI откроется на `http://localhost:9000`, API проксируется на backend. Эти команды описывают обычную разработку и не заменяют подтверждённый изолированный прогон выше.

## Порядок показа — 10–15 минут

Подготовьте реальные отдельные входы `STUDENT`, `MENTOR` и `ADMIN`; в новом изолированном окружении первоначальный ADMIN создаёт штатный Liquibase seed, студента регистрируют обычной регистрацией, а учётную запись наставника создаёт ADMIN. Не записывайте seed-пароль, пароли, токены или приватные файлы учётных записей в документ и скриншоты. Для итоговой сдачи нужен текущий лидер команды: участник `TeamMember` с ролью `LEADER` и общей ролью аккаунта `STUDENT`. Обычный участник и ADMIN не отправляют проект на итоговую проверку вместо лидера; вернуть проект и принять его с оценкой может только назначенный текущий наставник.

1. **Студент, 2 минуты:** открыть доступную команду и проект, показать статус, состав, сменить язык интерфейса kk → ru → en, затем на мобильной ширине пройти один пункт клавиатурой. В проекте есть семь разделов: **Обзор, Задачи, Этапы, Участники, Файлы, Обсуждение, Оценка**.
2. **ADMIN и наставник, 2 минуты:** в `/admin/projects` назначить проекту наставника. Под назначенным MENTOR открыть `/mentor/projects` и одобрить первоначальную отправку; ADMIN назначает наставника, но не принимает решение за него.
3. **Лидер и участник, 3 минуты:** показать проектные задачи и этапы, назначение, переход задачи через `REVIEW` к `DONE`, комментарий и обратную связь наставника. Для итоговой отправки проект должен быть `IN_PROGRESS`, содержать хотя бы одну задачу, все задачи должны быть `DONE`, все созданные этапы — `COMPLETED`.
4. **Файлы и уведомления, 2 минуты:** в «Файлах» показать доступный проектный или задачный файл; отдельно показать, что доступ зависит от текущих полномочий. Открыть уведомление о задаче и отметить его прочитанным. Завершённый проект доступен только для чтения.
5. **Итоговая проверка, 3–5 минут:** текущий лидер команды отправляет проект в `REVIEW`; назначенный наставник возвращает его с причиной, лидер исправляет и отправляет повторно. Наставник в `/mentor/reviews` принимает проект и сохраняет пять оценок **13 / 27 / 18 / 17 / 14** (идея и актуальность, реализация, задачи, техническое качество, презентация и документация). Серверный итог — **89 / 100**.

T2 composite подтвердил переключение kk/ru/en и mobile checkpoints. Клавиатурный шаг остаётся частью плана показа; отдельно заявлять сертификацию доступности по этому walkthrough не следует. Не имитируйте ответ сервера и не выдавайте незавершённый UI шаг за пройденный.

## Что оставалось после M1

В согласованном M2 остаются полная приёмка CF08 lifecycle, My Tasks и dashboards, email/напоминания и дополнительные каналы, а также полный CF17 CI, commit и защита/передача поставки. Функциональная D1 принята; cleanup завершён. Три независимых review получены, подтверждённые замечания исправляются перед итоговой приёмкой M1-R1.
