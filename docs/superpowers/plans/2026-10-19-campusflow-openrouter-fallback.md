# CampusFlow OpenRouter Fallback Implementation Plan

> **For agentic workers:** Use superpowers:subagent-driven-development. Root owns state, Git, API/docs/env/Compose/runtime; one coder implements the cohesive backend/UI task, then an independent reviewer audits the integrated delta. User autopilot waives intermediate approvals.

**Goal:** Keep the project assistant usable through OpenRouter when Inception fails.

**Architecture:** Preserve the scoped service and its single limiter lease; orchestrate at most two provider attempts with access rechecks between them. Reuse bounded chat transport/prompt/parser where appropriate, pin each credential to its provider endpoint, return the successful route's configured model. Wire shape stays compatible.

**Tech Stack:** Java21/Spring/JDK HTTP, Jackson3, React/TypeScript, Vitest, PostgreSQL Testcontainers, Docker/Playwright.

**Spec:** [OPENROUTER_FALLBACK_V1.md](../../planning/OPENROUTER_FALLBACK_V1.md).

## Global Constraints

- All agents gpt-6-sol/high, fork_turns=none; no descendant agents or user chats. Root alone writes common docs/Git/runtime. Shared checkout `codex/campusflow-openrouter-fallback`, baseline `d029399736d6400bb1bcf05c191af69e0b52a75f`; preserve unrelated output and .attach_pid189.
- Inception first, at most one OpenRouter fallback; no key means no OpenRouter request. One lease; access before each attempt and after success. No fallback for local authorization/validation/limiter failure or interruption.
- OpenRouter default model `openrouter/free`, max_tokens2048, streamfalse, temperature0.5, strict schema, provider.require_parameterstrue. Production endpoint HTTPS openrouter.ai/api/v1/chat/completions; no redirects/proxies; body64KiB/connect5s/attempt30s. Inception payload remains compatible.
- No keys in Git/image/UI/logs; no paid resources/live provider requests without a configured key. Preserve main PostgreSQL/Mailpit/4volumes/ports/rollback image and the entire AI1 QA. Explicit user local-start request permits app+sidecar recreation after synthetic acceptance, while live remains pending. No reset/clean/stash/mvn clean. Serialize Maven.

## Review Focus

1. Access revoked while primary fails: no data reaches fallback, and no stale answer reaches the user.
2. HTTP200 error envelope, unknown sources, partial content, slow429 body: no fabricated success, unchanged strict parser/bounds.
3. Credential/endpoint mismatch, redirect or configured HTTP: provider keys cannot be forwarded to an unapproved host.
4. Local limits and exhausted/aborted attempts: one lease, bounded attempts, no fallback loop or bypass.
5. One configured provider, optional key absent, and request lasting two attempts: truthful status/model/disclosure and browser deadline.

### Task 1: Provider fallback and disclosure (AI2-I, coder)

**Files:** Own `src/main/java/com/campusflow/assistant/**`, `src/test/java/com/campusflow/assistant/**`, the assistant section only in `src/main/resources/config/application.yml`, and `src/main/webapp/app/modules/campusflow/assistant/**`. Root owns canonical/generated files, .env/Compose/README and common state. No other file writes.

**Interfaces:** Existing wire DTOs unchanged; `AssistantStatusDTO` semantics and `AssistantChatResponse.model` follow spec. Service owns orchestration/current-access checks; each gateway owns its single attempt. Preserve AI1 constructor/test injection where useful or update all assistant tests coherently. Root exposes OPENROUTER_API_KEY/OPENROUTER_MODEL through Compose.

- [x] Read spec and TDD/writing-good-tests; add failing tests for primary429→OR success, direct OR, no third attempt, revoked access before fallback, local429 and interruption. Expected RED is missing fallback behavior, not setup errors.
- [x] Implement provider settings/transport and service orchestration. Test primary success, invalid source fallback, final model, no keys/disabled, 429/502/504 paths, lease release and no provider writes.
- [x] Add loopback HTTP OR tests covering bearer isolation, request schema/require_parameters, missing Inception-only parameter, error200/finish_error, slow429, redirect, malformed, oversized/chunked, timeouts. Run with shortened test deadlines, no external requests. Execution deviation: these new OR HTTP tests first ran GREEN-only; service/UI have RED→GREEN. The precise limitation is preserved in the worker/report and reviewed as sufficient behavior coverage, never relabeled RED.
- [x] Add failing disclosure locale/assistant API timeout tests; implement kk/ru/en copy and timeout65000 only on chat. Preserve cancel/session/safe rendering behavior.
- [x] Run final assistant backend tests and AssistantContextIT with `.tools/jdk21` and `-Dskip.npm=true`; Checkstyle. Run focused assistant/projects Vitest, typecheck/scoped ESLint/Prettier. Save raw logs/XML and exact source hashes under `target/openrouter/2026-10-19/AI2-I/`; no Git/runtime operations.
- [x] Self-review actual diff; report exact commands/counts/red-green proof and unresolved issues. Root handles commit and independent review.

### Task 2: Integration, independent review and isolated QA (AI2-Q, root/reviewer)

**Files:** `.env.example`, private ignored `.env` if absent, `compose.yaml`, README, canonical YAML/generated TS/live JSON as needed, state/tasks/AGENTS/spec/plan/report, `target/openrouter/2026-10-19/**`.

**Interfaces:** Consume Task1 with unchanged API shape and specified status/model semantics. Default OpenRouter optional; synthetic QA uses loopback fixture endpoints with explicit test configuration and no external keys.

- [x] Update .env.example/Compose/README and canonical descriptions; generate/check API types/tools. Prepare .env0600 without overwriting existing content; both keys blank.
- [x] Confirm Task1 evidence and tests; full UI suite/typecheck/lint/build; assistant backend+IT/Checkstyle cover all final code. Record delta-only scope and historical results separately.
- [x] Independent gpt-6-sol/high review of whole actual delta, including config/docs and five Review Focus risks. Validate findings, return fixes to same coder, recheck final changed code.
- [x] Build source-frozen image with key-free context; isolated synthetic QA checks real API primary429→OpenRouter200 with same-project sources and browser display/disclosure/locale/keyboard/mobile. Run existing E2E5/5 on that fresh image. Keep fixture evidence distinct from live-provider evidence.
- [x] After explicit user request «запусти локально», perform guarded local main app+sidecar recreation on the accepted AI2 image; verify API/UI/inventory and automatic rollback path, preserve PostgreSQL/Mailpit/4volumes/ports and the old image. Live OpenRouter remains pending key and is not a prerequisite for this separately authorized local launch. Preserve AI1 QA; clean only owned new fixture QA and retain evidence. Save exact next step and scoped commit.
