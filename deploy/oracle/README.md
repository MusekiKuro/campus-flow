# Oracle Ubuntu 24 ARM64 deployment

This standalone Compose stack builds the `app` target from the repository `Dockerfile`. It runs the application and PostgreSQL only. PostgreSQL has no published host port; the application binds to `127.0.0.1:8080` for the host Caddy service. Database and attachment data use named persistent volumes. Notification email delivery stays disabled by default; the optional Resend HTTPS adapter requires deliberate setup described below. The fake notification gateway and Mailpit are not part of this stack.

## Required environment

Create `/etc/campusflow/runtime.env` on the VM, owned by `root:root` with mode `0600`. Keep it out of Git, image build contexts, shell history, and logs. The Compose file refuses to render unless each required value is set. Run Compose with `sudo` so it can read this root-only file.

- `POSTGRES_PASSWORD`: unique, randomly generated database password; do not reuse it elsewhere.
- `JWT_BASE64_SECRET`: unique base64 encoding of at least 64 random bytes. Changing it invalidates all existing JWTs.
- `CAMPUSFLOW_PUBLIC_URL`: `https://campusflow.92-5-84-114.sslip.io` (used to construct links in mail templates if delivery is enabled later).
- `INCEPTION_API_KEY`: server-side primary provider key.
- `OPENROUTER_API_KEY`: server-side fallback provider key.

Optional values are `POSTGRES_DB` (default `campusflow`), `POSTGRES_USER` (default `campusflow`), `CAMPUSFLOW_ASSISTANT_MODEL` (default `mercury-2.5`), and `OPENROUTER_MODEL` (default `openrouter/free`). The app is configured with Inception primary and OpenRouter fallback. Provider keys are passed only to the server container and must never be exposed in client configuration or logs.

The authentication limiter permits 10 login requests per client IP per 10 minutes and 5 registrations per IP per hour, including malformed requests. HTTP 429 includes `Retry-After`. Each process keeps its own bounded counters; a restart clears them, and users behind a shared IP share the quota. This is not a distributed or account-wide brute-force defense.

This Compose setup enables `CAMPUSFLOW_AUTH_RATE_LIMIT_TRUSTED_PROXY=true`, and its Caddyfile **overwrites** `X-CampusFlow-Client-IP` with the immediate client's address. Deploy those two changes together. The trusted-proxy option is safe only when all access to the backend is limited to trusted local proxy infrastructure: keep the app's published port bound to loopback and restrict access from containers sharing its network. Do not enable it for an exposed backend, a shared untrusted network, or an upstream that does not overwrite the header; otherwise clients can forge their IP. If an additional proxy or load balancer is inserted before Caddy, reevaluate the trust chain first. Without proxy mode the app ignores this header and uses the connection address.

Generate secrets without writing them into a repository file, then place the resulting values into the root-owned env file using a secure editor or secret manager. For example, `openssl rand -base64 64` generates JWT material; generate the database password independently. Do not put these values in command-line arguments.

## Safe first deployment

1. On the VM, install Docker Engine/Compose and Caddy from trusted Ubuntu packages. Use key-based SSH, disable password SSH, and apply Ubuntu security updates. Keep inbound TCP 80/443 blocked in both the VM firewall and the Oracle Cloud network rules. Leave Caddy disabled and stopped until the seed-account checks below pass.
2. Check out the intended revision at `/home/ubuntu/campusflow/release-41c9939`. Create `/etc/campusflow/runtime.env` with the required values, then set owner `root:root` and mode `0600`. Keep the Caddy service stopped and public HTTP/HTTPS blocked.
3. Validate and start only this Compose stack. Its app is published only on `127.0.0.1:8080`; PostgreSQL has no published port. Do not install or start Caddy yet:

   ```sh
   cd /home/ubuntu/campusflow/release-41c9939
   sudo docker compose --env-file /etc/campusflow/runtime.env -f deploy/oracle/compose.yaml config --quiet
   sudo docker compose --env-file /etc/campusflow/runtime.env -f deploy/oracle/compose.yaml up -d --build
   sudo docker compose --env-file /etc/campusflow/runtime.env -f deploy/oracle/compose.yaml ps
   ```

4. On a fresh database, keep access local through an SSH tunnel to `127.0.0.1:8080`. The Liquibase seed creates `admin` / `admin` and demo `user` / `user`; `secret-samples` also contains a static JWT secret. This stack activates only `prod` and requires its own random JWT secret from the private env file. Before opening ingress:

   - Generate a fresh 60-character BCrypt hash for a unique production admin password with a Spring Security-compatible BCrypt implementation. Enter the password through a hidden prompt; do not place it in shell arguments, shell history, SQL text, or logs. Keep the resulting hash private until the update is complete.
   - In the PostgreSQL prompt, rotate the `admin` hash and disable the seeded demo user:

     ```sh
     sudo docker compose --env-file /etc/campusflow/runtime.env -f deploy/oracle/compose.yaml exec postgresql sh -ec 'exec psql -U "$POSTGRES_USER" -d "$POSTGRES_DB"'
     ```

     In the `psql` prompt run:

     ```sql
     BEGIN;
     UPDATE jhi_user
     SET password_hash = '<fresh 60-character BCrypt hash>', reset_key = NULL, reset_date = NULL
     WHERE login = 'admin' AND activated = true
     RETURNING login, activated;

     UPDATE jhi_user
     SET activated = false, activation_key = NULL, reset_key = NULL, reset_date = NULL
     WHERE login = 'user' AND activated = true
     RETURNING login, activated;
     COMMIT;
     ```

     Require exactly one returned row for each update; the admin row must remain activated and the demo row must show `activated = false`. Over the SSH tunnel, confirm the new admin password succeeds, `admin` / `admin` fails, and `user` / `user` is rejected. If the app was reachable publicly before these steps, treat both seed accounts as compromised and rotate/disable them before continuing.

5. Only after all seed checks pass, install and validate the Caddy configuration, then start Caddy and open ingress:

   ```sh
   sudo install -o root -g root -m 0644 deploy/oracle/Caddyfile /etc/caddy/Caddyfile
   sudo caddy validate --config /etc/caddy/Caddyfile --adapter caddyfile
   ```

   Now open inbound TCP 80/443 in both the VM firewall and Oracle Cloud network rules, then start Caddy so it can obtain its HTTPS certificate:

   ```sh
   sudo systemctl enable --now caddy
   ```

   The site address enables automatic HTTPS; verify the public HTTPS response and certificate. Caddy proxies only to the loopback app. Do not print resolved Compose config or container environment because they contain secrets.

6. Keep encrypted backups of PostgreSQL and the attachments volume, and verify a restore procedure before relying on the instance. The configured off-VM backup on the user's computer and its restore instructions are documented in [scripts/oracle-backup/README.md](../../scripts/oracle-backup/README.md). Monitor disk space, service health and security updates. Configure and accept notification email separately before enabling it.

## Attachment storage capacity

The application enforces a global attachment storage budget of **1 GiB** and preserves at least **256 MiB** of usable space on its attachment filesystem before accepting a write. Optional positive integer `CAMPUSFLOW_ATTACHMENTS_QUOTA_BYTES` (default `1073741824`) changes the budget; nonnegative `CAMPUSFLOW_ATTACHMENTS_MIN_FREE_BYTES` (default `268435456`) changes the reserve. Set these in the protected runtime env file and recreate the app container to apply them. The corresponding Spring properties are `campusflow.attachments.quota-bytes` and `campusflow.attachments.minimum-free-bytes`. Zero/negative quota or negative reserve prevents application startup. Setting reserve to zero disables that reserve only; the storage budget always remains enforced. The independent maximum per file remains 20 MiB.

Each upload scans the **actual attachment directory**, including logically deleted blobs, files without a matching database row, abandoned `.upload` files, hidden files and nested directories. It never derives usage from active database rows. Each regular file is charged its length rounded up to the filesystem block size (at least 4096 bytes and at least one block per file); each directory also costs one block. The lock file participates in accounting. This is a conservative payload accounting rule, not an exact `du`/physical-allocation measurement: sparse/compressed files, filesystem metadata and directory growth can produce differences. A separate usable-space check before and after writing guards the reserve. Unreadable entries, symbolic links, special files and unsupported filesystem operations reject the write rather than bypass accounting. Scanning is linear in the number of storage entries and runs while the writer lock is held.

Writers use a nonblocking in-process lock plus an exclusive OS file lock on **`.quota.lock` inside the attachment directory**, covering the scan and the entire file write. Multiple JVMs/containers are supported only with the **same shared local Linux filesystem, the same lock-file inode and identical settings**, and with every writer running this implementation. Use a rolling maintenance window that stops old writers before enabling new ones; an older application revision does not participate in this protocol. Separate attachment directories have separate budgets. Network/distributed filesystems (including NFS/SMB), nested storage mounts and externally managed writers are outside this guarantee. Never delete, truncate, replace, rename or restore over `.quota.lock` while an application instance is running; doing so can split the lock domain. Restrict write access to the attachment directory to the application and trusted operators. Restore a whole backup only with all writers stopped; the lock itself carries no quota counter or stale ownership, and a crashed process releases its OS lock automatically.

Capacity rejection returns HTTP **507** with `attachment.storageQuotaExceeded` or `attachment.storageSpaceLow`. Contention returns HTTP **503** with `attachment.storageBusy`; retry later. Storage/accounting I/O or capability errors return **503** with `attachment.storageUnavailable` and require operator diagnosis. These storage rejections occur before attachment metadata is inserted. The attachment UI explains these cases in kk/ru/en and retains the selected file. Existing files remain downloadable when the budget is exceeded; lowering a budget below current usage only blocks new uploads.

**Logical deletion does not free capacity.** Keep the existing retention policy and matching database/attachment backups. There is no automatic purge, orphan collection or deletion of previously committed blobs. A failed write removes only the new file exclusively created by that write; a confirmed database rollback attempts to remove only its own new blob. A failed cleanup or an uncertain transaction outcome retains the blob, and the next upload counts it. A new UUID filename is created with `CREATE_NEW` and synced before metadata can commit, avoiding replacement of any existing blob. Because the metadata is committed after file completion, an in-progress uncommitted blob may be visible to a volume backup but is not referenced by the earlier database dump. The existing database-first/attachments-second backup ordering and retention of committed blobs remain required. Never prune files based only on an active-row query: deleted rows, uncertain commits and backup/restore requirements must be considered separately.

The budget does **not** cover multipart staging files created by the servlet container before this storage code runs, PostgreSQL, logs, container layers, other volumes or outside processes. Free-space checks are observations and cannot reserve disk against those consumers or future filesystem metadata allocation. Place temporary uploads on a suitably bounded filesystem, retain proxy/request-size limits, monitor bytes **and inodes**, and use filesystem/project quotas or dedicated volumes for a hard OS-level bound. Protecting storage with this application quota does not replace those controls. On rejection inspect filesystem usage, permissions and locks; add capacity or deliberately adjust the budget only after checking available space. Any future physical cleanup requires its own approved retention/reconciliation procedure and matching recoverable backups; do not delete files as an automatic response to 507.

## Application rollback

For an application-only rollback, check out the previous known-good revision under `/home/ubuntu/campusflow/release-41c9939`, then rebuild and recreate only the `app` service with `/etc/campusflow/runtime.env` and the same Compose project. Do not use `down -v`, remove volumes, or change database/JWT credentials as part of an application rollback. Keep a database backup before deploying any revision that changes Liquibase schema. If a migration cannot safely roll back, restore PostgreSQL and attachments from a matching backup during a maintenance window. Rotating the JWT secret revokes all sessions; changing the PostgreSQL password also requires updating the existing database user's password, since changing only the env file does not alter a password in an already initialized data volume.

## Optional notification email through Resend

The adapter is prepared in source only. As of 2026-11-06, `mail.campus-flow.tech` is verified in the user's Resend account; a sending-only key scoped to that domain is staged in the separate root-only `/etc/campusflow/resend-stab10.env` on the VM, with email disabled. That file is not connected to the running stack. One explicitly authorized isolated test email was received in the user's inbox. The user chose to retain the 26 existing demo emails without sending them and to send only new notifications; production activation still requires deployment with the boundary below. HTTPS API acceptance alone is **not** proof of delivery to an inbox. Account activation/password-reset mail still uses the existing SMTP MailService and is not switched by these notification settings.

Keep `CAMPUSFLOW_NOTIFICATIONS_EMAIL_ENABLED=false` until that work is complete. The unchanged local development path uses `CAMPUSFLOW_NOTIFICATIONS_EMAIL_PROVIDER=local-fake` (default) and `campusflow.notifications.email.gateway-uri` for the loopback fixture. Production must deliberately select `resend`; an unknown provider prevents startup rather than falling back to another sender.

For a future authorized activation, place the following in the protected runtime env file, never Git/image/client configuration or shell arguments:

- `CAMPUSFLOW_NOTIFICATIONS_EMAIL_PROVIDER=resend` selects the fixed `https://api.resend.com/emails` endpoint.
- `RESEND_API_KEY` is the private server credential; use the minimum necessary sending permissions for the verified domain.
- `CAMPUSFLOW_NOTIFICATIONS_EMAIL_RESEND_FROM` is the verified sender, optionally `CampusFlow <notifications@your-verified-domain>`.
- `CAMPUSFLOW_NOTIFICATIONS_EMAIL_SEND_NOT_BEFORE` is the fixed database-clock boundary for new email, expressed as an ISO-8601 UTC instant ending in `Z`, with at most six fractional digits. The Spring property is `campusflow.notifications.email.send-not-before`. It is mandatory when Resend delivery is enabled; a missing/malformed value prevents startup. A valid configured boundary also scopes the state service while Resend sending is disabled. Local-fake mode ignores this property.
- `CAMPUSFLOW_NOTIFICATIONS_EMAIL_ENABLED=true` permits the worker to send queued notification envelopes. The default is `false`.

An env-file edit alone does not apply these values: a future deployment must recreate the app container. Do not bulk reset statuses, attempt counts, envelope metadata or idempotency deadlines. Stop all old email workers before introducing the new adapter; old revisions do not enforce its binding or queue-boundary protocol. Keep database/server clocks synchronized.

Capture the boundary **once from PostgreSQL immediately before the first authorized production activation**, while email workers are stopped/disabled, and save that exact value in the protected deployment configuration. The following read-only SQL prints a UTC value at the database's native microsecond precision; it is an instruction for that future activation, not a query executed by this source change:

```sql
SELECT to_char(clock_timestamp() AT TIME ZONE 'UTC', 'YYYY-MM-DD"T"HH24:MI:SS.US"Z"');
```

Do not substitute an application/laptop clock or an event's `occurred_at`, and do not automatically recompute the value on every app restart. **Never move the boundary backwards or remove it** while using Resend: that can admit previously excluded demo mail. Keep the same boundary across redeployments and app-only rollbacks that retain this feature. Advancing it deliberately skips additional notifications and can abandon an uncertain in-flight result; first stop workers and reconcile those results. All concurrent instances must use the same boundary and new protocol. Monotonicity across restarts is an operator/configuration invariant; the application does not write a new persistent boundary marker or migration.

The database predicate requires both `cf_notification_delivery.created_at >= boundary` and the referenced `cf_outbox_event.created_at >= boundary`, following `cf_notification.outbox_event_id`. Both timestamps are transaction-time database defaults; user/business `occurred_at` cannot make an old event eligible. An outbox event from before activation remains excluded even if processed into a new notification/email afterwards or committed after the boundary from an older transaction. Missing provenance fails closed. Events/deliveries exactly on the boundary are eligible. Existing earlier rows retain their status, attempts, envelope, deadlines and timestamps: they are not deleted or marked suppressed. The same predicate is applied before the due-batch limit, inside the locked claim, before the network window check, and to **every** state update, including UNKNOWN expiry and completion. Thus old rows do not consume a batch's limit or get rewritten by housekeeping. A direct attempt to complete an excluded/stale claim changes zero rows and raises the existing superseded-claim exception.

The first eligible claim stores a SHA-256 binding of provider/sender/credential identity and the exact request payload in the existing envelope JSON, before network I/O. A retry retains its recipient/content/key and requires an identical binding. Sender changes, API-key rotation (even within the same account), provider changes or changed wire encoding stop existing eligible bound attempts as `UNKNOWN` with no scheduled retry. Previously attempted eligible legacy envelopes without this binding are also stopped when Resend is selected. Fresh unattempted rows can be bound only when both creation timestamps meet the boundary. Operator reconciliation is required for stopped rows; changing to a new key or clearing metadata can duplicate an already accepted message.

Resend's 24-hour key lifetime is limited locally to **23 hours from the initial database claim**, with an additional request-time guard. It never restarts on retry. Timeouts, disconnects, unexpected responses, HTTP 5xx and concurrent-key conflicts remain `UNKNOWN`; retries stop when the remaining original window cannot safely cover a request. A payload-conflict response stops immediately for manual reconciliation. Documented HTTP 429 responses respect `Retry-After` and use at least 60 seconds for rate limiting or one hour for quotas. Repeated limits can exhaust the window and require manual handling. A known rejection after an earlier unknown result cannot establish that the earlier attempt failed.

For the precise outcome mapping and future manual acceptance procedure, see [REAL_EMAIL_2026-11-06_REPORT.md](../../docs/implementation/REAL_EMAIL_2026-11-06_REPORT.md). This source change has not been compiled or exercised; tests, builds, real sending and runtime acceptance were expressly excluded. Retain disabled delivery until acceptance is separately authorized. There are no bounce/delivery webhooks or inbox-delivery tracking. A restored database backup may predate an accepted send; do not restart email delivery automatically after a restore without reconciling provider history.
