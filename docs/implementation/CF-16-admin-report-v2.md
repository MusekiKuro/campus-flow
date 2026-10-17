# CF-16 ADMIN users/categories — review corrections v2

Date: 11 October 2026 (Asia/Almaty). Owner: `/root/cf16_admin`. Shared worktree: `campusflow/implementation`. This is the scoped ADMIN users/categories UI, not acceptance of all CF-16. The original v1 report and evidence remain frozen at `target/cf16-admin/v1/`; this document describes the source in `target/cf16-admin/v2/source-freeze.json` (SHA-256 `4e74d961859f65a1d6bd7565c55ce62396afcb778d9e09ed6fd4c5b68ec7761a`).

## Corrections to independent review R1–R5

- R1: Cached edit drafts retain their own `expectedVersion`. When the current list row has a newer version, Save remains locked until the administrator explicitly uses current values or keeps edits against the displayed current version. After a 409 and GET, field changes do not release that lock; PUT uses the selected target version.
- R2: Each asynchronous editor operation captures the account, auth identity, component lifecycle, editor resource and editor generation. Late reconciliation, PUT and DELETE for A cannot replace or close editor B. Reads also use a separate latest-request generation. The POST uncertainty record is changed by a late result only for its original account/auth identity, without updating a different live editor.
- R3: An uncertain create is recorded before POST and survives Cancel, navigation/unmount and reopen. The same email (user) or same three-name identity (category) cannot be posted again while its result is unknown. The administrator can start a distinct record; a definitive server outcome clears its own uncertainty record.
- R4: User drafts store only nonsecret fields. An old cached password is removed on read; Cancel clears the in-memory password, and reopen starts with an empty password field.
- R5: Canonical 400 `fieldErrors` are translated to kk/ru/en field-specific messages next to the corresponding input, with `aria-invalid` and `aria-describedby`. Nonsecret input remains available for correction.

The changes are limited to the existing admin module and additions of three admin locale keys per language. Existing route additions from v1 remain unchanged. No backend, canonical OpenAPI, generated types, shared shell/auth/team implementation, or global state/queue document was edited for v2.

## Verification of v2 source freeze

`target/cf16-admin/v2/command-ledger.json` records exact commands, observed exits and log paths. The source hashes matched the freeze again after the checks.

| Check                                    | Observed result                                                                                                                                                                     | Evidence                                                                                    |
| ---------------------------------------- | ----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | ------------------------------------------------------------------------------------------- |
| Review regression TDD                    | 8/8 RED against v1 and 2/2 additional RED for in-flight navigation, then 22/22 GREEN                                                                                                | `v2/red-review.log`, `v2/red-inflight.log`, `v2/v2-auth-guard.log`                          |
| Standard full `vitest run`               | exit 0; 30 files, 226 tests                                                                                                                                                         | `v2/full-vitest.log`, `v2/full-vitest.exit`                                                 |
| TypeScript, full ESLint, scoped Prettier | exit 0 each                                                                                                                                                                         | `v2/{typecheck,lint,prettier}.{log,exit}`                                                   |
| Vite production build, separate outDir   | exit 0; 761 modules                                                                                                                                                                 | `v2/build.log`, `v2/build.exit`, `v2/build/`                                                |
| Isolated Chromium fixture                | exit 0; users and categories at 320/360/768/1440 px, kk/ru/en, no overflow/page errors; keyboard skip-link focus, unknown POST blocked, localized 400 field errors linked to inputs | `v2/browser-qa.log`, `v2/browser-qa.exit`, `v2/browser/results.json`, eight PNG screenshots |

The browser fixture intercepts API calls and proves UI behavior/layout only; it is not live backend integration. The first sandbox-local preview attempt failed with `EPERM`; approved localhost preview and Chromium QA passed, and the preview was stopped. The earlier v1 full result was 204/204; it is retained as history, not used as v2 verification. Independent rereview and live backend UI integration are coordinator-owned follow-ups.
