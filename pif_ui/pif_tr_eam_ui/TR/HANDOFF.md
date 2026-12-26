# TR review - independent clients and action confirmations

- Phase: frontend changes and mocked verification complete; no deployment.
- Runtime: production TR bundle checked at isolated Vite preview 127.0.0.1:5297; Playwright stops it afterward.
- Work in progress / blockers: none in this dispatch.
- Each client retains its independent eight-field draft, validation and nested terms/underlyings save payload; unchanged lists omitted and amounts sent as decimal strings.
- Latest fix: Review owns the action status message so version/status changes can remount ReviewForm without losing Save/Return/Submit confirmations.
- The keyed ReviewForm still resets draft, preview and return note from fresh server data; editing any extracted field or return reason clears the confirmation.
- Review itself is keyed by order ID so messages cannot carry into another order.
- Flags whose field matches a saved client account appear directly under that client block; general/unmatched flags remain below the extracted panel, without duplicates.

## Files changed in this follow-up

- `TR/src/LiveApp.tsx`: lift status state, reset on edits/order navigation, and place account-linked flags under their client.
- `shared/src/api.ts`: optional nullable flag field metadata matching backend responses.
- `shared/tests/tr-extracted-review.test.tsx`: save/return confirmation survives revision reset, fresh server draft is applied, next edit clears message, and client/general flags are placed once.
- `TR/e2e/extracted-fields.spec.ts`: visible Draft saved confirmation and clearing on next edit at all six existing widths.
- `TR/e2e/extracted-edge-cases.spec.ts`: second-client flag under the correct block, general flag outside the panel at 390/1440px.
- `TR/HANDOFF.md`: current state and verification evidence.

## Verification

- Regression-first shared test run: expected failures for missing save confirmation, return confirmation and client flag placement; fixed all three.
- `npm run build:tr`: PASS, existing TanStack module-directive warnings only.
- `npm run build:eam`: PASS, existing TanStack module-directive warnings only.
- `npm exec --workspace shared -- vitest run --config ../vitest.config.ts`: PASS, 3 files / 37 tests.
- `npm test --workspace TR`: PASS, 6 tests.
- `npm exec --workspace TR -- playwright test --config playwright.config.ts --reporter=line`: PASS, 20 tests, 17.9 seconds.
- `git diff --check -- TR shared`: PASS; checked status/diff and preserved unrelated changes.
- E2E `TR/e2e/extracted-fields.spec.ts`: single-client view/edit/save, confirmation, subsequent-edit clearing, edit/revert guard and preview reset at 390, 599, 601, 1099, 1101, 1440px.
- E2E `TR/e2e/extracted-edge-cases.spec.ts`: three independent clients/second strike save/client flag placement, four mandatory terms, malformed notional/pairing, legacy values, zero clients, share counts, ownership block and submitted read-only at 390/1440px.
- UI checked: list-to-review navigation and TR review screen at these widths; all cases assert no horizontal page overflow, console/page errors, failed requests or HTTP errors.
- Build/browser logs retained only in ignored TR/node_modules/*status-fix.log files.

## Delegation, limits and next action

- No subagents: this follow-up dispatch explicitly requires doing the task alone; no security/schema/auth or new screen/layout redesign triggers applied.
- Prior independent eight-field work had e2e_tester review (gpt-6.1-sol, medium): no blockers; two suggested coverage additions were implemented and remain passing.
- No acceptance check skipped; no containers, `.local`, backend edits, branches, commits or pushes.
- UNVERIFIED: live signed-in integration at `http://127.0.0.1:5193/#/review/<order-id>`; browser verification used intercepted API responses against built UI.
- Next: coordinator verifies deployed backend/client-field flags and Save/Return confirmations during signed-in integration.
- Tried and didn't work: earlier in-app browser context unavailable; use mocked Playwright against the built UI rather than retrying it.
- Tried and didn't work: Python raw-byte rewrite on Windows introduced invalid UTF-8/newlines in the prior task; use explicit UTF-8 text reads/writes.
