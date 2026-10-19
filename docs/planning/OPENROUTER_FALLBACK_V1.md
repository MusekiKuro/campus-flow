# CampusFlow — резерв OpenRouter (AI2)

19.10.2026, Asia/Almaty. Пользователь поручил добавить OpenRouter на случай недоступности Inception; ключ он добавит в env. Для всех субагентов выбран **gpt-6-sol/high**, fork_turns=none, включая review/fixes. Промежуточные согласования отменены личными правилами автопилота. Это дополнение к [AI1](AI_ASSISTANT_V1.md); ниже перечислены только новые решения.

## Поведение

Inception остаётся первым провайдером. Один пользовательский запрос допускает максимум одну попытку Inception и одну попытку OpenRouter. Если Inception не настроен, но OpenRouter настроен, запрос идёт сразу в OpenRouter. Без ключа OpenRouter сохраняется прежнее поведение AI1. Общий флаг `CAMPUSFLOW_ASSISTANT_ENABLED` по умолчанию false и управляет обоими провайдерами.

После безопасных ошибок Inception `assistant.rateLimited`, `assistant.providerError`, `assistant.timeout` возможен один переход на настроенный OpenRouter. Это включает ошибочный/оборванный ответ и ссылки на отсутствующие в снимке источники. Повторов того же провайдера и циклов нет. Ошибки входных данных, локальный limiter, недействительная сессия/недоступный проект, общий disabled и прерывание текущего серверного потока не вызывают резерв. Если резерв тоже не ответил, клиент получает его обычную безопасную ошибку 429/502/504; raw error body не возвращается.

Проверки текущей сессии и доступа выполняются до контекста, перед каждой внешней попыткой и после каждой успешной попытки до выдачи ответа. При отзыве доступа во время отказавшего Inception OpenRouter не получает данные. Снимок и история одинаковы для обеих попыток; транзакции/блокировки на время сети не удерживаются. Один общий limiter lease охватывает весь запрос и освобождается при любом исходе; резерв не обходит лимит4global/1user/6starts60s.

## Настройки и протокол

- `OPENROUTER_API_KEY` — только серверный ключ, пустой по умолчанию.
- `OPENROUTER_MODEL` — модель резерва, по умолчанию `openrouter/free`. Выбор бесплатного маршрута сохраняет бюджет0; платные модели самостоятельно не выбираются.
- Настройки Spring находятся под `campusflow.assistant`: существующие поля Inception сохраняются; новые `openrouter-api-key`, `openrouter-model`, `openrouter-endpoint`. Endpoint production строго `https://openrouter.ai/api/v1/chat/completions`, без userinfo/query/fragment/нестандартного порта. Тестовый loopback HTTP доступен только через существующий явный `allow-loopback-http=false` по умолчанию.
- OpenRouter: Bearer, `stream=false`, `temperature=0.5`, `max_tokens=2048`, существующая strict JSON schema answer/sourceIds, `provider.require_parameters=true`. Inception сохраняет свои `reasoning_effort=low` и `max_completion_tokens=2048`; неподдерживаемый Inception-only параметр в OpenRouter не отправляется.
- Для каждого внешнего вызова сохраняются connect5s, полный header/body deadline30s, фактический body cap64KiB и запрет redirects/proxies. Максимум два последовательных вызова; только assistant chat Axios получает timeout65000ms, остальные запросы не меняются.
- HTTP429 обрабатывается до чтения error body. В OpenRouter также отклоняется `error` в HTTP200 и error/length/tool-call finish; невалидный JSON, sourceIds и ответ не ослабляются. Секреты, prompt и upstream body не логируются.

## API и интерфейс

Wire shape не меняется. `AssistantStatusDTO.enabled` true при общем enabled и хотя бы одном ключе; `provider/model` описывают первый настроенный маршрут (`inception`/его модель либо `openrouter`/его модель). Это конфигурационный статус, а не проверка доступности сети. `AssistantChatResponse.model` описывает настроенную модель провайдера, который вернул принятый ответ: для free-router это `openrouter/free`, без утверждения конкретной выбранной им модели.

В kk/ru/en до отправки вопроса видна подпись: вопрос и сведения проекта могут передаваться Inception AI или OpenRouter и провайдерам его моделей; ответ может содержать ошибки. Сохраняются ephemeral history, отмена/очистка, отсутствие автоматического повтора браузером, plain-text rendering, scoped server-built links и RD1 layout.

`.env.example`, Compose и README показывают обе новые переменные без настоящих ключей. Root `.env` создаётся как приватная заготовка0600 с пустыми ключами, если файла ещё нет; существующий `.env` не перезаписывается. Пользователь получает точный путь для ключа. Реальный OpenRouter smoke остаётся непроверенным до добавления ключа. По явному запросу пользователя19.10 основной локальный стенд обновляется после source review и свежей synthetic приёмки с сохранением данных и rollback image. Сохранённый AI1 QA остаётся без изменений. Loopback provider fixtures не считаются live-provider проверкой; живой OpenRouter остаётся pending до ключа.

## Приёмка

Уточнение пользователя19.10: «запусти локально». После source review и свежих synthetic API/browser/E2E проверок root обновляет основной локальный стенд новым AI2 image, сохраняет PostgreSQL/Mailpit/4volumes и rollback image. Отсутствие OpenRouter key обозначается как pending live acceptance и не мешает явно запрошенному локальному запуску; успешный живой ответ не заявляется. Прежние helper gates AI1 не ослабляются: для нового разрешённого запуска используются отдельные AI2 source/synthetic/runtime gates. Ключи берутся только из приватных файлов, при пустом новом Inception key разрешено переиспользовать прежний серверный ключ AI1; значение нигде не выводится. Новые endpoints/loopback test flags на основной стенд не переносятся.

Red→green backend tests: primary success не вызывает резерв; primary429/502/504/invalid-source → один OR success; direct OR без ключа Inception; оба ключа отсутствуют/disabled; backup failure не вызывает третью попытку; local429/invalid request/access revoke/interruption не запускают резерв; модель ответа соответствует успешному маршруту. Реальный loopback HTTP проверяет OR body/headers, error200, slow429, redirect, malformed/chunked/oversized/timeout bounds и разделение ключей. Spring integration подтверждает wiring/config binding и прежнюю current-access защиту. UI регрессии проверяют новую disclosure в трёх языках и chat timeout, все существующие assistant/session tests сохраняются. Final assistant backend suite+IT/Checkstyle, full UI/typecheck/lint/build, canonical API/tools и independent actual-diff review обязательны. Fresh image QA и существующие E2E выполняются на изолированных synthetic данных; живой OR без ключа не заявляется.

Источники, проверены19.10: [chat API](https://openrouter.ai/docs/api/api-reference/chat/send-chat-completion-request), [structured outputs](https://openrouter.ai/docs/guides/features/structured-outputs), [errors](https://openrouter.ai/docs/api_reference/errors-and-debugging), [free router](https://openrouter.ai/openrouter/free).
