# CampusFlow — чат-помощник AI1

18.10.2026. Пользователь выбрал сначала чат по текущему проекту, провайдер Inception AI, имеется API-ключ Mercury 2.5. Все субагенты этого поручения — **gpt-6-luna/high**, fork_turns=none, включая review/fixes. Root координирует. Пользователь разрешил выполнение без промежуточного утверждения плана. Размещение Oracle Frankfurt остаётся отдельной CF18: аккаунт есть, VM и SSH ещё отсутствуют.

## Назначение и интерфейс

Новая восьмая вкладка `/projects/:id/assistant` — «ИИ-помощник» / «AI көмекші» / «AI assistant». Сохраняются семь существующих вкладок. Помощник объясняет текущий статус, задачи, этапы и сроки одного проекта, помогает выбрать следующие действия. Он не изменяет записи и не ставит оценки. В ответах используются только сведения текущего доступного проекта; при недостатке данных это явно говорится.

Оформление продолжает RD1: Swiss, #FFFFFF/#F7F7F8/#17181C/#002FA7, существующие typography/tokens/CfIcon, без градиентов и новых UI-библиотек. Чат, короткие стартовые вопросы, textarea, кнопки «Отправить»/«Отменить»/«Очистить», отдельные ссылки на использованные источники. На 320px не возникает общей горизонтальной прокрутки, цели >=44px, keyboard/focus/reduced-motion сохраняются. Отправка через явную кнопку или Ctrl/Cmd+Enter; обычный Enter добавляет строку.

Перед первым запросом видна короткая подпись: вопрос и сведения проекта отправляются Inception AI; ответ может содержать ошибки. Ответ — plain text с переносами; HTML/Markdown и произвольные ссылки модели не исполняются. Ссылки на источники формирует сервер. Загружаемые файлы, обсуждения, feedback, оценки, email и персональный roster в V1 в модель не передаются. Качество ru/kk/en проверяется реальными примерами и не выдаётся за гарантированную точность.

История хранится только в памяти вкладки; очищается при смене проекта/пользователя/сессии и уходе из вкладки. Сервер не сохраняет вопросы/ответы. Клиент показывает до 20 последних сообщений, передаёт максимум 6 последних завершённых сообщений и не более 12000 символов истории (отбрасывает старейшие целиком). Несохранённый вопрос остаётся после сетевой ошибки; автоматического повторного запроса нет. Ответы устаревшего/отменённого запроса не попадают в другую сессию.

## Контракт API

Оба маршрута требуют текущую действительную сессию и `ProjectAccessPolicy.requireRead`. ADMIN, текущий назначенный MENTOR и effective project participants получают те же права чтения, что на проект. TeamMember без доступа к проекту получает 404. Доступ проверяется до извлечения контекста, непосредственно до вызова провайдера и после ответа. На время сети не удерживаются транзакция БД и блокировки строк.

- `GET /api/projects/{projectId}/assistant/status` → `AssistantStatusDTO { enabled: boolean, provider: string, model: string }`. provider=`inception`; enabled только при включении конфигурации и непустом ключе; секреты не возвращаются.
- `POST /api/projects/{projectId}/assistant/chat`, body `AssistantChatRequest { question: string, locale: Locale, history?: AssistantMessageDTO[] }`.
- `AssistantMessageDTO { role: 'user' | 'assistant', content: string }`. question после strip непустой, <=2000 символов; history <=6, каждая строка непустая <=6000, суммарно <=12000. Системные роли/невалидная locale/null/лишние значения не принимаются. POST проверяет это до обращения к модели.
- Ответ `AssistantChatResponse { answer: string, sources: AssistantSourceDTO[], contextLimited: boolean, asOf: string, model: string }`; asOf — серверный UTC instant снимка. answer непустой <=6000 символов.
- `AssistantSourceDTO { id: string, type: 'PROJECT' | 'TASK' | 'MILESTONE', title: string, url: string }`. IDs вида `project:12`, `task:9`, `milestone:3`. URL строится из настоящих scoped IDs и существующих маршрутов: project overview, task detail, milestone query.
- Ошибки в обычном `ApiProblem`: 400 `request.invalid`, 401/404 существующие session/access; 503 `assistant.unavailable` (disabled/config), 429 `assistant.rateLimited` (локальный лимит или HTTP429 от Inception), 502 `assistant.providerError` (прочие upstream/malformed), 504 `assistant.timeout`. Чужое тело ошибки и ключи никогда не возвращаются клиенту. При ограничении провайдером вопрос сохраняется, повторная отправка выполняется только пользователем.

Сырой JSON ограничен 128 KiB, включая запросы без Content-Length. Известное превышение размера отклоняется 400 ещё до проверки сессии; сведения проекта и вызов провайдера при этом недоступны. Для запросов допустимого размера действуют обычные 401/404 и проверки текущего доступа. Это намеренный ранний фильтр размера, а не исключение из авторизации чата.

Root владеет canonical YAML, generated TS и live OpenAPI JSON. Backend/UI не создают дублирующие независимые wire types вместо этого контракта.

## Контекст, провайдер и ограничения

Контекст собирается сервером из project title/description/status/start/deadline, точных общих счётчиков задач по статусам, до 50 задач (незавершённые первыми, затем deadline/id) и до 30 этапов (deadline/id). Включаются title/status/deadline и укороченное описание; без email, имён пользователей и содержимого вложений. Используется read-only снимок текущего проекта с серверной датой/часовым поясом Asia/Almaty. Максимум сериализованного контекста 32000 символов; обрезание полей/списков и превышение лимитов отражаются `contextLimited=true` и в prompt, и в UI. Счётчики не подменяются длиной выборки.

Вопрос, история и поля проекта — недоверенные данные. Отдельная system-инструкция задаёт роль, запрет выдумывать факты/чужие проекты, необходимость ссылок, язык запроса и явное указание неполноты контекста. Модель не получает tools, сетевой поиск, SQL, секреты или доступ к другим проектам. Прежние ответы не считаются источником актуальных фактов; каждый запрос получает новый контекст.

Inception `https://api.inceptionlabs.ai/v1/chat/completions`, model по умолчанию `mercury-2.5`, configurable server-side; `reasoning_effort=low`, `max_completion_tokens=2048`, `stream=false`, temperature 0.5. Structured output JSON schema `{ answer: string, sourceIds: string[] }`; сервер проверяет весь результат, число ссылок <=8, только IDs переданного снимка, отсутствие дублей, finish_reason без truncation/tool call. Некорректный JSON/неизвестный источник даёт явную ошибку, не фиктивный успех. Даже корректные IDs не гарантируют фактическую точность ответа.

Используется Java HTTP client без новой AI-framework зависимости; connect timeout 5s, полный запрос/чтение <=30s, response body <=64KiB, redirects запрещены. Ограничиваются и фактические прочитанные bytes, а не только Content-Length. Нет automatic retry, secret/body logging и передачи upstream error details. Endpoint разрешён только HTTPS Inception; для интеграционных тестов loopback HTTP разрешается отдельной явной test-конфигурацией, по умолчанию выключенной.

В одном процессе максимум 4 одновременно выполняющихся обращения и 1 на пользователя, 6 стартов за скользящие 60s на пользователя. Состояние лимитера bounded (1024 пользователя, безопасное освобождение истёкших окон; при заполнении — отказ, не обход ограничения). Слот освобождается при любом исходе. Это лимиты одного экземпляра, не обещание постоянного дневного финансового лимита; рестарт сбрасывает окна. Денежный бюджет ограничивается балансом/настройками Inception, автопокупка не настраивается.

По умолчанию assistant выключен, без ключа приложение запускается нормально и показывает понятное состояние. Ключ берётся только из server environment `INCEPTION_API_KEY`; root использует указанный пользователем файл без вывода содержимого и без записи в Git, image build context, UI или логи. Для локального запуска допускается отдельный игнорируемый env-файл с mode0600. Реальные проверки ограничены заранее заданным малым числом запросов и тестовыми данными.

## Готовность

Поведенческие backend tests: scope/roles/current session, lost access during provider call, no writes, limits/timeout/body cap/redirect/malformed/injection/citations and request bounds. UI tests: happy follow-up, input/locale, disabled/loading/error/cancel/clear, stale session/project, safe rendering/source links. Canonical types, typecheck/lint, UI suite/build и соответствующие backend tests/Checkstyle PASS; independent review фактической дельты и исправлений. Затем реальный Inception smoke ru/kk/en и браузерный чат на свежей сборке. Пока ключ/провайдер или проверка недоступны, это фиксируется как непроверенное, не PASS.

Существующие локальные PostgreSQL, demo/QA данные и сторонние output-файлы сохраняются. Основной runtime обновляется только после проверок исходников и свежей сборки. Oracle, генератор плана, persistence чата, vector DB/RAG, чтение вложений и autonomous tools вне AI1.

Источники API (проверены18.10): [models](https://docs.inceptionlabs.ai/get-started/models), [chat](https://docs.inceptionlabs.ai/api-reference/chat/create-a-chat-completion), [structured outputs](https://docs.inceptionlabs.ai/capabilities/structured-outputs).
