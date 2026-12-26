# CDB preview fidelity and live-read acceptance

## Styling update, 16 November 2026

The user requested PDPA/RWS styling while retaining all existing elements. CDB
now uses the same navy header, teal tab treatment, typography, compact controls,
white panels and neutral table styling. Its account-type selector stays in the
persistent header; editor tabs remain independent. Display labels are Account
List, Create Record, Reports and View History Log. Internal tab keys, native IDs,
forms, risk cards, Multiple accounts, history and preview/export behaviour remain.

Isolated headless Chrome captures with synthetic fixtures cover desktop and
390px narrow account lists, create forms and history, plus report preview and
profile. No page overflow was found. Existing built-artifact interaction checks
passed for all six create types, dirty navigation and preview-gated exports.
All 34 frontend tests and the manifest/SHA384 contract check passed. Evidence:
`outputs/cdb-style-20261116` in the containing TROP workspace. These captures use
synthetic data and do not establish authenticated live-browser verification.

The earlier preview acceptance below records the prior design and phase.

final result: passed

Target: saved 12 November 2026 account, corporate profile, History and Reports
previews in `outputs/cdb-port-plan-20261112`. Implementation:
http://localhost:5173/clients/inhouse-systems/cdb, independently mounted mfe-cdb.

## Findings and iteration

- Initial P1: the illustrated account-type tabs and missing Reports/History did
  not represent the chosen preview. Replaced with the plain heading, account-type
  dropdown, Accounts/Create/Reports/History tabs, bordered panels and source forms.
- Initial P2: dropdown width was overridden by the generic input rule. Increased
  selector specificity; verified 200px at the matched desktop viewport.
- Initial P2: profile toolbar sat outside its card. Moved Back/Edit/View history
  inside the bordered panel, preceding the account heading as in the source.
- Capture-only mismatch: the first comparison used expanded host navigation.
  Re-captured with the source's collapsed rail and matching account type/state.
  History was re-captured with the first before/after disclosure expanded and its
  heading near the source's scroll position. This was not an application defect.

Post-fix evidence: `outputs/cdb-live-20261113/preview-comparison.png` contains both
source and final implementation in one literal side-by-side image. Its companion
HTML embeds both captures. Native source and implementation captures are 1280x720
at the same scale. Accounts and Corporate profile use their initial state; History
uses Corporate account scope with the first disclosure open; Reports uses Third
Party/Closed. The source's synthetic record/data differs deliberately from live
records, and report dates advance from 12 to 13 November. The obsolete synthetic
banner is absent, shifting the initial content upward by about 46px. App chrome
remains the existing signed-in TROP shell, rather than the preview's imitation.

## Required fidelity surfaces

- Fonts/typography: existing Workbench font/token family, navy 24px workspace
  heading, 17px panel headings and 13px body text. Inspected native captures as
  well as the combined comparison for control labels, wrapping and weight.
- Spacing/layout rhythm: 200px type selector, underlined tabs, 20px card padding,
  10px card radius, 2-column information/forms, full search row, grey table header,
  compact bordered timeline and paired before/after panels follow the source.
- Colors/tokens: retained Workbench navy, teal active underline, pale blue GOLD
  notice, white panels and neutral borders. Tax risk is a separate amber/green
  semantic classification and never substitutes for AML.
- Image/asset quality: these are data screens with no new raster assets. Existing
  shell navigation and chooser icon system is retained. The supplied screenshot's
  desktop pet is not part of the application and was not recreated.
- Copy/content: restored Reports/History labels and source field hierarchy.
  The chooser badge is exactly `Risk Management`. Actual API counts and native
  audit kinds replace examples. Migration/maintenance are explicitly distinguished
  from business changes. Legacy source wall times are not timezone-converted.

## Interactions and intentional differences

Signed-in browser verification covered all six account types, real record detail,
server paging, empty search, separate account/person risk subjects, joint holder
selection, positive ID-derived Multiple accounts matches and nested back navigation,
account-scoped history, expanded snapshots, business-change empty state and a real
maintenance report preview. No browser errors were reported after the final reload.

Required additions: Multiple accounts, separate Tax risk fields/panels, current
record counts, audit operation-kind explanations, explicit account history scope
and field-level provenance. Read-only Create/Edit/Export controls intentionally
remain disabled. They are deferred operations, not broken mock interactions.

At 390x844 with the host navigation collapsed, verified stacked report fields,
wrapping tabs and contained account-table scrolling (231px container, 838px table).
The existing shell's expanded navigation reduces the available panel considerably;
mobile validation uses its existing collapse control. No shell redesign is included.
Temporary viewport overrides and extra QA tabs were reset/closed. Live CDB remains
open as the deliverable. The narrow screenshot is `live-narrow-reports.png`.

No unresolved P0/P1/P2 finding remains within this CDB implementation scope.

## Validation

- CDB frontend: 20 tests pass; production bundle/contract-v1/SHA384 checks pass.
- Topology: two independent-MFE/service-boundary checks pass.
- CDB service: 14 tests pass, including opt-in SELECT-only live data acceptance.
- Gateway: 127 tests, zero failures/errors, 12 opt-in database tests skipped.
- Independent DB integrity: 718 checks pass; 512,907 audit events remain;
  zero invalid risk scopes/unvalidated FKs/business write grants for the reader.
- Deployed CDB SHA384 verified through both gateway and shell. Unsigned gateway
  and direct service reads return 401. Unsupported static paths return 404.
- All 40 unrelated containers retain their IDs/images/start times/running state.

Implementation checklist: preview restored; additions included; live reads wired;
browser acceptance complete; visual fixes rechecked; local release verified;
operational actions remain deferred.

## Subsequent user-requested filter simplification, 13 November

The later user instruction supersedes the preview's Advanced search and export
controls. Removed Advanced search, Export results, Export history and Export full
report for all account families. AML/CFT and Tax risk selections now apply
immediately to the submitted search, retain the other filter, reset paging to
page one and use the existing cancelled/stale-read protections.

Browser acceptance covered all six types. Individual AML High returned 5,754;
adding Tax High returned 3,326 and reset page two to page one. Visible result
classifications matched both selected filters. History/Reports export buttons
were absent. A real profile with a native AML assignment displayed that reason.
20 frontend tests and artifact checks pass. An additional SELECT-only live mapper
test confirms both AML/tax assignment ID sets match their native rows exactly.

Risk badges retain imported flags, rather than calculating a new assessment.
Verified the screenshot's four individual accounts against their exact original
dump records: flags match; all four have zero original AML/tax assignment rows.
The profile now explains this distinction and badge tooltips identify the source.
No business/audit data, linkages, gateway or owning-service runtime changed.
Release evidence: `outputs/cdb-filter-update-20261113`.

## Grouped risk cards, 13 November

final result: passed

Source visual truth: user's annotated screenshot, preserved as
`outputs/cdb-risk-cards-20261113/reference.png` (1031x385). The red rectangle
identifies one complete assignment. It is an annotation, not a requested error
colour. This scoped design change replaces loose name/remarks/catalogue text
with one themed card per native risk assignment in the shared RiskPanel.

Implementation: live CDB, 1280x900 desktop with collapsed navigation; R5 SIP and
R7 Global Tax Obligation Countries in their existing AML/tax subjects. Native
full-view capture: `risk-cards-desktop-full.png`. Focused card region:
`risk-cards-desktop.png` (1130x206). Combined reference/implementation input:
`risk-comparison.png`, generated from the native-size regions in
`risk-comparison.html`. Source component crop begins at y=208; implementation
crop is x=105,y=436. No scaling is applied inside the comparison HTML. The
source clips the tax panel and is not a complete viewport, so horizontal panel
proportions cannot be compared as exact full-screen geometry. The group boundary
and explicit field labels are the requested differences, not fidelity defects.

Fidelity surfaces reviewed against that combined input:
- Typography: existing Workbench font, 14px panel headings, 11px amber risk name
  and navy code metadata, 13px remarks. No external font or asset introduced.
- Layout: each assignment is a separate list item with 14px padding, 10px radius,
  1px border and 12px gap. Header groups the risk name and code; a subtle divider
  separates labelled remarks. Multiple risks are not merged into one bubble.
- Tokens: existing white panels, neutral #d7e0e8 border/#f8fafc background,
  amber risk pill and navy/pale-blue code label. No red error styling or new icons.
- Assets/image quality: no product raster assets. These are native UI captures;
  the reference/desktop captures have different crops, explicitly documented.
- Copy: `Risk code: R5/R7` replaces `Catalogue`; empty/blank remarks show
  `Remarks` / `None recorded`. Actual remarks retain line breaks and escape as
  React text. Missing codes are explicitly labelled; native GUIDs are not
  substituted for a user-facing code. Risk classifications/data remain unchanged.

Browser acceptance: verified R5/R7 labels and empty remarks, plus a second real
profile with two independently enclosed AML cards and one tax card. At 390x844,
the panels stack; card client/content widths both 197px, so there is no horizontal
card overflow. Long names/codes wrap and remarks preserve whitespace. Browser
error log empty. Source tests20/build/contract/SHA384 pass. Only mfe-cdb was
replaced; all43 unrelated containers preserved. No unresolved P0/P1/P2 findings.

No visual-fix iteration was needed after the first rendered card comparison.
Capture-region alignment was corrected before comparison; this was evidence
normalization rather than a product fix. No remaining P3 follow-up is required.
