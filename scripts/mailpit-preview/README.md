# Local Mailpit preview adapter

The adapter periodically reads the unchanged fake gateway at `GET /__fixture/inbox` and sends each accepted envelope to Mailpit's HTTP API at `/api/v1/send`. It preserves the recipient, Unicode subject, text and HTML. It does not change application delivery records or the fake gateway's acknowledgement and idempotency behavior.

Successful preview identities are stored in a versioned JSON ledger under the `mail-preview-data` named volume. Each identity is a SHA-256 digest of the fake gateway tuple `idempotencyKey`, `acceptedAt`, and `messageId`. The tuple matters because the fake gateway's in-memory `fake-mail-N` counter restarts from one. Repeated polling and ordinary adapter restarts therefore skip an already recorded acceptance without suppressing a later acceptance that reuses a message ID.

Mailpit requests have a timeout and retry a bounded number of times for network failures, HTTP 408/429, and server errors. A non-successful response is not added to the ledger, so the next poll can retry it. The adapter logs only message counts and aggregate failure state; it omits recipients, subjects, bodies, and request/response details.

This is an auxiliary local preview. Mailpit may accept a request while the adapter loses the response or crashes before writing its ledger. The next poll can then create a duplicate preview. A successful Mailpit preview does not mean the application recorded provider delivery, and a restarted memory-only fake gateway does not demonstrate provider durability. The local stack does not configure SMTP forwarding or an external mail provider.

Run the adapter's focused checks with `node --test scripts/mailpit-preview/preview.test.mjs`. It uses only Node built-ins and temporary directories; it does not start Docker or Mailpit.
