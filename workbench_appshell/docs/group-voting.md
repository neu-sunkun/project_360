# Base group voting

Cases list/detail display one **Approval group - group name** heading per stage,
with a single Approvers label and stacked current approver names. Separate
stages using the same group remain separate. Only presentation is consolidated;
each voter still has an individual task, identity and decision. Completed tasks
leave the current assignment list; recorded decisions remain in progress/history.

Progress uses Approval in progress and Awaiting approval. Case approval forms
and quick actions show only tasks the server identifies as actionable for the
current assigned approver (group canVote, ordinary canApprove). Other viewers
retain the complete progress/assignment view; missing old ordinary capabilities
hide actions. Source command authorization remains independent. No new polling.

## Paused-group correction (2026-10-21)

Cases / Review approval shows the saved group and Paused reason. Verified Entra
supervisors see **Change approval group** only with Source canChangeGroup=true.
Open to load configured groups, select one and enter a reason. The same group
can be selected after its membership has been corrected/reloaded. Thresholds
stay fixed. Source rechecks creator exclusion, directory, eligible count and
deadlock prevention. Invalid replacements leave the case paused. Source audits
full old/new snapshots and reason with native voter creation in one transaction.
Active/decided groups and ordinary approval assignees remain read-only.

The form uses scoped TanStack Query, explicit form buttons and safe errors; no
new dependency/polling. Missing capabilities hide editing. Release Workflow
Service then mfe-cases only, preserving migration gate/overlays/LAN/rollback.
No schema/platform change or automatic escalation. This supersedes the base
release's lack of an explicit blocked-stage resume command.

Source Workflow Service owns policy, member snapshots, native parallel
multi-instance tasks, append-only votes and validated Entra voter authorization.
Its docs/group-voting.md and ADR-019 describe persistence, configuration and
limitations. This is a Phase 1/2 extension; RBAC groups and escalation are deferred.

Select an Approval task, **Group voting**, the locally configured approval group,
then **Approvals required** and **Rejections required**. The first threshold reached
decides the stage and cancels remaining tasks. Creator exclusion is mandatory.
Group voting hides ordinary assignee/candidate controls and parent assignment
overrides; positive integer thresholds and unsupported reminders are validated.
Published viewers preserve the exact saved settings.

The initial local group contains the two operator-selected real Entra accounts,
configured only in Source's ignored runtime file. It grants no application role.
With two eligible members, 2 approvals/1 rejection is valid. If either created
the case, one eligible member remains and the two-approval stage pauses. Configure
1/1 to test with that creator, or create a case as another authorized user for
the 2/1 test. Neither threshold is silently reduced. A 2/2 split policy with two
voters is blocked because it can exhaust all votes without an outcome.

Case detail weights required approvals by threshold and shows per-stage counts,
member decisions and Paused reasons. A partial rejection does not reject a case.
Outstanding tasks after an outcome show No longer required. Vote buttons depend
on server `groupVoting.canVote`; only the validated assigned Entra voter may act.
The creator and other viewers can see progress with actions disabled. Direct list
actions also respect canVote. Generic API/test starts cannot supply a creator and
pause if they reach group voting.

The local catalog and progress use scoped TanStack Query clients, cancellation and
visible-tab refresh. New task metadata is optional. Missing old progress endpoints
return a compatible empty list; other failures leave totals unresolved. Existing
normal task behavior and route-aware case totals are retained.

Build Source Workflow Service, gate V17/V18 through tools.MigrateApplication,
then deploy frontend + mfe-cases with local-deployment/deploy-local.ps1. Retain local
LAN/TLS/registry, publisher and authentication configuration and rollback images.
No Case API, Java gateway or shared Notification source deployment is required.
UI has no additional platform configuration; Source needs its additive migrations
and optional read-only group file. No escalation, reminders, delegation,
policy-owner alerts are included. Paused stages require the explicit supervisor
correction above or remain paused; no automatic recovery changes their group.
## LOCAL RBAC choices (2026-10-22)

New selections use only active LOCAL-source RBAC groups created in Access Rights,
with rbac-UUID IDs. Search/paging are filtered by the gateway before LIMIT/OFFSET.
Saved Entra/legacy local-* references remain compatible; existing snapshots are
unchanged. New choices also require enabled, non-suspended/non-deleted members;
empty groups stay in Access Rights until membership is configured. Existing
runtime eligibility/creator exclusion/member bound and thresholds still apply.
No groups, members or role grants are created automatically. Release gateway then
frontend+mfe-cases; no schema/platform or Workflow Service replacement.

## Authoring threshold validation (2026-10-22)

Both whole-number thresholds are bounded by the selected group's current distinct
member count (and100 maximum). The editor requests id/name/memberCount for that
selection separately from catalogue search/paging and displays inline errors and
input maxima. It never changes the author's values automatically. Drafts can be
saved for correction; server Validate/Publish independently rechecks membership.
Unknown/unavailable groups fail validation. Runtime creator/directory exclusions
can still reduce voters and pause the step; fixed snapshots/deadlock rules remain.
Release Source Workflow Service then frontend only; no schema/platform/new polling.
