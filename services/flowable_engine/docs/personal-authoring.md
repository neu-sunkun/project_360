# Personal workflow and decision drafts

## Catalogue live refresh (2026-11-04)

The main Workflow/Decision lists now use the existing Gateway authoring feed as
well as open authoring/review pages. Public definition metadata and the current
owner's summaries refresh together after saved/submitted/published changes.
Publisher-only catalogue views do not fetch editor-only owner summaries. No new
cross-owner draft visibility or list response fields are introduced. Reads retain
their existing session/role guards; only existing authoring roles open the feed.
Other permitted catalogue viewers use authorized read fallback only.

Visible lists recheck every 60 seconds if events are missed. Hidden tabs defer
refreshes and catch up on visibility. Filters, copy input and last successful
rows survive updates/failures; stale in-flight reads cannot overwrite a different
workflow-type list or swallow a later publication. This is a DEV frontend-only
release with shared Cases build/check; no backend, schema/config, broker, timer,
Secret or platform resource change. Existing editor canvas preservation remains.

## Separate Decision Table roles (2026-11-04)

WORKFLOW (MAIN/REUSABLE) uses `workflow-editor` and `workflow-publisher`.
DECISION uses `decision-editor` (Decision Editor) and `decision-publisher`
(Decision Publisher). Neither pair grants the other domain. Current verified Entra
identity, exact active session and current RBAC remain required. Superadmin alone
grants neither. Decision ownership/contributor and independent-publication checks
remain unchanged; no role assignment or content/history conversion is performed.

`GET /api/v1/authoring/access?kind=DECISION` resolves only the decision role pair
and echoes `kind`; omitted kind defaults to WORKFLOW for older clients. Every
kind-specific command, legacy decision authoring route, audit, history and XML
export independently uses that kind. Capability objects remain kind-bound in the
service layer too. Published decision catalogues for workflow configuration keep
their existing read guards. Authoring invalidations accept either role pair but
never grant global execution/operator events.

The decision frontend requires an explicit DECISION access response, with no
fallback to workflow permissions. Gateway maps each authoring module to its own
role pair for default and mounted LAN registries while preserving admin roles
and URLs. Deploy gated Workflow first, then Gateway, then frontend. Rollback to
the former backend reintroduces shared-role access and requires coordinated
authoring maintenance. No new schema/configuration/host/timer/Secret/resource.

Gateway `database/decision-authoring-roles.sql` is an explicit idempotent operator
step using `psql -v tenant_id=<existing UUID> -f database/decision-authoring-roles.sql`.
It creates only the two role definitions for that tenant, retaining existing
roles and grants. It uses the existing policy advisory lock, DATABASE audit
context/trigger and policy-version invalidation. Unknown tenants fail before any
insert; repeated execution does not advance policy version or add audit rows.
Assign the roles through Access Rights; there are no automatic user/group grants.

## Outdated drafts and explicit restart (2026-11-04)

Another publication leaves older personal XML and saved history intact. Active
drafts/submissions with a different published base display **Outdated** in the
editor, owner catalogue and publication queue. This is a derived presentation
status, not a new persisted lifecycle state. Existing server submission/publication
checks reject an outdated base. The message is: "A newer workflow version has been
published. Update to the latest version to continue."

The owner chooses **Start from latest published version** and confirms replacement.
The modal explains that unsaved edits will be lost, previous saved revisions remain
read-only in history and wanted changes must be reapplied manually. There is no
merge and no automatic canvas replacement on a background signal. Save remains
available for an editable outdated draft so current work can be retained in history
before replacement. Frozen outdated submissions can restart directly without a
withdraw command. Current submitted drafts remain frozen.

`POST /api/v1/authoring/{kind}/{definition}/mine/restart-latest` accepts `revision`
and `publishedVersion`. Existing verified Editor/owner authorization and definition
locking apply. The server rejects changed draft revisions or changed publication
pointers without mutation. It copies the exact latest **published** XML, updates
source metadata/base, clears old dependency acknowledgements/required updates and
appends `RESTARTED_FROM_PUBLISHED` as a new DRAFT revision with an audit note.
Dependency review is recalculated from the replacement content. Other drafts,
canonical preparation, published definitions and running executions are unchanged.
All earlier revisions/hashes and contributor evidence remain append-only. The
legacy `/mine/rebase` endpoint rejects acknowledgement-only clients without mutation.

Snapshots add `latestPublishedVersion`; owner summaries add `staleBase`. Both are
additive; frontend accepts older response shapes using the definition pointer.
The new frontend never falls back to the old acknowledgement-only command. Deploy
Workflow first, then frontend. Rolling backend back to acknowledgement-only behavior
requires coordinated authoring maintenance, since it reopens the previous overwrite
risk. No new migration, configuration, timer, credential, dependency, host or platform
resource is required. Keep the existing no-op migration/preflight gate and image-only
local Workflow release, then frontend with shared Cases compatibility checks.

## Submitted revision tests (2026-11-03)

The read-only publication preview places Export selected XML, Test workflow rN
and Publish selected revision beside the heading, aligned right. Testing requires
MAIN plus current workflow-publisher and superadmin; it is independent of the
owner/contributor self-publication prohibition. Reusable workflows are exercised
through a Main workflow and decisions retain their existing read-only preview.

`POST /api/v1/authoring/WORKFLOW/{definition}/drafts/{id}/revisions/{revision}/test-runs`
accepts `contentSha256`, optional `businessKey` and an object of `variables`.
Gateway remains the browser entry point. Source independently verifies Entra,
the exact current session and current roles, locks the definition and verifies
the selected submission/revision/hash before validation and native deployment.
No fallback to a published version is allowed. Reserved reusable overrides remain
forbidden. Submitted content and all canonical/published/running versions are retained.

Test deployments use a separate process key and existing native Flowable storage.
Deployment metadata identifies the immutable authoring revision and hash; it is
resolved in bounded batches with ordinary published execution mappings. Repeated
tests reuse only that exact immutable deployment, binding both source and executable
hashes so a later preparation change cannot silently reuse older executable XML.
Starts retain TEST origin,
an explicit draft/revision reference and audit evidence. Failed starts roll back
the deployment and execution together. Version 0 means unpublished draft test;
execution pages label it accordingly and do not link to a published v0. Existing
task/Case/recovery authorization and TEST behavior remain unchanged.

Withdraw submission is no longer exposed in the UI. Submitted revisions stay
read-only; unwanted submissions can be archived with saved history retained.
The older withdrawal API remains for client compatibility and audit history.

There is no new schema, configuration, origin, timer, credential or platform
resource. Release Workflow through its existing schema/preflight gate and replace
only its active kind image, preserving all pod settings/JWT/TLS/storage; then
release DEV frontend after shared Cases compatibility checks. EKS is unchanged.
After the first draft test is created, keep a Workflow image with draft-test mapping
support when rolling back UI features; an older backend cannot resolve these new
native test definitions. Before tests exist, the captured prior image is a rollback target.

Source implementation, 2026-11-02. Covers MAIN workflows, REUSABLE workflows and
DMN decisions. Frontend requests, including XML downloads and review subscriptions,
go through Workbench Gateway before the owning API. Import is not implemented.

## Permissions and independent publication

Use `workflow-editor`/`workflow-publisher` for workflows and
`decision-editor`/`decision-publisher` for Decision Tables. Users/groups are assigned
through Access Rights; role definitions alone confer no access.
Do not provision assignments or infer either permission from superadmin. Gateway
navigation adds these roles while retaining existing administrator navigation.
Navigation is not command authority: Workflow independently verifies the Entra
token, exact active gateway session and current gateway-owned RBAC on authoring
requests. Browser actor, owner and role headers are not authority.

Editors create/reopen, save, review dependencies, validate and submit their own
drafts. Submission freezes the saved revision. Withdraw before further editing.
Publishers list submitted candidates and inspect their immutable saved revisions
read-only. A publisher cannot publish a draft they own or whose recorded
contributors include their identity, even when they also hold Editor. No
superadmin bypass exists. Another publisher must publish such a draft.
Creating an untouched starting template does not make its creator an author of
another user's independent personal work. Edited legacy draft authorship is
retained when that existing content is forked.

Unsubmitted/withdrawn/archived personal content is owner-only. Publishers can read
submitted/published draft history. The server checks the selected revision, content
hash, expected base, current dependencies and validation before deployment.
Another publication leaves other users' drafts intact and marks their base stale.
Owners explicitly restart from the latest published XML before resubmission and
manually reapply wanted edits. The acknowledgement-only path is disabled.

## Storage and history

V25 adds personal drafts, immutable content revisions, contributor evidence,
system/legacy XML snapshots and publication receipts. V26 enforces at most one
active draft per definition/user with a PostgreSQL partial unique index. Existing
V14 indexes continue to enforce one canonical system draft per definition; no
published version or running pin is rewritten by migration. V27 protects new
authoring history/contributors against SQL UPDATE/DELETE on PostgreSQL.

Personal drafts have independent UUID/revision identities. Published version
numbers are allocated only under the definition publication lock. A personal
draft records its source system/version ID, source lock version and published
base. Reopening returns the same active draft, including across concurrent tabs.
Saves require the expected revision. Definition locks are short command locks;
no browser-lifetime locks are held. Payloads are capped at 2,000,000 characters,
active personal drafts at 100 per definition, and public pages at 100 records.
Publisher candidate lists and owner summaries exclude XML.

Each accepted save/review/submission/withdrawal/restart/archive/
publication captures full XML, content hash, review acknowledgements, actor,
note, state and revision in the same transaction as the changed draft and audit.
Canonical/system changes also retain XML snapshots. The migration preserves
existing unpublished content and original provenance; its initial snapshot hash
is unknown (`''`). Earlier overwritten draft content cannot be reconstructed.
Unsent browser edits are not server history; no autosave is introduced.

Publication links the submitted revision, owner, publisher, resulting version and
executable XML/hash in definition audit. Read-only preview selections and exports
also record audit events, without emitting content-change invalidations. Archived
drafts remain accessible through the owner's history selector. Definition deletion
is refused once personal history exists. The existing Copy operation continues to
use the canonical source; this change does not share another user's private draft.

## Awaiting publication (2026-11-24)

`GET /api/v1/authoring/{kind}/awaiting-publication` requires the publisher role
for `WORKFLOW` or `DECISION`. Each item gives the definition ID, current name,
type (`MAIN`, `REUSABLE`, or `DECISION`), submitted draft count, and latest
submission time. The count matches `/{kind}/{definition}/drafts`, including
the caller's own or contributed submissions. The separate publication command
still requires an independent publisher. Submit, withdraw, archive and publish
already send the `definition-change` event to the authoring live feed.

V36 stores one notification intent per submitted draft revision in the submit
transaction. V37 indexes submitted candidates in PostgreSQL. The dependency
worker delivers the alert after commit to Workbench at
`/api/notifications/internal/workflow-submissions` using the existing
`case-notifications` enablement, Workbench URL and key file. A submit captures
an intent only when that HTTP channel is configured. The worker skips submissions
that changed or were withdrawn before delivery and expires pending alerts after
seven days. A 2xx response completes delivery. HTTP 404, 408, 429, 5xx and
transport failures retry until expiry with exponential backoff capped at one
hour. Every retry reuses the same event ID. Other HTTP failures, including 400
and 413, are final. Workbench excludes the owner and up to 99 recorded
contributors from the publisher bell alert. The payload contains submission
metadata and those actor IDs. Save and withdraw create no intent.
Release this feature in order from the shared inbox to Workbench Gateway,
Workflow Service, and then the frontend.

## Dependency review and notifications

The one system draft remains a shared preparation baseline. Each Editor forks it
into their own personal record; opening does not claim or edit the system baseline.
Subsequent dependency publications never overwrite personal XML or mappings.
Each draft has independent Apply/Keep acknowledgements. Another newer publication
requires fresh review, including after submission. Withdraw/review/resubmit when
a frozen submission becomes outdated. Publication preserves explicit Keep evidence
against that exact published version.

The existing leased dependency worker also checks personal draft references, in
bounded definition batches. It marks affected personal summaries and captures an
idempotent notification intent. Personal and system alerts share the existing
monotonic review sequence. Existing brokers/inbox transport, retry lane and watch
receipts are reused; no new scheduler, credential or notification service is added.
Opening a personal workflow draft registers its current user through the existing
authenticated watch API. Subscription failures remain visible. The open editor
also rechecks on existing live invalidations, reconnect and the existing 60-second
visible-tab fallback. These checks refresh review metadata, never the live canvas.
The existing changes endpoint's `kind=authoring` scope admits current Editor/
Publisher roles, sends definition invalidations only, and rechecks role/session
on signals and the existing heartbeat. It grants no global execution/task feed.

Only published DMN/reusable/email-template changes propagate. Saving a dependency
draft does not propagate. Nested reusable publication boundaries and unsupported
dynamic references retain their existing behavior. Email discovery remains eventual.

## API and UI

New APIs are under `/api/v1/authoring`, reached through Gateway's existing Workflow
proxy prefix. `GET /access` returns current authoring capabilities. For `WORKFLOW`
or `DECISION`, `/{kind}/{definition}/mine` reads/saves the current owner's draft;
`/mine/open`, `/review`, `/validate`, `/submit`, `/restart-latest` and `/discard`
are explicit commands. `/withdraw` remains for older clients; `/rebase` now rejects
acknowledgement-only changes. `/{kind}/owned` supplies paged, owner-scoped history/list
summaries, optionally filtered by definition.

`/{kind}/{definition}/drafts` lists submitted candidates. Exact revision preview,
history, publish and export paths include the draft UUID. Preview selections use
a POST command to capture their audit event; the read-only revision GET remains
available without that event. `.../published/{version}/export` exports the exact
published authoring XML. Export returns XML/filename/hash through the gateway; the
browser downloads it locally. Nothing is written to a server filesystem.

Existing draft/open/save/review/validate URLs retain their response shapes via a
personal-draft adapter. The old publication URL cannot select a peer's exact
revision and therefore refuses publication with a useful selection message.
Release the new frontend with the backend; an older cached editor cannot bypass
independent publication. Published/runtime read contracts remain intact.

The Workflows/Decisions lists use Edit for editors and Review drafts for
publisher-only users. My draft, Drafts for publication, revision history and XML
export are available in the shared authoring screen. Read-only published version
pages also export their selected historical version.

Published catalogue entries use Open and show the latest immutable version.
Editors can choose Edit inside that view to open their personal draft. Publishers
without Editor see Review drafts instead. Draft/Needs review entries retain Edit.
The personal authoring page scrolls within the Workbench workspace, and the fixed
canvas keeps palette/properties usable. Draft actions and Fit share one row that
scrolls horizontally on narrow screens. Change reason explains which lifecycle
actions need an audit reason; Save and Validate never require one. No platform
impact: this UI correction adds no API, schema, origin or runtime configuration.

Published views retain a fixed catalogue-origin marker in their URL, so Back
returns to Workflows/Decisions when opened there, including after refresh or in a
new tab. History links keep Version history. The read-only BPMN viewer fits on
import and canvas resize, with movement/scroll disabled until + or − is chosen.
Fit restores the complete diagram and locks navigation again. Node inspection
remains available without zooming. No platform impact or new service request.
The follow-up passed 407 shared frontend tests, production build/type checking and
Cases compatibility build/check; it requires only a scoped frontend release.

## Runtime and release

Platform impact: gated V25/V26/V27 migration and increased durable history storage.
New HTTP paths stay under the existing gateway/Workflow API prefix and port; any
path-restricted gateway/network policy must allow them. Existing RBAC/session,
broker/inbox, database and Notification metadata origins are reused. There is no
new host, secret, environment variable, library, scheduler, server filesystem
write, AWS resource or Case API rollout. Existing pod resources/concurrency are
retained; candidate lists do not load XML, and publication recovery stays bounded.

Release the additive Gateway navigation change, then run Workflow's existing
separate MigrateApplication gate before replacing only its kind Deployment image,
then DEV frontend. Preserve current pod templates, Secrets, projections, TLS,
storage, overlays and rollback images. Verify the single-writer and backup gates;
do not start legacy Compose writers or rerun initial kind preparation/cutover.
The user owns role creation/assignment through Access Rights; no role provisioning
command or automatic user grant is part of this release.

Retain all history tables on rollback. Before allowing an old shared-draft editor
to write again, coordinate authoring maintenance: older code does not understand
personal drafts or independent publication. Never discard personal history to
make an old runtime appear compatible.

## Validation and local release evidence (2026-11-02)

Gateway, Workflow Service and DEV frontend were released locally. The existing
Gateway gates and separate Workflow migration gate passed after verified
database and quiescent retained-volume backups. V25/V26/V27 are applied locally.
Only affected application images were replaced. Final verification confirmed
unchanged non-image pod templates, replicas, Secrets, TLS/projections/storage,
unchanged Case API, stopped legacy writers and protected anonymous authoring
routes. The served frontend contains the new authoring feed scope.

The final UI helper probe briefly encountered Gateway readiness HTTP 503 while
Workflow was restarting. All of the helper's health/deep-link endpoints passed
after rollout; the updated UI asset was verified without another replacement.

Validation results:

- Workflow clean general suite: 250 tests, no failures, 73 skipped. The skipped
  tests require Docker-backed PostgreSQL access or PostgreSQL-only behavior.
- Final isolated PostgreSQL suite: 17 tests passed, none skipped, covering personal
  drafts, dependencies, revision conflicts, independent BPMN/DMN publication,
  immutable audit history, roles/sessions and definition-only live updates.
- Gateway clean suite: 109 tests, no failures, 11 Docker-dependent tests skipped.
- Shared frontend suite: 80 files / 393 tests passed. Host suite: 38 tests passed.
  After the final feed-scope change, all 5 personal-authoring UI tests passed again.
- Production frontend build/type checking and Cases compatibility build/check
  passed. Cases was not redeployed. Existing library chunk-size warnings remain.
- All 18 existing local service-JWT/TLS contract checks passed after final rollout.

Private backups, image/Secret/template evidence and logs remain under ignored
`.local/authoring-release-20261102/`; they contain no public release artifact.
Role creation/assignment and signed-in multi-user Editor/Publisher acceptance
remain with the user. No EKS/cloud rollout, commit or push was performed.

UI follow-up validation: 81 shared frontend test files / 403 tests passed, followed
by 9 navigation checks using both owning-service Gateway prefixes. Production
build/type checking passed. The existing frontend-only deployment helper passed
its branch/LAN/TLS/health checks; served script/styles contain the updated change
reason, combined controls and scrolling rules. Backend image/template/Secret and
single-writer checks remained healthy and unchanged. Signed-in visual verification
was blocked because computer access to Microsoft Edge was not approved; no such
visual acceptance is claimed.
