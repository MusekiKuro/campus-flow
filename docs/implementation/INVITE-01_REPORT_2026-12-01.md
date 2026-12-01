# INVITE-01: регистрация только по приглашению (отчёт, 01.12.2026)

## Что сделано

Публичная регистрация теперь требует одноразовый токен приглашения, выданный ADMIN. Существующие пользователи и вход не изменены.

### Бэкенд
- Liquibase `20261201000100_invitations.xml` (+include в `master.xml`): таблица `cf_invitation` (email в lower-case, role, preferred_locale, `token_hash` char(64) UNIQUE — только SHA-256, статус PENDING/ACCEPTED/REVOKED/EXPIRED, expires_at, created_by/accepted_user, accepted_at, revoked_at, version, created_at). Частичный уникальный индекс: не более одного PENDING-приглашения на email. CHECK-ограничения на роль/локаль/статус/формат хэша и согласованность accepted/revoked.
- `InvitationTokens`: 32 байта `SecureRandom`, base64url без padding (43 символа), SHA-256 hex, нормализация email. Токен в БД и логи не попадает (`toString` у DTO/запроса скрывает токен).
- `InvitationService` (JdbcTemplate, как остальной account-слой): создание (отклоняет уже зарегистрированный email и активный дубликат; просроченный PENDING того же email переводится в EXPIRED), пакет до 200 адресов с причиной по каждой строке (`invitation.emailInvalid`, `invitation.duplicateInBatch`, `invitation.duplicate`, `invitation.alreadyRegistered`; каждая строка в своей транзакции), список с фильтром статуса и пагинацией (EXPIRED вычисляется по `expires_at`), отзыв, переотправка (новый токен, старый перестаёт действовать, срок продлевается). TTL по умолчанию 7 суток (`campusflow.registration.invitation-ttl-days`).
- Атомарное принятие: `SELECT ... FOR UPDATE` по `token_hash` внутри транзакции регистрации, затем `UPDATE ... WHERE status='PENDING'`. Параллельная вторая регистрация ждёт блокировку и получает 403. Если создание пользователя падает, транзакция откатывается и приглашение остаётся PENDING.
- `POST /api/auth/register`: без валидного токена `403 registration.inviteRequired`; email и роль берутся из приглашения (email из запроса игнорируется). `PasswordPolicy` сохранена. При `campusflow.registration.invite-required=false` (только для тестовых конфигураций/осознанного открытия) без токена работает прежнее поведение (STUDENT, email из запроса).
- Публичная проверка: `GET /api/auth/invitation` с заголовком `X-Invitation-Token` (токен намеренно не в URL, чтобы не попадал в access-логи). Успех: email, роль, локаль. Любая причина отказа: единый `404 invitation.invalid`.
- `AuthRateLimitFilter`/`AuthRateLimiter`: проверка токена учитывается отдельным бюджетом `campusflow.auth.rate-limit.invitation-check` (по умолчанию 30/час на IP, окно как у регистрации), регистрация остаётся в прежнем бюджете `registration` (5/час).
- ADMIN API (`@PreAuthorize ROLE_ADMIN`): `POST /api/admin/invitations`, `POST /api/admin/invitations/batch`, `GET /api/admin/invitations?status&page&size`, `POST /{id}/revoke`, `POST /{id}/resend`. Ссылка (`inviteUrl`) возвращается только при создании/переотправке (`Cache-Control: no-store`); в списке её нет. Базовый URL: `campusflow.registration.public-url` или `jhipster.mail.base-url` (в Oracle-compose это `CAMPUSFLOW_PUBLIC_URL`), ссылка вида `<url>/register?invite=<token>`.
- `SecurityConfiguration`: `permitAll` для `GET /api/auth/invitation`.

### Письмо с приглашением: принятое решение
Существующий outbox/delivery worker хранит собранное тело письма (`email_message_json`) в БД открытым текстом, поэтому токен оказался бы в БД, а `token_hash` потерял бы смысл. Поэтому `InvitationEmailSender` (пакет `notification`) отправляет письмо напрямую через существующий `EmailGateway` (Resend-адаптер/local-fake) сразу после создания, вне outbox: тело нигде не сохраняется, токен и адрес не логируются, идемпотентный ключ `invite:<id>:<version>`. Шаблоны kk/ru/en: `templates/mail/campusflow/invitation_{kk,ru,en}.properties`. Отправка выполняется только при `campusflow.notifications.email.enabled=true`; результат попадает в ответ как `emailSent`. Автоповторов нет: при `emailSent=false` админ копирует ссылку вручную или нажимает «Отправить заново». Копирование ссылки вручную работает всегда.

### UI
- `/admin/invitations` (ADMIN, пункт меню «Приглашения»): форма одного приглашения, массовая вставка (по одному email в строке, также `,`/`;`), таблица со статусами и пагинацией, фильтр статуса, отзыв, переотправка, одноразовая панель со ссылкой и кнопкой копирования, причины отклонения по строкам пакета.
- `register.tsx` (маршруты `/register` и `/account/register`): читает `?invite=`, сразу убирает параметр из адресной строки (replace), проверяет токен; email показывается только для чтения; без токена или с недействительным токеном — понятное сообщение и ссылка на вход. Поле email из формы убрано, в запрос уходит `inviteToken`.
- Страница входа: ссылка «Создать аккаунт» заменена подсказкой «Регистрация только по приглашению. Обратитесь к администратору.»; с лендинга ссылка убрана. Все строки kk/ru/en (`i18n/*/campusflow.json`).
- OpenAPI (`docs/api/campusflow.openapi.yaml`) и generated types (`shared/api/campusflow.ts`) обновлены; `npm run api:check` проходит.

## Файлы

Новые: `account/Invitation{Tokens,Dtos,Service,Resource,PublicResource}.java`, `notification/InvitationEmailSender.java`, `changelog/20261201000100_invitations.xml`, `templates/mail/campusflow/invitation_{kk,ru,en}.properties`, `admin/invitations.tsx`, `admin/invitation-api.ts`, `admin/invitations.spec.tsx`, `InvitationTokensTest.java`, `InvitationRegistrationIT.java`, этот отчёт.

Изменены: `AccountDtos.java` (RegisterRequest: `inviteToken`, email необязателен), `UserAdministrationService.java`, `AuthRateLimiter.java`, `AuthRateLimitFilter.java`, `SecurityConfiguration.java`, `application.yml` (main: `campusflow.registration.*`), `src/test/resources/config/application.yml`, `TechnicalStructureTest.java`, UI (`register.tsx`, `login.tsx`, `overview.tsx`, `app-shell.tsx`, `api-client.ts`, `routes.tsx`), тесты UI (`account-forms.spec.tsx`, `overview.spec.tsx`), Playwright (`support/campusflow.ts`, `e2e/campusflow/locale-and-errors.pw.ts`).

## Адаптация существующих тестов
- `src/test/resources/config/application.yml`: `campusflow.registration.invite-required: false` — унаследованные IT (`SessionIT`, `AccountAdministrationIT` и др.) регистрируют пользователей по открытому endpoint и проверяют его валидацию. В prod/dev по умолчанию `true`. `InvitationRegistrationIT` явно включает защиту (`@TestPropertySource`).
- `TechnicalStructureTest`: слой Account добавлен в список слоёв, которым разрешён доступ к Notification (`InvitationResource` -> `InvitationEmailSender`).
- Playwright: студенты фикстур и тест регистрации/профиля теперь создаются через приглашение (admin API -> ссылка -> регистрация по токену).
- UI-тесты регистрации переведены на рендер с `?invite=` и мок `invitationApi.preview`.

## Проверки
- `./mvnw ... -DskipTests test-compile`: BUILD SUCCESS.
- `-Dtest='InvitationTokensTest,AuthRateLimiterTest,AuthRateLimitFilterTest,TechnicalStructureTest'`: все PASS (6+3+6+1).
- `./mvnw -ntp checkstyle:check`: BUILD SUCCESS.
- `npm run api:generate` + `npm run api:check`: PASS.
- `npm run typecheck`: PASS.
- `npx vitest run` по `campusflow/account`, `shell`, `__tests__`, `admin`, `tasks`, `home`: 567 тестов, все PASS (одно падение `tasks.spec` «requires a reason before returning a task for rework» было нестабильным и не воспроизвелось при повторном прогоне).
- `npx eslint` и `npx prettier --check` по изменённым файлам: чисто.

## Не проверено
- `InvitationRegistrationIT` (403 без токена, успех по токену, повтор, отзыв, просрочка, переотправка, пакет, доступ только ADMIN, гонка 6 потоков) и все существующие `*IT` написаны/адаптированы, компилируются, но не запускались: нет Docker/Testcontainers. Нужен прогон координатором, особенно `SessionIT`, `AccountAdministrationIT`, `AuthRateLimit*IT`, `InvitationRegistrationIT`.
- Реальная отправка письма (Resend/local-fake) не проверялась; покрыт только путь «отправка отключена -> `emailSent=false`».
- Playwright e2e не запускался.

## Замечания и риски конфликтов
- Общие файлы: `routes.tsx`, `app-shell.tsx`, `i18n/{en,ru,kk}/campusflow.json` (ключи добавлены в конец объекта), `docs/api/campusflow.openapi.yaml` + `shared/api/campusflow.ts`, `master.xml`, `SecurityConfiguration.java`, `TechnicalStructureTest.java`, `application.yml` (main и test).
- Устаревшие JHipster-страницы (`modules/account/register`, `home.tsx`, `login-modal.tsx`, меню аккаунта) в маршрутах CampusFlow не используются и не менялись.
- Токен остаётся в ссылке из письма/буфера обмена: страница убирает его из адресной строки после чтения, на сервере хранится только хэш.
- Деплой: на Oracle VM после выкладки открытая регистрация закрывается; первого ADMIN создаёт существующий админ. Перед закрытием регистрации стоит создать приглашения для демо-аккаунтов.
