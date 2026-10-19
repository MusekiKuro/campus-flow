# CampusFlow AI Assistant Implementation Plan

> **For agentic workers:** Use superpowers:subagent-driven-development. Root owns state, Git, API contract and runtime; workers implement only assigned scopes. User autopilot waives intermediate plan approvals.

**Goal:** Add an Inception-backed, read-only project chat with current access checks, grounded sources and bounded usage.

**Architecture:** New Java assistant package builds a bounded read-only project snapshot, invokes an injectable provider gateway outside DB transactions, validates citations, then rechecks access. A new React project tab uses the canonical API and keeps ephemeral history isolated by session/project. No DB schema change or AI SDK is needed.

**Tech Stack:** Java21/Spring Boot/JDBC/JDK HTTP, existing Jackson3, React/TypeScript/SCSS, Vitest, PostgreSQL Testcontainers, Playwright.

**Spec:** [AI_ASSISTANT_V1.md](../../planning/AI_ASSISTANT_V1.md).

## Global Constraints

- All agents gpt-6-luna/high, fork_turns=none; no child agents/user chats. Shared checkout `codex/campusflow-ai-assistant`, baseline `86e29d4879c4d92e6bc1a86a584ce321664391d4`; tracked clean before task, four unrelated output files preserved. No active owners/worktrees conflict; reuse checkout to preserve runtime/evidence.
- Implement exact limits/contracts from spec; no changes to API/auth/access semantics outside the new feature.
- UI retains RD1 tokens, 44px controls, kk/ru/en, reduced-motion, no fake data/gradients.
- No reset/clean/stash/mvn clean, no secrets in logs/commits, no runtime/DB changes by workers. Reports in `target/ai-assistant/2026-10-18/<task>/`.

## Review Focus

1. Current access revoked or session replaced while provider is in flight: no stale private output; backend and UI regression.
2. Project text or tampered history impersonates instructions / invents a source: data is quoted, server validates source IDs, rendered output cannot create arbitrary links or HTML.
3. Large/slow/chunked/malformed provider response or redirect: bounded bytes/time, no credential forwarding, friendly error, released limiter slots.
4. Many concurrent users / repeated cancellation: per-user and global limits remain bounded and cannot be bypassed by filling the map.
5. Partial context and old conversation: exact totals, explicit limited-context state, fresh project data and no claim of complete knowledge.

## AI1-C — Contract, root

- [x] Add exact request/response/source/status schemas and two paths from spec to `docs/api/campusflow.openapi.yaml`; generate `src/main/webapp/app/shared/api/campusflow.ts` using `npm run api:generate`.
- [x] Run `npm run api:check` and tools tests; publish stable DTO names to workers. Root alone updates `docs/api/openapi.json` from final running backend later.

## AI1-B — Backend, coder

Own `src/main/java/com/campusflow/assistant/**`, `src/test/java/com/campusflow/assistant/**`, and the new assistant section only in `src/main/resources/config/application.yml`. No canonical/shared generated files.

Interfaces: resource GET status/POST chat exactly as spec; DTOs `AssistantStatusDTO`, `AssistantChatRequest`, `AssistantMessageDTO`, `AssistantSourceDTO`, `AssistantChatResponse` with identical wire field names. Provider adapter injectable behind `AssistantGateway`; service separates context retrieval and post-response access checks from the network call.

- [x] Add failing focused transport/context/service/API tests covering spec limits and five review risks. Follow existing SessionGuard/ProjectWriteGuard/ApiException/IntegrationTest patterns.
- [x] Implement small single-responsibility classes for DTO/validation, properties, context, provider, limiter, orchestration/resource. Prefer existing access policy + scoped read SQL; never weaken policies or send personal roster/email/files.
- [x] Run unit and PostgreSQL integration tests with existing repo Java/Maven tooling; never use clean. Since only this worker runs Maven during implementation, shared target compilation is serialized.
- [x] Run applicable formatter/Checkstyle, report exact commands/outcomes/files/hashes, send root contract/config notes. Root commits after review.

## AI1-U — UI, coder

Own new `src/main/webapp/app/modules/campusflow/assistant/**`, `projects/project-workspace.tsx`, narrowly related `projects/projects.spec.tsx` tab/session assertions, and only the new tab label in `src/main/webapp/i18n/{kk,ru,en}/campusflow.json`. Chat copy stays module-local. No canonical/generated types or global styling edits.

Interfaces: canonical DTOs from `app/shared/api/campusflow`; `AssistantTab({ project: ProjectDTO })`; routes/status/chat as spec. Session handling uses existing `useTeamSession`; all transport uses existing Axios/session infrastructure and AbortSignal.

- [x] Add failing tests for send/follow-up, locale, source links, input/disabled/error states, cancel/clear, project/session switch and text-only rendering.
- [x] Implement assistant API/copy/TSX/SCSS and eighth tab while retaining all original project tabs/actions. Query status before enabling send; only completed validated messages enter request history.
- [x] Run focused Vitest without coverage, typecheck and scoped lint/Prettier. Check mobile/keyboard states in tests where meaningful; root does final real-browser acceptance.
- [x] Return file hashes and report. Root commits after review.

## AI1-Q — Integration/review/live, root and independent reviewer

- [x] Verify owned changes and unrelated files; canonical/generated API and full UI555/60/typecheck/lint pass. Backend focused20, gateway6 after final429 delta and Checkstyle pass; final UI placeholder regression57/typecheck/scoped lint/format passes. See report for the precise scope of each run.
- [x] Independent gpt-6-luna/high reviews backend/UI, provider429 and duplicate-heading fixes; source findings closed. Evidence audit distinguishes source acceptance from incomplete live acceptance.
- [x] Prepare isolated synthetic Compose QA with its own four volumes; preserve demo resources. Initial15 API access/input checks pass without provider calls. Candidate03 is built from frozen source tree22121ff96453; no key in build context.
- [x] Candidate03 E2E5/5 (22.9s, retries0) and final cached-response layout/source-navigation PASS after the last UI fix; root inspected both PNGs. Replay is explicitly zero-provider evidence.
- [x] Export/check live OpenAPI with assistant routes from candidate02; backend/contract unchanged in candidate03.
- [ ] Complete bounded real Inception ru/kk/en acceptance. **Blocked19.10:** free-tier capacity429; earlier RU browser200 and direct Java KK200 remain limited evidence, EN has no successful answer. Explicit resume at14:50 Asia/Almaty rechecked source/runtime and made one EN browser POST:429, then stopped before KK/RU, restored locale and preserved RD1/QA. Evidence: `target/ai-assistant/2026-10-18/resume-20261019-1450/verification.json`. No code/build delta; no further requests this run. At the next explicit resume, start with EN and stop on the first failure; preserve raw failures and the KK wording limitation.
- [ ] After accepted evidence, update main demo from candidate03; verify exact persistent service IDs/ports/volumes and preserve rollback image. Then clean up only inventoried AI1 QA.
- [x] Save final common state/tasks/report and scoped commit with the external blocker; do not label AI1-Q done before live acceptance/delivery. Oracle still lacks VM/SSH.
