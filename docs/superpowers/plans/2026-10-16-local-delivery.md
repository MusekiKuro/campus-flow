# CampusFlow Local Delivery Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development. Steps use checkbox syntax for tracking. Current user-selected model is gpt-6-luna/xhigh; root alone owns shared state and integration.

**Goal:** Complete CF17-A's reproducible local source build with persistent data and visible local email.

**Architecture:** Compose runs app, PostgreSQL, the unchanged loopback gateway, a separate Mailpit preview adapter and Mailpit. Gateway/preview share the app network namespace; source-built UI is served by the packaged app.

**Tech Stack:** Java 21, Node 24.21.0 baseline, PostgreSQL 18.6, Docker Compose and Mailpit.

**Spec:** [Local delivery refinement](../specs/2026-10-16-local-delivery.md), existing CF17-A in the main implementation plan.

## Global Constraints

- Budget 0 ₸; local demonstration only; no external SMTP/provider or deployment.
- Reuse the shared dirty checkout; no reset/clean/stash, no `mvn clean`, no broad staging. Root owns Maven/runtime grants and commits.
- Write only `compose.yaml`, `.env.example`, `.dockerignore`, `Dockerfile`, `scripts/mailpit-preview/**`, and task evidence `target/mvp/m2-cf17-a-16/`. Existing application, gateway and demo Compose files stay frozen.
- Preparation may proceed against the frozen contract in parallel with CF08/12/13 live. CF17-A acceptance still requires those checks and its own actual fresh Compose run.

## Review Focus

- Empty named volumes must be writable by the runtime users; verify attachment/preview persistence after recreation.
- Delayed or unavailable Mailpit must not alter app delivery state; test retry, timeouts and successful-only ledger updates.
- Non-ASCII subjects/HTML and duplicate inbox polling must preserve one normal preview per accepted envelope; test the composite identity and dedup.
- An app network namespace recreation must not leave stale sidecars; verify the supported whole-stack recreation sequence.
- Existing demo containers, host credentials and permanent data must not enter the build context or verification cleanup; inspect exclusions and exact Compose project identity.

### Task 1: Source build and local topology

**Files:** `Dockerfile`, `.dockerignore`, `compose.yaml`, `.env.example`.
**Interfaces:** consumes existing source build, app environment and unchanged fake gateway; produces root Compose services and selectable app/Mailpit host ports.

- [ ] Record current file absence/baselines and inspect the existing build/profile configuration.
- [ ] Implement source build stages and a small non-root runtime; exclude private/generated host inputs.
- [ ] Implement acyclic service dependencies, loopback bindings, persistent volume paths and readiness probes; document environment defaults in `.env.example`.
- [ ] Run `docker compose config` without starting services; check effective ports, volume ownership, environment and namespace dependencies. Record exact image versions/digests when available; actual build waits for root runtime grant.

### Task 2: Mailpit preview adapter

**Files:** `scripts/mailpit-preview/preview.mjs`, `scripts/mailpit-preview/preview.test.mjs`, `scripts/mailpit-preview/README.md` and optional small `server.mjs` for the polling entrypoint.
**Interfaces:** reads unchanged fixture `GET /__fixture/inbox` records; sends the official Mailpit HTTP `/api/v1/send` envelope; persists successful envelope identities (idempotencyKey + acceptedAt + messageId) under its own named volume. It never writes app or gateway delivery state.

- [ ] Add meaningful Node tests for Unicode/text/HTML mapping, duplicate polling and reused fixture message IDs after gateway restart, failed send with no success ledger entry, bounded request failure and ledger reload after restart.
- [ ] Run tests to establish missing behavior, then implement the narrow mapping/polling/atomic ledger logic; preserve ambiguous-preview duplication limits in README.
- [ ] Run focused Node tests and syntax checks; do not add dependencies or a generic delivery framework.

### Task 3: Fresh Compose verification and handoff

**Files:** task-scoped verification scripts/report only. Root retains state/README/common-plan ownership.
**Interfaces:** consumes frozen source/hash manifest and exact fresh Compose project; produces logs, image IDs, health/API/Mailpit/attachment persistence evidence.

- [ ] Freeze the implementation, report scoped tests/config and request internal root review/runtime grant (no user approval gate; existing autopilot authorization applies).
- [ ] After grant, build/start a fresh project with dynamically available loopback ports and separate volumes. Capture exact resources and failures, never reset a demo database.
- [ ] Verify real login/UI, API-triggered notification in Mailpit, API upload/download hash and persistence through supported recreation, then ordinary down/up data retention.
- [ ] Save evidence and limits for independent review; fix confirmed issues in the same owner scope and repeat only affected checks. Root integrates meaningful commits during CF17-F.

Self-review: this preserves the accepted app/channel contract, covers every CF17-A acceptance criterion, and does not count a successful config parse or packaging with skipped tests as runtime acceptance. Current user autopilot already authorizes this plan and subagent execution; no intermediate approval pause is required.
