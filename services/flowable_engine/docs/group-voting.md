# Base group voting

## Authoring threshold bounds (2026-10-22)

The editor checks each whole-number threshold against the selected group's current
member count (and maximum100), with an inline error and dynamic input maximum.
It reads selected-group metadata independently of search/paging. Validate/Publish
re-resolve current distinct membership and reject either threshold above the count;
unavailable membership blocks validation. Draft values are retained for correction,
never clamped automatically. Existing published versions and active snapshots are
unchanged. Creator/directory/availability exclusions and deadlock checks still run
at execution, so authoring validation does not guarantee all members can vote later.
No Graph/Case reads, schema or new polling. Release Workflow Service then frontend.

2026-10-22 extension: new selections search current RBAC groups using stable
`rbac-UUID` IDs and live enabled membership. Published `local-*` references retain
their existing catalog; active stage snapshots and explicit blocked-stage recovery
rules remain. Committed task/audit events invalidate Cases progress, with a 60s
pending/blocked fallback and no terminal-stage refresh. See
[RBAC/live integration](workflow-cases-live-rbac.md) and ADR-021. Local-only wording
below describes the earlier base release.

For a business-facing walkthrough, decision examples and a clearly separated
future wishlist, see [Multiple-instance approval: current behaviour and wishlist](multi-instance-approval-guide-and-wishlist.md).

Cases displays Approvers, Approval in progress and Awaiting approval. All viewers
retain progress; Case approval forms and quick actions show only the current
assigned approver's tasks, using canVote (or canApprove for ordinary tasks).
Task canApprove adds no database/directory work and is not command authority.

Phase 1/2 extension, 2026-10-19. Escalation is deferred.

In an Approval task select **Group voting**, a Workbench RBAC group,
**Approvals required** and **Rejections required**. Existing local references resolve
against the operator-managed list of Entra identities. Local group membership
grants no Workbench role or access.

At stage entry Workflow Service reads the original creator through Case API's
existing case read contract, using the native root CASE reference and matching
case number. Payload variables, retry actors and browser-approvedBy cannot supply
this identity. Reusable children use the same root. Group voting accepts a verified
Entra creator or a service creator on the operator-maintained list below.
Ordinary API/test starts pause at a voting step.

Enabled directory members are snapshotted and the creator is excluded from both
approval and rejection. Flowable creates one native parallel multi-instance task
per eligible member. Each assigned person can vote once with an optional comment
of up to 2000 characters. Workflow Service independently validates the Entra token
and assigned voter on every decision. Claim, reassignment and availability
delegation cannot replace voting members.

The first threshold reached wins and cancels remaining tasks. With five voters
and thresholds 2/2, one approval and one rejection leave the stage pending; the
next approval approves, or the next rejection rejects. Only the aggregate stage
outcome sets `approved`, preserving BPMN gateway and reusable output mappings.
Individual votes do not overwrite shared process results.

Both thresholds must be positive, at most 100, and attainable. Their sum must be
at most eligible population + 1, so all votes cannot be exhausted without an
outcome. Two voters can use 2/1, but 2/2 would permit a deadlock. If one of two
members created the case, only one voter remains: a two-approval policy pauses.

Insufficient voters, unverifiable group/creator/directory or deadlocking settings
produce a non-voting wait task and visible **Paused** stage. Empty groups never
auto-complete, thresholds never decrease and no substitute is selected. This
base has no automatic resume, escalation or policy-owner notification. The
explicit supervisor recovery extension below can resume a corrected paused group.
Never edit engine tables.
Group changes affect future stage snapshots only; account availability is checked
again when voting. Reminders on voting tasks are rejected at publication until
stage-aware reminder behavior is supported. Normal single approvals and any-one
candidate-group queues retain their existing behavior.

## Supervisor recovery (2026-10-21)

Cases / Review approval offers **Change approval group** to verified Entra sup
users for a paused voting task. Select a configured group and enter a reason.
Selecting the same group is allowed after operator membership correction/reload.
Original approval/rejection thresholds stay fixed. Root CASE creator exclusion,
directory eligibility and deadlock checks are repeated. Insufficient/unverifiable
groups are rejected without changing the paused stage.

The command locks the stage and verifies expected ID, exact active placeholder
and zero votes. Only that blocked member snapshot is replaced; existing execution
audit stores GROUP_VOTING_GROUP_CHANGED with actor/reason/full before and after
snapshots. Public native MI add creates all voters before delete(false) removes
the placeholder, without an approval/completion. Snapshot/status/engine/audit
commit together or roll back together. Active/decided memberships, votes,
ordinary approval assignees, published BPMN, other cases and future invocations
remain unchanged. The app sup role is not a new organisational hierarchy policy.
No schema/new ledger/automatic escalation or background recovery is introduced.
Release Source Workflow Service then mfe-cases only using the existing no-op
migration gate and all saved mounts/auth overlays.

## Local setup

Create ignored `.local/group-voting/groups.json` with a JSON array. Each entry has
`id` (for example `local-test`), `name`, and `members` (distinct canonical
`entra-<tenant UUID>-<user UUID>` strings). Names/emails are not identity keys.
At most 100 groups with 100 members each are accepted. The requested two-person
test group is stored only in the ignored local file, never in image/source/cloud
values.

Add `deployment/compose.group-voting.local.yml` to all **existing live** Compose
files, retaining publisher, delegation and credential overlays. It sets
`APPROVAL_GROUPS_FILE=file:/run/config/approval-groups/groups.json` and mounts the
file read-only. Configuration is validated/read at startup, so edits need a
Workflow Service restart. Empty/unset configuration exposes an empty catalog.
Existing validated Entra authentication configuration must be enabled. Local
groups neither provision Entra security groups nor implement RBAC.

## Trusted service case creators

Case creator lookup always uses Case API's private `/api/v1/internal/cases/{id}`
route with service credentials, and deployments require a Workbench Gateway URL (`WORKBENCH_RBAC_URL`). Rejecting `service:*` actors on Case API's
public create route remains a Case API follow-up.

Set `TRUSTED_CASE_CREATORS_FILE` (`trusted-case-creators.file`) to a filesystem
path or `file:` URI. Workflow Service resolves the path at startup and fails to
start if it cannot resolve a nonblank path. A blank setting supplies an empty
list. The PIF configuration contains the service identity below.

```json
["service:pif-service"]
```

The file can be up to 16 KB and the array accepts at most 50 strings. Each
must match `service:[a-z0-9][a-z0-9-]{0,79}`. A missing, unreadable, oversized,
or invalid file provides an empty list. Workflow Service logs the path and
reason when it first observes a file failure or the failure reason changes.

Each approval eligibility check for a service creator reads and validates the
file. Edits take effect at the next check without a restart. This applies to
group voting and to single approvals and reviews on both completion routes.
A listed service creator passes eligibility after Case API returns the
original creator for the matching case number. No voter is excluded for that
service identity. Group voting continues to block `local-…` creators.

The user agreed on 2026-11-23 that the PIF order sender may approve if otherwise
eligible, since Case API records the service identity as the creator. Choose
PIF approval groups with that rule in mind. The list trusts the service across
its request types. Adding another Case API create grant for `pif-service`
extends this behavior to the granted request type.

To recover an existing blocked stage after adding its creator, a verified
supervisor uses **Change approval group** and can select the same group. The
command rechecks creator and member eligibility. Pending voting stages retain
their recorded voter snapshots.

For local Compose, put the JSON in ignored
`.local/trusted-service-account-list/Trusted_Service_Account_List.json` and add
`deployment/compose.trusted-service-account-list.local.yml` to the existing overlays.
The overlay mounts the containing directory read-only. For Kubernetes, put
`Trusted_Service_Account_List.json` in the ConfigMap `trusted-service-account-list`,
mounted read-only as a directory at `/run/config/trusted-service-account-list/`, with
`TRUSTED_CASE_CREATORS_FILE` pointing to the projected file. Omit `subPath`,
which prevents projected updates. Edits become visible after Kubernetes
projects them and the next eligibility check runs.

## Contracts and persistence

- `GET /api/v1/approval-groups`: local catalog.
- `GET /api/v1/process-instances/{id}/group-voting`: root-case stage snapshots,
  member decisions, counts, paused reason and final outcomes, including history.
- Task reads add optional `groupVoting`. `canVote` requires a matching validated
  Entra identity; unauthenticated internal reads remain compatible with actions
  disabled. All decisions independently reauthorize the caller.

V17 adds application stage/member snapshots and votes; PostgreSQL V18 rejects
vote updates, deletes and truncation. Stage-row locks serialize competing votes.
Vote, aggregate, native completion/cancellation and execution audit share one
transaction; downstream failure rolls all of them back. Duplicate/late decisions
cannot count twice. Each native multi-instance invocation has its own stage.
Flowable APIs/history remain the engine boundary; there is no ACT_* or Case API
database access.

Cases shows threshold totals and per-stage progress. A partial rejection is not
a stage rejection; canceled tasks show No longer required. Creator/other viewers
see progress without approval controls. Designer settings stay in canonical BPMN and
compile at publication; existing published versions and running pins are intact.

## Release and runtime impact

Build/test Workflow Service, run **tools.MigrateApplication from the release image
before replacement**, then release Workbench frontend and Cases MFE through the
DEV helper. Serving Flyway stays disabled. No Case API, Java gateway, shared
Notification or infrastructure source deployment is needed. Retain rollback
images and additive schemas on rollback.

Runtime impact: gated V17/V18 migration and optional read-only config mount. The
new read uses existing Case API and Graph dependencies with bounded requests and
a 15-second between-request directory snapshot budget. No new host, port, queue,
scheduler, role or browser secret. EKS deliberately receives no local test group;
cloud group provisioning and signed-in multi-account acceptance require separate
evidence. See ADR-019.
