# Local fake mail gateway

This fixture is an in-memory HTTP sink for local notification integration tests. It has no SMTP or provider client and makes no outbound delivery. It is intended to let the CF12 email adapter exercise request/response and retry behavior; it does not prove a real provider's idempotency, retention window, delivery, or failure semantics.

## Run and stop

Requires the repository's Node.js runtime; it adds no npm dependencies.

```sh
node scripts/notification-mail-fixture/server.mjs
```

The listener is hard-bound to `127.0.0.1` (default port `8787`). A different local port can be selected with `MAIL_FIXTURE_PORT=8788`. Stop it with `Ctrl-C`. All inbox and idempotency state is held in memory and is cleared when the process stops or `/__fixture/reset` is called. The default idempotency window is 30 minutes; the status response reports its exact duration.

## Machine-readable request

`POST /v1/emails` accepts `Content-Type: application/json` and an `Idempotency-Key` header. The JSON body is exactly this shape; all fields are strings and locale is `kk`, `ru`, or `en`:

```json
{
  "to": "student@example.invalid",
  "subject": "CampusFlow test (kk)",
  "text": "Test message in kk.",
  "html": "<p>Test message in kk.</p>",
  "locale": "kk"
}
```

Use only `.invalid` recipient addresses in fixture records. The accepted response is `202`:

```json
{
  "outcome": "CONFIRMED",
  "httpStatus": 202,
  "idempotencyKey": "event:42:student:EMAIL",
  "messageId": "fake-mail-1",
  "acceptedAt": "2026-10-14T12:00:00.000Z",
  "deduplicated": false
}
```

Repeating the same key and identical payload inside the window returns `200`, the same message id, and `deduplicated: true`. A different payload under the same active key returns `409` with `{ "outcome": "CONFLICT", "httpStatus": 409, "code": "IDEMPOTENCY_KEY_REUSED", "message": "…" }`. A repeat at or after the reported window boundary is a new fake acceptance. Inbox entries are `{ "idempotencyKey": "…", "messageId": "…", "acceptedAt": "…", "email": { "to": "…", "subject": "…", "text": "…", "html": "…", "locale": "kk" } }`.

The fake `accepted-but-lost` mode records the message, then closes the HTTP connection without a response; retry the same key to retrieve the existing receipt. This models one accepted-but-unknown exchange only. `retryable` replies `503` with `{ "outcome": "RETRYABLE", "httpStatus": 503, "code": "FAKE_RETRYABLE_FAILURE", "message": "…" }`; `permanent` replies `422` with `{ "outcome": "PERMANENT_FAILURE", "httpStatus": 422, "code": "FAKE_PERMANENT_FAILURE", "message": "…" }`. These failures do not reserve an idempotency key. They are fixture scenarios, not claims about how any real gateway behaves.

## Inspect and control the fake sink

```sh
curl -s http://127.0.0.1:8787/__fixture/status
curl -s http://127.0.0.1:8787/__fixture/inbox
curl -s -X POST http://127.0.0.1:8787/__fixture/next-mode \
  -H 'Content-Type: application/json' -d '{"mode":"accepted-but-lost"}'
curl -s -X POST http://127.0.0.1:8787/__fixture/reset
```

Available modes are `normal`, `accepted-but-lost`, `retryable`, and `permanent`; a selected mode applies to the next _new_ idempotency key and is not consumed by a duplicate retry. Status includes `outboundDelivery: false` and `persistence: "memory-only"`; inbox records contain the key, fake message id, acceptance time, and email envelope. No credentials or secrets belong in fixture requests or records.

## Unit checks

Run the in-memory state tests without starting the HTTP listener:

```sh
node scripts/notification-mail-fixture/test/gateway.test.mjs
```
