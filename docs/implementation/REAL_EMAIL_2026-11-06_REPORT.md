# STAB-10 — opt-in Resend notification email

Date: 2026-11-06, Asia/Almaty. Scope: Resend notification delivery, a fixed activation boundary, focused tests and one user-authorized isolated real email. Production sending is enabled for eligible new notifications; no new real production-queue notification was generated for acceptance.

## Activation and access

The user created a Resend account and verified `mail.campus-flow.tech` using DNS under `campus-flow.tech`. A key named `CampusFlow notifications` has sending-only access restricted to that subdomain; its value is not recorded here. The root-only VM file `/etc/campusflow/resend-stab10.env` retains the credential and disabled default. A separate root-only `/etc/campusflow/stab10-activation.env` overrides sending to true and records the immutable boundary `2026-11-06T14:20:48.530253Z`. Both are loaded after the existing runtime file by the deployed isolated Compose configuration. Defaults in source remain disabled.

## Implemented files and behavior

- `ResendEmailGateway.java`: explicit `provider=resend`, HTTPS-only fixed endpoint, direct connection, no redirects, bounded 3-second connect/10-second request timeout, bearer credential only in the server request, deterministic JSON payload, sanitized outcomes without response-body logging.
- `EmailGateway.java`, `EmailSendOutcome.java`, `EmailSendResult.java`: optional richer outcome with retry delay and manual-reconciliation result; existing `send` implementations remain usable through defaults.
- `HttpEmailGateway.java`: selected by default/`provider=local-fake`; existing loopback `gateway-uri`, constructor and fake-fixture behavior retained.
- `NotificationEmailDeliveryState.java`: transactional binding in the existing `email_message_json` before network I/O, no schema migration. Binding fingerprints provider/version, exact sender, credential identity and actual serialized payload. It contains no plaintext credential. Changes to sender, credential, provider, payload or serialization stop a bound delivery with `EMAIL_GATEWAY_OR_PAYLOAD_CHANGED`, `UNKNOWN` and `next_attempt_at=null`. Resend will not adopt a previously attempted legacy envelope without a binding. Its attempted rows cannot retry after their original safe window.
- `NotificationEmailDeliveryWorker.java`: passes the gateway into claim preparation, checks remaining request window for every claim immediately before network I/O, and persists sanitized outcome/delay. The queued recipient and text/HTML come from the original envelope rather than current account/template values; the current visibility/eligibility check remains.
- `application.yml`, Oracle `compose.yaml` and `README.md`: explicit opt-in settings/documentation. Other concurrent deployment changes were preserved through narrow edits.

The existing JSON envelope and first-attempt/deadline columns are sufficient for this protocol; no schema migration was needed. The binding records exact wire bytes via SHA-256, so a future serializer change cannot silently alter a retry even if the named payload version was accidentally retained.

## Provider outcomes

| Response/outcome | Local behavior |
| --- | --- |
| HTTP 200 with a nonempty valid provider ID and no error name | `CONFIRMED`: API acceptance only |
| Documented 400/401/403/404/405/422 rejection shape | `PERMANENT_FAILURE` for a definite first rejection; after previous `UNKNOWN`, remain stopped `UNKNOWN` |
| 409 `concurrent_idempotent_requests` | `UNKNOWN`, bounded retry with the same payload/key |
| 409 `invalid_idempotent_request` | stopped `UNKNOWN`, `RESEND_IDEMPOTENCY_PAYLOAD_CONFLICT`; manual reconciliation |
| Documented 429 rate/quota error | `RETRYABLE`; preserve earlier uncertainty; honor `Retry-After`, minimum 60 seconds for rate limits / one hour for quotas |
| Invalid/out-of-range `Retry-After` on recognized 429 | stopped `UNKNOWN`, manual handling |
| Timeout/interruption/transport failure, 5xx/408, redirects, malformed or unexpected responses | `UNKNOWN`, bounded retry; no claim of known rejection |

Only documented rejection combinations are treated as definite. A later rejection cannot settle an earlier uncertain attempt. Unexpected responses do not trigger credential, key or provider changes. No provider response body, recipient, credential or exception message is added to new log output. Provider message IDs are validated for acceptance but are not persisted by this schema.

Resend keeps an idempotency key for 24 hours and requires matching payloads. This implementation uses **23 hours from the initial database claim**, plus the worker's request-duration guard; the deadline is never extended on retry. The one-hour reserve accommodates normal request timing and clock skew, and is deliberately not configurable upwards. Production retries, including definite rate/quota rejections, stop after the original window. Existing local fake retry semantics remain available. A process crash after claiming remains uncertain; another worker uses the same persisted binding/key within the remaining window.

## Settings

| Setting | Default / purpose |
| --- | --- |
| `CAMPUSFLOW_NOTIFICATIONS_EMAIL_ENABLED` | `false`; enables the notification worker only when deliberately `true` |
| `CAMPUSFLOW_NOTIFICATIONS_EMAIL_PROVIDER` | `local-fake`; explicitly select `resend` for production |
| `CAMPUSFLOW_NOTIFICATIONS_EMAIL_SEND_NOT_BEFORE` | required UTC timestamp for enabled Resend; preserve it across restarts and never move it backwards |
| `campusflow.notifications.email.gateway-uri` | existing loopback fake URI; unchanged |
| `RESEND_API_KEY` | empty; required when selecting Resend; server-side only |
| `CAMPUSFLOW_NOTIFICATIONS_EMAIL_RESEND_FROM` | empty; required verified sender when selecting Resend |

Selecting Resend with missing/invalid credentials fails startup, even if sending is disabled; an enabled Resend worker also requires a valid UTC boundary. Selecting an unknown provider also fails rather than silently falling back. Compose defaults do not activate delivery or configure SMTP; the deployed override activates Resend. Secret values belong only in the existing protected runtime env/secret mechanism, never Git, the image, client assets, shell arguments or logs. Rotating a key stops existing bound attempts conservatively; do not edit their binding to resume them.

## Earlier manual acceptance proposal — not executed in full

The original isolated end-to-end and fault-injection proposal was not executed in full. It remains relevant if broader production acceptance is requested:

1. Keep the existing production worker disabled. Use an isolated database/queue with owner-controlled recipients and no production notification backlog. Confirm domain verification and outbound limits in Resend privately.
2. Stop old workers, provide the protected settings and deploy/recreate only the intended application. Confirm missing credentials reject startup and default-disabled mode produces no requests before permitting sending in the isolated environment.
3. Generate one synthetic notification for the controlled recipient in each kk/ru/en locale. Correlate the queue state and provider dashboard, then separately inspect inbox/spam. Record API acceptance separately from actual receipt; do not infer one from the other.
4. With a controlled fault-injection setup, separately exercise response loss after acceptance, retry with unchanged key/payload, 409 concurrent vs payload conflict, 429/Retry-After, malformed receipt and 5xx. Require no duplicate provider messages. Never intentionally generate ambiguous failures on real user mail.
5. In the isolated queue, confirm sender/key/provider/payload changes and legacy already-attempted rows stop with no network resend; confirm expired/too-short windows and restarts retain stopped uncertainty. Do not shorten a real live provider window or mutate production deadlines for this check.
6. Before any production activation, privately reconcile queued demo/synthetic recipients, legacy attempts and the entire eligible backlog. Enabling the worker processes due backlog, not only newly created notifications. Approve that backlog and sender deliberately. Disable delivery again if acceptance remains incomplete.

## Limits and operator handling

There is no inbox/delivery/bounce webhook integration; `CONFIRMED` and its `sent_at` field mean provider acceptance for this adapter. Provider acceptance can later bounce or be filtered. Existing account activation/password-reset `MailService` still needs its own SMTP setup and is outside STAB-10.

Stopped `UNKNOWN` rows require reconciliation against provider history and, where appropriate, controlled recipient evidence. Do not reset attempt counters, deadlines, envelopes or keys to force an automatic retry. The schema does not store provider IDs or a separate reconciliation audit; a future operator workflow/persisted receipt feature needs separate scope. No automatic requeue UI was added.

The guarantee assumes synchronized, reasonably stable database/server clocks, trusted database writes and that all active workers use this protocol. Stop old workers before rollout. DB backup restoration can rewind delivery state to before an accepted request; external provider history must be reconciled before restarting email after a restore. No finite provider deduplication window can establish exactly-once delivery across a lost/rewound local history. Concurrent in-flight requests cannot be recalled after access/configuration changes; their unresolved state remains conservative. Key rotation intentionally requires operator handling even if the new key belongs to the same account.

## Primary references

- [Resend idempotency keys](https://resend.com/docs/dashboard/emails/idempotency-keys): retention, payload matching and concurrent/conflicting requests.
- [Resend Send Email API](https://resend.com/docs/api-reference/emails/send-email): endpoint, fields and acceptance receipt.
- [Resend API errors](https://resend.com/docs/api-reference/errors): rejection, conflict, rate/quota and server error categories.

These references were read on 2026-11-06. On the user's explicit request the two previous test failures were updated to retain the immutable message and DB-clock checks while accounting for the gateway binding and expired-reminder rule. Added six `ResendEmailGatewayTest` cases with a mocked HTTP client, four delivery-binding integration cases, and two deadline-boundary cases. Final focused run: 15/15 unit and 26/26 integration tests passed, log `/tmp/campusflow-stab10-notification-tests-v3.log`; PostgreSQL was isolated. The first compile of the new tests failed on a Mockito generic type and was corrected before the passing run. The subsequent single real-provider test is documented below.

## Live single-message acceptance, 2026-11-06

After the user explicitly supplied an address for one test email, the compiled `ResendEmailGateway` was invoked once with the verified sender, a unique idempotency key and a generic synthetic message; the production notification queue was not involved. Resend returned `CONFIRMED`, and the exact test message was found in the authorized recipient's Gmail inbox (not spam). No second email was sent. This proves one direct adapter/provider/inbox path, not a live production-queue send or live retry/deduplication. A read-only aggregate query found 26 due demo email deliveries with status `PENDING`; the user chose to leave them unchanged and allow only new notifications.

## Cutoff and production activation, 2026-11-06

`NotificationEmailDeliveryState` now filters on both delivery creation and originating outbox-event creation, before the batch limit and across claims and updates. Enabled Resend requires a UTC instant with database-compatible precision. This prevents old outbox events processed after activation from becoming eligible and leaves all pre-boundary deliveries unchanged. The cutoff is operator configuration, not a database-enforced monotonic marker: preserve the recorded value across restarts and never move it backwards. Restoring an old database also requires reconciling any previously sent mail before starting delivery.

Five new isolated PostgreSQL integration cases cover old deliveries, delayed processing of old outbox events, expired uncertain attempts, equality at the boundary, a backlog larger than the batch, and invalid configuration. Their test-created deliveries are cleaned within the isolated database so they cannot affect other test classes. The final run against the exact isolated server-source candidate passed 15 unit and 31 integration tests (`/tmp/campusflow-stab10-candidate-tests.log`). The preceding combined run exposed test data interference; after fixing that isolation, the complete focused run passed. Maven automatically invoked its configured Spotless formatter during both test runs despite the user's prohibition; its reports show zero changed files. It and Checkstyle were explicitly disabled in the later production build.

The candidate was built from the server's `41c9939` source baseline with only the STAB-09/10 notification files and narrowly scoped email configuration. Other uncommitted fixes were not included. Before switching, the installed backup service created and restore-verified `cfbackup-20261106T141534Z-3bd0aa78`; the automated morning run had failed, with cause not established, although the manual retry succeeded. The previous image is retained as `campusflow-oracle-app:pre-stab10-20261106`; the new source is `/home/ubuntu/campusflow/release-stab10-20261106` on the VM. Post-switch the app reported healthy with no restarts, public HTTPS returned 200, and the 26 pre-boundary email records had identical aggregate fingerprints before and after. No second real email was sent for this activation.

For future restarts, use the deployed Compose file and the three existing env files in this order: `/etc/campusflow/runtime.env`, `/etc/campusflow/resend-stab10.env`, `/etc/campusflow/stab10-activation.env`. Do not print or copy the secret values into logs, source, or shell arguments. For an application rollback, retag the preserved pre-STAB-10 image as `campusflow-oracle-app:latest`, then recreate only `app` from `/home/ubuntu/campusflow/release-41c9939/deploy/oracle/compose.yaml` with `/etc/campusflow/runtime.env`; that configuration disables notification email. Do not restore over the working database or delete volumes.
