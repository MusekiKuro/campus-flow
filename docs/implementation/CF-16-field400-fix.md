# CF-16 — field-level 400 for method validation

Рабочая копия `/home/museki/Документы/CampusFlow`, 12.10.2026 (Asia/Almaty). Узкая интеграционная правка `ApiProblemAdvice` после подтверждённого live-дефекта ADMIN UI. CF-06 приостановлена на baseline; исходники/тесты CF-06 не изменялись.

## Поведение и границы

Реальный `PUT /api/categories/{id}` с `nameEn` длиной 201 символ давал HTTP 400 `request.validation`, но `fieldErrors=[{field:"request",code:"invalid"}]`. UI не мог сопоставить ошибку с полем. `HandlerMethodValidationException` содержит вложенный `ParameterErrors` с `FieldError(nameEn, Size)`, а прежний advice записывал только имя параметра метода. Теперь вложенные field errors переносят field path и validation code в публичный `ApiProblem`. Если вложенных ошибок нет, прежний fallback для path/query остаётся. Значения полей и текст исключения в ответ не добавляются.

Точно изменены `src/main/java/com/campusflow/shared/ApiProblemAdvice.java` и `src/test/java/com/campusflow/account/ApiProblemMvcIT.java`. Тест использует реальный `CategoryResource` path с невалидным `nameEn` и проверяет `fieldErrors[0]={field:nameEn,code:Size}`, неотражение исходного значения; дополнительно проверены поле `firstName` у ADMIN user и query `page=-1`. Существующий `ApiProblemMvcTest` оставлен без изменений и также проверен. Отдельная правка CF-07 canonical YAML/generated types сделана её владельцем; этот task patch её не включает.

## Доказательства

[Baseline](../../target/cf16-admin-field400/baseline/manifest.json) создан до исправления из фактической рабочей копии: 7 relevant файлов и полный Git status, включая untracked/deletions. HEAD указан только информативно, не использован как baseline. Копии исходных файлов лежат в `target/cf16-admin-field400/baseline/files/`.

[Meaningful RED](../../target/cf16-admin-field400/red1.log): `ApiProblemMvcIT.categoryUpdateReportsNestedInvalidFieldWithoutEchoingItsValue` провалился `expected nameEn, got request`; 1 failure из 3 IT, остальные проверки прошли. [Целевой GREEN](../../target/cf16-admin-field400/green1.log): `ApiProblemMvcTest` 6/6 и `ApiProblemMvcIT` 3/3, `BUILD SUCCESS`, exit 0.

После узкого исправления общий `JAVA_HOME="$PWD/.tools/jdk21" PATH="$PWD/.tools/jdk21/bin:$PWD/.tools/node24/bin:$PATH" ./mvnw -ntp verify` прошёл с webapp: [лог](../../target/cf16-admin-field400/default-verify.log), exit 0, `BUILD SUCCESS`. Точные XML этого запуска — [Surefire](../../target/cf16-admin-field400/xml/default-verify/surefire) 13 suites/56 tests и [Failsafe](../../target/cf16-admin-field400/xml/default-verify/failsafe) 25 suites/169 tests; failures/errors/skips 0. Список XML выбран по suites успешного лога, старые XML из общего `target/failsafe-reports` не включены.

[Стабильный полный jar](../../target/cf16-admin-field400/runtime/campusflow-field400-contract.jar) SHA-256 `8945bb05b14673cfd685f6f09a76d74559644fd8cfd1cecfd1362d9779cd5285` содержит static index/assets. На момент сборки canonical YAML SHA-256 `b234c1637cd5d0b79c7b544d868ccea3047b9855d2789aab10967ae253f9c941` и generated TS SHA-256 `0d961fb9b626a9db9de5827c2f56398a6b88b8a5c9c50b8b1303c2fac23449a1` совпадали с freeze владельца CF-07. Ранее принятый CF-05 jar SHA-256 `7ddc48899ba8557a80271dba4b99f4e24581910862697ac2e1184640cf377535` относится к прежней версии и этот fix не содержит.

[Source manifest](../../target/cf16-admin-field400/source-manifest.json) и [scoped patch](../../target/cf16-admin-field400/task.patch) построены от указанного baseline. Коммит не создан. Независимое review этой дельты и повторный live ADMIN UI на новом jar остаются у координатора/владельца временного стенда; их результаты здесь не заявляются.
