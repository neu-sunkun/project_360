# CDB MFE

Risk dropdowns offer active types only. Existing inactive assignments remain
readable outside the dropdown and are retained unless explicitly replaced or
removed. Individual and Joint account views display the recorded Young investor
declaration under Due diligence, including Yes, No and Not recorded. The neutral
CDB record badge identifies the record; it does not imply an outstanding review.

CDB provides a live workspace at `/clients/inhouse-systems/cdb`.
It retains the account-type selector and existing controls from the saved preview,
with PDPA/RWS navy header, teal active navigation and compact white panel styling.
The tabs are Account List, Create Record, Reports and View History Log. Their
internal keys, navigation guards and operations are unchanged. All six account families use real
server-filtered/paged records through the injected host client and owning
cdb_service. Separate AML/tax panels and ID-derived Multiple accounts are included.
Report previews and native audit snapshots are read-only. Accounts-list export
and Advanced search remain absent. Reports has Export beside Preview report,
enabled only after the current preview succeeds. Create/Edit are enabled only by the owning service's
matching LIVE_OPERATIONS contract. There is no sample-data fallback on API failure.
PDPA and RWS remain in `mfe-inhousesystems` with their existing boundaries.

Client 360 links use `/{type}/record/{nativeUuid}` or
`/{type}/create/{goldAccountId}` below the CDB base path. The former opens the
native profile, and the latter opens Create Record and revalidates the selected
GOLD account through the owning service. Links do not save anything. Existing
identity locks, audit-note requirements and dirty-navigation guards remain active.
Invalid links display a clear error rather than populating an invented identity.

Each assigned AML/tax risk is displayed as one rounded card containing the risk
name, explicit Risk code and labelled Remarks. Blank remarks say None recorded;
the absence of remarks is never presented as absence of the assignment. Native
assignment IDs and account/person scopes remain unchanged. Cards wrap in narrow
panels and multiple assignments retain separate visible boundaries.

Module key `cdb` has its own contract-v1 manifest and lifecycle. The shell's
existing longest-path selection mounts it at the same CDB URL, independently of
the Regulatory Services chooser. The chooser links to it; it does not import or
bundle CDB source. Assets use `/ui/cdb` locally and `/modules/cdb` in the existing
cloud init-copy model. Package source, React and dependencies are self-contained.

The list has submitted text search, immediate independent AML/tax classification filters and paging. Changing either risk filter preserves the submitted search, resets to page one and cancels superseded reads. Classifications reflect the imported high-risk flags (true=High, false=Standard, null=Not recorded), not a new risk calculation. Linked risk assignments are independent records and can be absent from the non-exhaustive source dump.
Account detail retains the list state on return and supports nested related-account
browsing. Separate AML/CFT and tax assignments follow the selected assessment
subject. Multiple accounts derives matches by exact normalized legal-subject ID
across all eligible native account roots, excluding the current record and deduplicating by
account ID. Joint holders and DA applicants match independently. Associated
directors, authorised people and trustees do not establish account ownership.
Missing/placeholder/masked IDs never group. No relationship table is required.

Joint account-level assessments are an additional subject, independent of either
holder. They map to `joint.account_risk_assessment` and
`joint.account_tax_risk_assessment`; holder subjects map to the corresponding
`joint.holder_*` tables. Company/individual account subjects, corporate persons,
third-party authorisations, trustees and DA applicants/company/people each retain
their existing native assessment scope and separate AML/tax assignment IDs.

Static fields use GOLD-first owning-service views with per-field provenance.
Necessary unmatched associated-person/DA fallbacks and manual clears are preserved.
No direct database access, credentials or dump records belong in the browser bundle.
Synthetic helper-test fixtures live outside src and are excluded from the artifact.
No relationship table is used for ID-derived matches.
The view supports ordinary profile/holder data, corporate persons and appointments,
business countries/former names/shareholding units, third-party authorisation,
repeating emails and directed relationships, trustee employment/contact/address,
DA source-number components, separate risk subjects and audit snapshot inspection.
Unknown source shareholding units are displayed explicitly and never assumed to
be percentages. DA number components do not imply trading-account membership.

The record editor uses only the injected host API client through gateway /api/cdb.
It never calls the service or database directly. Create selects an existing GOLD
account; joint holders are derived from its verified membership. DA creation retains
three textual number components and the chosen individual/corporate branch.
Existing account/person identities and links are locked. Editable declarations,
associated people, AML/tax assignments and supporting records use the service's fixed
field/reference contract. Approved static fallbacks offer Keep current, explicit
Manual override (including clear), and Use GOLD again. GOLD stays read-only.
Every save requires an audit note. Stale edits remain in the form for explicit reload;
dirty navigation requires confirmation. Saving blocks navigation. Uncertain outcomes
retain the original command and lock editing until Check save status or Retry same
save resolves the idempotent command. No customer form data enters browser storage.

Create/edit keeps the CDB heading, account-type selector and Account List/Create Record/
Reports/View History Log navigation visible. Switching away from an unsaved form asks before discarding;
all workspace navigation is disabled while saving or resolving an uncertain outcome.
GOLD account/person/dealer and CDB account reference lookups share one autocomplete:
three trimmed characters, 300ms debounce, cancelled superseded requests and stale
response suppression. Suggestions support arrow keys, Enter and Escape; no search
button is required. All requests still use the injected gateway client.
Lookups match literal prefixes; numeric account input searches account numbers
only, preserving leading zeros. Ordinary account-list text search is unchanged.

Individual, Joint and Corporate creation send their account type with account
suggestions and previews. The owning service filters GOLD categories. Other
families keep their existing search scope. Selected GOLD account/member details
are shown read-only; root static controls use the owning service's effective
preview without adding static copies to save commands. Changing the account
clears prior root static override intent. Manual entry still requires an explicit
source choice. The user-approved registered-address mapping uses GOLD's mailing
address, postal code, state and country through the shared static resolver, for
both create previews and saved profiles. Default fields remain locked; manual
overrides and clears stay explicit. Fields without source data say Not available
in GOLD. Incorporation country is never inferred from the mailing address.

Report export uses injected `/exports` calls through the gateway and reusable
export service. Only the preview's canonical filters/cutoff are submitted, so the
Excel exports include all matching account groups rather than the visible page.
Accounts, Changes and Field changes sheets keep summaries and before/after details
separate. Downloads use the server-reported format; older CSV jobs remain readable.
Reports
show one row per native account, with expandable risk/person changes, before/after
business values, audit notes and audit references. Counts and paging use accounts;
the default subject includes both account and linked people. History Log groups
accounts in the same way; View original audit event retains event-level inspection
and native before/after snapshots. Current GOLD labels are identified as live reference data.
Changing filters or
account type invalidates export readiness. Queue progress, cancellation, automatic
download and download retry use existing export ownership/expiry semantics. No
CSV generation, service URLs or database access is added to the browser.

CDB export completion notifications open `/{type}/reports/exports/{jobUuid}`
within this MFE. The owning export is retrieved through the host's authenticated
gateway client, with a Download CSV action. Opening the link neither creates a
new export nor starts a download; expired/inaccessible jobs show a clear message.

Each create screen explains the minimum record requirements. Required-to-save fields
are marked with *, including the selected account, manual ID/full name and required
fields within added rows. Optional sections can remain empty. Third-party creation
starts in People and explains that its account is selected from GOLD, while an
authorised person can be entered manually if absent from GOLD. DA guidance follows
the individual/company branch. A save attempt lists missing details across all
sections instead of hiding requirements in inactive tabs. Audit-note guidance shows
the actual 3–2,000 character limit, example and count; no word-count rule is invented.
Small keyboard-accessible help buttons explain conditional fields, risk flags and
auditing without adding permanent paragraphs beside every input.

Validate on Node26.13.0 with `npm test`, `npm run build`, `npm run test:contract`
and `npm run test:artifact`. The existing contract-v1 self-contained artifact,
identity, SHA384 manifest, host lifecycle and API allowlist are unchanged.
Local Docker release uses `local-deployment/deploy-local.ps1`; local branch names do
not restrict releases. Revision consistency, selected-service boundaries,
health, rollback and configuration preservation checks still apply.


