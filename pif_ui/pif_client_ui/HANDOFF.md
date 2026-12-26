# Current state

Phase: approved PIF client restyle plus desktop divider spacing correction complete; no branch, commit or push.
Runtime: MOCK_API dev server port is 5194 (5173 is used by another app). Playwright uses its own server on 5195 (5192 is used by pif-eam-preview).
Scope: presentation and explicit two-button acceptance confirmation only; API, fragment token handling, config, nginx/CSP and fixtures unchanged by this task.

## Completed

- Desktop action column has 48 px left padding after the divider (information box, confirmation and validity); resets to zero at <=960 px.

- Approved desktop two-column card, 1120 px container, 28 px top margin; one column at <=960 px and stacked summary values at <=600 px.
- Body 18 px, no text below 16 px, dark labels, grey information box, navy 60 px buttons and 4 px keyboard focus.
- Pending header shows client name as returned; other states show only Order notice. Expiry date moved into validity copy.
- Accept opens inline confirmation without requesting acceptance; Go back returns focus; Yes submits once with both controls disabled in flight.
- Accepted tick, bold SGT timestamp and completion message; other terminal/error wording retained.
- README and standing AGENTS rule updated for the confirm panel; tests cover new flow/readability/layout.

## Verification

npm run build passed (strict tsc and Vite).
npx playwright test --reporter=line passed 140/140 in 1.3 minutes after the divider correction: e2e/acceptance.spec.mjs at 390/599/601/640/959/961/1280 px.
Keyboard Tab/Enter/Enter and visible 4 px focus passed; Go back returns focus without acceptance; initial Accept makes no acceptance API call; Yes makes one.
Pending 1280x720 page fits without vertical scrolling; 640 CSS px (200% zoom equivalent) uses one column; no horizontal overflow or text below 16 px.
Actual 5173 MOCK_API screens pending/confirm/accepted/expired opened at 390 and 1280 px, captured and visually compared to approved HTML; no console/page/network errors.
Screenshots .local/restyle-{390,1280}-{pending,confirm,accepted,expired}.png.
git diff --check passed; 5173 listener confirmed after checks.
Report: .local/restyle-report.md. Test output: .local/restyle-e2e.log.

## Next action

Coordinator can review screenshots and implementation; live backend integration remains outside this restyle.

## Tried and didn't work

- Screenshot helper navigating between fragments reused the same document and its one-time token; navigate via about:blank to open each fixture as a fresh document, without changing production token handling.


