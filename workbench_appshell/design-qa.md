# Design QA — Workbench navigation chrome

## Evidence

- Source visual truth path: `C:\Users\RAYNER~1\AppData\Local\Temp\codex-clipboard-2f462aa3-84af-4ebf-92e7-afd0fa1f3848.png`
- Implementation screenshot path: Codex in-app browser capture of `http://127.0.0.1:5173/clients/master-search` (the browser surface does not expose a persistent local screenshot path).
- Source pixels: 379 × 909.
- Implementation full-view pixels / CSS viewport: 900 × 1000 at device scale factor 1.
- Focused comparison size: 379 × 909 at device scale factor 1, matching the source dimensions.
- State: expanded sidebar, Master Search active, scroll position near the top.
- Full-view comparison evidence: the rendered Workbench was inspected at 900 × 1000. The sidebar remains 240px wide, its content and footer retain their existing layout, and no horizontal layout shift was introduced.
- Focused comparison evidence: the original screenshot and a 379 × 909 live implementation frame were placed side by side. The original white native track is replaced by a transparent track; the updated thumb is a narrow, rounded blue-grey control aligned with the navy palette. A focused region was necessary because the scrollbar details are too small to judge reliably in the full-app view.

## Findings

- No actionable P0, P1, or P2 differences remain for the requested scrollbar refinement.
- Fonts and typography: unchanged from the existing Workbench UI.
- Spacing and layout rhythm: the scrollbar occupies a 10px interaction lane without changing sidebar width or content padding.
- Colors and visual tokens: the track is transparent and the thumb uses low-contrast cool blue-grey states that blend with `--wb-navy` while remaining discoverable.
- Image quality and asset fidelity: no image assets are involved in this component-level change.
- Copy and content: unchanged.
- Accessibility and interaction: scrolling was exercised successfully; the thumb has distinct default, hover, and active states, with a minimum visual length requested from the browser. Firefox and WebKit/Blink scrollbar APIs are both covered.

## Comparison history

- Initial focused pass: no P0/P1/P2 issue found. The bright native gutter and high-contrast rectangular thumb shown in the source were removed in the first implementation pass.
- Final pass: production build succeeded; the page rendered without console warnings or errors; sidebar scrolling remained functional. Tiny platform-native end caps may remain visible on Chromium/Windows, but they inherit the dark surrounding treatment and no longer create a contrasting gutter.

## Implementation checklist

- [x] Remove the bright native scrollbar track.
- [x] Use a slim rounded thumb with restrained hover and active feedback.
- [x] Cover Firefox and WebKit/Blink engines.
- [x] Preserve sidebar layout and scrolling behavior.
- [x] Verify the production build and browser-rendered result.

## Follow-up polish

- None required for acceptance.

## Top bar refinement — 23 Sept 2026

- Source visual truth: the original Workbench top bar in the in-app browser before this change, with the navy sidebar from the supplied screenshot as the palette reference. The browser captures are not exposed as persistent local image paths.
- Implementation: `http://127.0.0.1:5173/clients/360`, inspected in the in-app browser at the default narrow viewport (approximately 732 × 909 CSS px) and a 1280 × 900 CSS px desktop viewport. Browser density was 1 for both views.
- State compared: Client 360 active, top bar search idle, search results open for “master”, and account menu open.
- Full-view evidence: the light blue top bar, navy title, subdued icons, and compact account button visually connect to the existing navy sidebar. At the narrow viewport, the business date and user text compress out, leaving the search field and actions visible without overlap.
- Focused region evidence: the top bar and its search dropdown were inspected at both widths; a separate crop was unnecessary because the controls were clearly visible in the browser captures.
- Fonts and typography: Inter/system font stack remains consistent; the title receives a slightly stronger weight while control text remains legible.
- Spacing and layout rhythm: the bar stays 56px high and aligned with the sidebar header. Search, buttons, date, and account control use consistent rounded shapes and spacing.
- Colors and visual tokens: cool blue-grey borders, hover states, and shadows reference the sidebar navy. Focus indicators remain visible.
- Image quality and asset fidelity: no raster assets are required; search, notification, and help use the project's installed icon library.
- Copy and content: unchanged. Search and utility actions have explicit accessible names.
- Interaction and QA: search results and the account menu opened correctly; the browser reported no warnings or errors; `npm run build` and `git diff --check` passed.
- Findings: no actionable P0, P1, or P2 issue remains for the requested top bar refinement.
- Comparison history: initial narrow and desktop browser passes found no material layout mismatch; no subsequent fix loop was required.

final result: passed

## PDPA workspace visual QA — 30 Sept 2026

- Source visual truth: the three supplied PDPA portal screenshots (Create, Edit, Delete), including `C:/Users/RAYNER~1/AppData/Local/Temp/codex-clipboard-e3710074-886e-4edf-a0c8-8f7cae76564c.png` (838 × 386 px).
- Implementation: `http://localhost:5173/clients/inhouse-systems/pdpa`, captured in Codex's in-app browser (tab 1; capture available in this task's browser-tool output, not persisted as a file).
- Comparison viewport: 1066 × 700 CSS px for Create; the 240 px app sidebar leaves an approximately 826 px content region. A narrower 679 × 884 CSS px viewport was also reviewed for Create, Edit, and Delete. Browser capture density was 1×. The source is a cropped legacy page rather than a complete browser viewport, so the comparison uses its 838 px content width, not its height.
- State: empty, preview-only forms; no PDPA backend exists. Create, Edit, and Delete were inspected; tab switching and SIP workspace navigation were exercised. Browser console errors: none reported during inspection.

## Findings

No actionable P0/P1/P2 visual mismatch remains for this baseline. The source's field names, groups, two-column Create layout, operation navigation, and Edit/Delete lookup and action areas are represented. Deliberate deviations are the workbench navy/teal palette, modern field/card styling, a source-pending notice, and disabled write actions until a PDPA API exists.

The source and implementation captures were inspected together. The focused form region was readable in the browser capture, so no additional crop was needed. Fonts are intentionally aligned to the existing workbench typography rather than the legacy Arial-like styling. Spacing, colors, and controls follow the host shell; no image assets were present in the reference. Copy preserves the photographed field labels while making unavailable data operations explicit.

## Follow-up polish

- Validate legacy PDPA deletion-reason values and report types when the source contract is supplied; the current options are illustrative and must not be treated as production mappings.
- Recheck the desktop layout with real PDPA records after a data adapter is connected.

## Implementation checklist

- [x] Create/Edit/Delete forms reflect the supplied screenshots.
- [x] Reports, Search, and View History Log are present as source-pending views.
- [x] Narrow and desktop layouts were visually inspected.
- [x] Inhouse Systems remote builds and SIP opens its workspace.

final result: passed
