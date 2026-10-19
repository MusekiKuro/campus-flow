# Oracle VM deployment — 19.10.2026

## Результат

На пользовательской Oracle Ubuntu 24.04 ARM64 VM установлен Docker 29.1.3, Compose 2.40.3 и Caddy 2.6.2. Из AI2 source snapshot с UI-правкой, удаляющей подсказки со стандартными паролями, успешно собран ARM64 image `sha256:9c5de4ba8d4f89c58fe5d1b5444ffad4fd3f0a31fa80026187ca1e36bd1dc008`. Отдельный Compose-стек `campusflow-oracle` держит app и PostgreSQL healthy, readiness `200/UP`. Приложение слушает `127.0.0.1:8080`; PostgreSQL не имеет host port. Локальный demo runtime на `127.0.0.1:42583` по-прежнему отвечает `200`.

Root-only `/etc/campusflow/runtime.env` (`0600`) на VM содержит уникальные DB/JWT secrets и server-side Inception/OpenRouter keys. `prod` работает без `secret-samples`; фактический Spring boot подтверждает, что JWT env распознан. Email delivery выключена: реального SMTP нет, local fake gateway/Mailpit на VM отсутствуют.

На свежей БД заменён пароль `admin`, тестовый `user` деактивирован и его пароль заменён. Проверка как через SSH tunnel, так и через публичный HTTPS: старые `admin/admin` и `user/user` получают `401`, новый admin входит `200`, `/api/account` отвечает `200`. Новый пароль хранится только в локальном защищённом `target/hosting/2026-10-19/oracle-v1/admin-credential.json` (`0600`), не в этом отчёте и не в Git.

Создан локальный protected PostgreSQL custom dump (`initial-db.dump`, `0600`); `pg_restore --exit-on-error` в отдельную временную БД прошёл, проверены admin active 1, demo user inactive 1 и 9 Liquibase changes. Временная БД удалена. Регулярный off-host backup пользовательских данных ещё не настроен.

Штатный перезапуск только `app` прошёл: контейнер вновь стал `healthy`, в постоянной БД сохранились `admin` active и demo `user` inactive.

## Публичный адрес и AI

После открытия пользователем OCI ingress 80/443 Caddy получил доверенный Let's Encrypt сертификат (issuer YE1, срок до 17.01.2027). [Публичный сайт](https://campusflow.92-5-84-114.sslip.io/) отвечает `200`, HTTP перенаправляется на HTTPS (`308`), TLS verification `0`, публичный readiness `200/UP`. Главная страница просмотрена в браузере; парольные demo-подсказки не показаны. Host iptables пропускает 22/80/443 и сохранён через netfilter-persistent; `8080` и `5432` не публикуются. Caddy активен.

На отдельной QA-БД с тем же ARM64 image создан только синтетический проект. Inception вернул `200` (`mercury-2.5`), ответ имел источник проекта. После изолированного переключения QA app на прямой OpenRouter первый chat вернул `502 assistant.providerError`; ключ отдельно подтвердился действительным и с доступным лимитом, прямой структурированный запрос к OpenRouter с VM вернул `200`, второй chat через приложение вернул `200` (`openrouter/free`, один источник). Причина первого `502` по безопасным логам не установлена; бесплатный провайдер не гарантирует каждый ответ. Локальная AI2-приёмка раньше подтвердила именно путь Inception429→OpenRouter200. QA containers/volumes и QA env полностью удалены; production app/DB/Caddy остались healthy. Обезличенные результаты в защищённом `target/hosting/2026-10-19/oracle-v1/qa/`.

Срез CF18-VM поставлен. Полная CF-18 требует отдельно реальной почты и решения по внешнему хранению/регулярным backup.

## Проверки исходников

- Независимое source/config review gpt-6-luna/high: изначальные blockers sample JWT и seed credentials устранены; в итоговом diff подтверждённых блокирующих замечаний нет. Возможное имя JWT env было отдельно проверено реальным boot.
- UI: 6 focused tests, TypeScript и ESLint PASS. Публичные home/register больше не раскрывают demo-пароли; переводы kk/ru/en проверены.
- На VM: `docker compose config --quiet` и `caddy validate` PASS; ARM64 build PASS; app+PG health PASS; seed login/restore checks PASS. Публичные HTTPS/авторизация и изолированные Inception/OpenRouter smoke проверены. Branch source commit до итогового обновления отчёта: `46b8715`.
