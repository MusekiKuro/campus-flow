# Oracle VM deployment — 19.10.2026

## Результат на текущий момент

На пользовательской Oracle Ubuntu 24.04 ARM64 VM установлен Docker 29.1.3, Compose 2.40.3 и Caddy 2.6.2. Из AI2 source snapshot с UI-правкой, удаляющей подсказки со стандартными паролями, успешно собран ARM64 image. Отдельный Compose-стек `campusflow-oracle` держит app и PostgreSQL healthy, readiness `200/UP`. Приложение слушает `127.0.0.1:8080`; PostgreSQL не имеет host port. Локальный demo runtime на `127.0.0.1:42583` по-прежнему отвечает `200`.

Root-only `/etc/campusflow/runtime.env` (`0600`) на VM содержит уникальные DB/JWT secrets и server-side Inception/OpenRouter keys. `prod` работает без `secret-samples`; фактический Spring boot подтверждает, что JWT env распознан. Email delivery выключена: реального SMTP нет, local fake gateway/Mailpit на VM отсутствуют. TLS-соединения VM к обоим AI provider host проходят без передачи ключей; реальный model call с VM ещё не выполнялся.

На свежей БД заменён пароль `admin`, тестовый `user` деактивирован и его пароль заменён. Проверка через SSH tunnel: старые `admin/admin` и `user/user` получают `401`, новый admin входит `200`, `/api/account` отвечает `200`. Новый пароль хранится только в локальном защищённом `target/hosting/2026-10-19/oracle-v1/admin-credential.json` (`0600`), не в этом отчёте и не в Git.

Создан локальный protected PostgreSQL custom dump (`initial-db.dump`, `0600`); `pg_restore --exit-on-error` в отдельную временную БД прошёл, проверены admin active 1, demo user inactive 1 и 9 Liquibase changes. Временная БД удалена. Регулярный off-host backup пользовательских данных ещё не настроен.

## Блокер публичного адреса

На VM Caddy config валиден, host iptables пропускает 22/80/443 и правило сохранено через netfilter-persistent. Извне `http://campusflow.92-5-84-114.sslip.io` и `https://...` всё ещё дают connect timeout. Let's Encrypt HTTP-01 подтвердил timeout к публичному `92.5.84.114:80`, следовательно нужно открыть ingress TCP 80 и 443 от `0.0.0.0/0` в Oracle Cloud Security List/NSG этой VM. Пользователю отправлен точный запрос; Caddy остановлен до применения правил, чтобы не повторять неуспешный ACME challenge. `8080` и `5432` публично открывать нельзя.

После применения правил: запустить Caddy, проверить сертификат без `-k`, HTTP→HTTPS, публичную страницу/ready/login и затем безопасный synthetic AI smoke. Только после этих проверок CF18-VM может быть `done`. Полная CF-18 требует отдельно реальной почты и решения по внешнему хранению/регулярным backup.

## Проверки исходников

- Независимое source/config review gpt-6-luna/high: изначальные blockers sample JWT и seed credentials устранены; в итоговом diff подтверждённых блокирующих замечаний нет. Возможное имя JWT env было отдельно проверено реальным boot.
- UI: 6 focused tests, TypeScript и ESLint PASS. Публичные home/register больше не раскрывают demo-пароли; переводы kk/ru/en проверены.
- На VM: `docker compose config --quiet` и `caddy validate` PASS; ARM64 build PASS; app+PG health PASS; seed login/restore checks PASS. Публичный TLS пока **не проверен**, так как OCI ingress блокирует соединения.
