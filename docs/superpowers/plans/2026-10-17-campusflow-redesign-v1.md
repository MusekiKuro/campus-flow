# CampusFlow Redesign V1 Implementation Plan

> **For agentic workers:** Use superpowers:subagent-driven-development. Общая очередь — TASKS.md; только root меняет состояние и Git. Пользователь разрешил выполнение без промежуточных остановок на утверждение плана.

**Goal:** Перенести утверждённый первый визуальный вариант в существующий CampusFlow и добавить сворачиваемое меню.

**Architecture:** Existing React components retain API, permissions and session guards. Shared shell owns tokens and a small outline SVG component; feature owners consume its stable interface and restyle their own screens. Work continues in the verified clean checkout on `codex/campusflow-redesign-v1`; no active conflicting owners or attached worktrees exist, and existing local evidence/runtime paths stay intact.

**Tech Stack:** Existing React/TypeScript/SCSS, Vitest, Playwright, Vite. No new dependencies.

**Spec:** [REDESIGN_V1.md](../../planning/REDESIGN_V1.md).

## Global Constraints

- All subagents: GPT-6 Sol / high, fork_turns=none. Root coordinates and owns Git/runtime/common documents. Workers do not spawn agents.
- Preserve accepted MVP baseline `ea22f3d`, all database resources, target evidence and four unrelated output files. No reset/clean/stash/mvn clean.
- Palette #FFFFFF/#F7F7F8/#17181C/#002FA7, Helvetica family, 12px surfaces / 8px controls, no gradients; full kk/ru/en.
- Shared variables: `--cf-canvas`, `--cf-surface`, `--cf-text`, `--cf-muted`, `--cf-accent`, `--cf-accent-soft`, `--cf-border`, `--cf-radius` (12px), `--cf-control-radius` (8px), `--cf-motion` (200ms).
- Shared icon contract: `CfIcon` named export from `shared/cf-icon.tsx`, props `{ name: CfIconName; size?: number; className?: string }`, decorative `aria-hidden`, 24px viewBox. Names: home, folder, tasks, review, users, search, bell, user, logout, menu, close, panel-left, chevron-left, chevron-right, calendar, flag, check, file, message, award, edit, plus, settings, shield, grid, arrow-right, clock. `CfBrandMark` export for brand symbol. No semantic labels inside decorative SVG.
- Existing public API and shared generated types are read-only. Module-local new copy may use typed locale dictionaries; only shell owner edits shared i18n JSONs.
- Tests run focused without coverage in parallel to avoid shared reports; root runs final integrated suite/build. Worker reports under `target/redesign/2026-10-17/<task>/` with commands/results/files/hashes.

## Review Focus

1. Storage denial/corruption: sidebar remains usable, no auth/session writes and no crash; shell regression tests.
2. Collapsed navigation with keyboard and long translated labels: names, tooltip, focus and active state retained; shell tests plus real browser matrix.
3. Project/account switch while overview fetches: no stale private tasks/roster and failed fetch never shown as zero; project regression tests if new fetches added.
4. Narrow layout/200% zoom with menus, tables and modal dialogs: no whole-page overflow, clipped focus or sub-44px primary targets; root browser checks on final assets.
5. Reduced motion and loading/error/empty states: no animation dependency or hidden actions, locales complete; browser checks and existing focused suites.

## RD1-S: Shell, visual tokens and collapse

Owner scope: `src/main/webapp/app/modules/campusflow/campusflow.scss`, `shell/app-shell.tsx`, `shell/overview.tsx` (remove repeated eyebrow), `shared/cf-icon.tsx`, `__tests__/shell.spec.tsx`, `src/main/webapp/i18n/{kk,ru,en}/campusflow.json`. Account styling stays in global stylesheet; no feature styles owned by others.

- [x] Add behavioral RED tests for collapse/expand, reload restoration, invalid/throwing storage, mobile independence and accessible labels. Preserve existing locale concurrency/skip/mobile tests.
- [x] Implement shared icon exports/tokens; send root interface-ready notice. Implement shell markup and 240/72px layout with 200ms transition, localized toggle/tooltips, icon navigation and restrained account/header surfaces.
- [x] Preserve existing locale mutation/session guards and mobile focus handling; improve backdrop if needed within shell.
- [x] Run focused shell tests, format changed files, scoped lint; report actual results. Root commits after independent gate.

## RD1-P: Project workspace, tasks and milestones

Owner scope: `projects/`, `tasks/`, `milestones/`, `evaluation/` under the CampusFlow module, including their tests/styles. No shared locale/global CSS edits.

- [x] Read existing summary/task/milestone/member API shapes; design overview from permitted real data. Add a focused `projects/project-overview.tsx` if overview composition would bloat workspace. Avoid duplicate requests where existing data suffice.
- [x] Arrange project header/status/edit/tabs, stats/progress, real milestone line, nearby tasks and effective project participants/mentor. Keep lifecycle actions and all seven tabs. Handle empty/error/read-only data honestly; no hardcoded image values. New read requests must preserve abort/session guards; pin with regression tests before implementation.
- [x] Restyle project lists/forms, task board/detail/My Tasks, milestone timeline/forms and evaluation to shared tokens; use shared SVG icons where meaningful. Keep modal/accessibility/reconciliation behavior.
- [x] Run focused project/task/milestone/evaluation suites (without coverage), scoped lint/format. Report deltas and test outcomes; root commits after independent gate.

## RD1-R: Remaining screens

Owner scope: `dashboard/`, `teams/`, `mentor/`, `admin/`, `notifications/`, `attachments/`, `discussion/` in CampusFlow module. No shared/shell/global/account/project/task/milestone/evaluation/i18n edits.

- [x] Apply shared surfaces/spacing/type hierarchy to role dashboards, team pages, mentor/admin queues; add appropriate shared icons without changing business flow.
- [x] Align notification rows, attachment panels, discussion and feedback forms with the same system. Preserve 44px controls, explicit empty/error states, long text wrapping and dialog focus semantics.
- [x] Use existing localized content; new icons decorative or outer controls have existing accessible names. No invented numbers/routes or backend changes.
- [x] Run focused affected suites without coverage and scoped lint/format; no CSS implementation-mirroring tests. Report actual files/results for independent review.

## RD1-Q: Integration, independent review and local preview

Owner root for integration/runtime; independent reviewer uses GPT-6 Sol / high, reads final diff/spec and writes only its report.

- [x] Verify scope and hashes, run full UI suite, lint/typecheck, production build using `.tools/node24/bin`; new failures assigned back to owning implementer.
- [x] Independently review actual changes for spec coverage, access/session regressions, accessibility and CSS cross-module collisions. Confirm fixes on final version; no review claim from older MVP.
- [x] Inspect final rendered UI against approved image and real data. Check desktop expanded/collapsed/reload/focus/tooltips, mobile open/close/Escape, kk/ru/en, 320/360/768/1440, reduced motion and 200% zoom. Inspect representative role/dashboard/project/task/team/admin/public screens.
- [x] Serve new production assets locally against verified existing backend without resetting data; update demo42583 with a source-built app image after the browser gate. PostgreSQL/Mailpit container identities and four volumes must remain; namespace sidecars may be recreated from their exact accepted images. Record URL and evidence. Reuse runtime only after actual identity/health checks; a fresh UI preview may proxy existing backend.
- [x] Preserve failed attempts honestly, commit only explicit owned paths, update state/task/visual specification links with results and exact remaining limitations. Stop when redesign queue is complete.

Final acceptance: [REDESIGN_V1_REPORT.md](../../implementation/REDESIGN_V1_REPORT.md). Source review34, UI547/59, browser278/3 locales, actual200%3, final Docker E2E5/5. App image `a3d5c8bc353f` serves the checked assets on `http://127.0.0.1:42583`; persistent services and four volumes preserved.
