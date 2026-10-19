# Oracle Ubuntu 24 ARM64 deployment

This standalone Compose stack builds the `app` target from the repository `Dockerfile`. It runs the application and PostgreSQL only. PostgreSQL has no published host port; the application binds to `127.0.0.1:8080` for the host Caddy service. Database and attachment data use named persistent volumes. Email delivery stays disabled until a real SMTP service and its configuration are deliberately added. The fake notification gateway and Mailpit are not part of this stack.

## Required environment

Create `/etc/campusflow/runtime.env` on the VM, owned by `root:root` with mode `0600`. Keep it out of Git, image build contexts, shell history, and logs. The Compose file refuses to render unless each required value is set. Run Compose with `sudo` so it can read this root-only file.

- `POSTGRES_PASSWORD`: unique, randomly generated database password; do not reuse it elsewhere.
- `JWT_BASE64_SECRET`: unique base64 encoding of at least 64 random bytes. Changing it invalidates all existing JWTs.
- `CAMPUSFLOW_PUBLIC_URL`: `https://campusflow.92-5-84-114.sslip.io` (used to construct links in mail templates if delivery is enabled later).
- `INCEPTION_API_KEY`: server-side primary provider key.
- `OPENROUTER_API_KEY`: server-side fallback provider key.

Optional values are `POSTGRES_DB` (default `campusflow`), `POSTGRES_USER` (default `campusflow`), `CAMPUSFLOW_ASSISTANT_MODEL` (default `mercury-2.5`), and `OPENROUTER_MODEL` (default `openrouter/free`). The app is configured with Inception primary and OpenRouter fallback. Provider keys are passed only to the server container and must never be exposed in client configuration or logs.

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

6. Keep encrypted backups of PostgreSQL and the attachments volume, and verify a restore procedure before relying on the instance. Monitor disk space, service health and security updates. Configure actual SMTP separately before enabling email delivery.

## Rollback

For an application-only rollback, check out the previous known-good revision under `/home/ubuntu/campusflow/release-41c9939`, then rebuild and recreate only the `app` service with `/etc/campusflow/runtime.env` and the same Compose project. Do not use `down -v`, remove volumes, or change database/JWT credentials as part of an application rollback. Keep a database backup before deploying any revision that changes Liquibase schema. If a migration cannot safely roll back, restore PostgreSQL and attachments from a matching backup during a maintenance window. Rotating the JWT secret revokes all sessions; changing the PostgreSQL password also requires updating the existing database user's password, since changing only the env file does not alter a password in an already initialized data volume.
