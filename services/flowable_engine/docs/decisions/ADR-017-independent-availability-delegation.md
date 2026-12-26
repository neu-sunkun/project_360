# ADR-017: Independent availability and delegation

## Amendment: colleague period list for all users (2026-10-26)

All authenticated users with Delegation access may read colleagues' unavailable
periods in their exact current nonempty Entra department through the existing
paged department endpoint, with no reviewer role required. Exclude self and apply
current directory-derived owner scope before SQL count/filter/order/paging. The
legacy department=true list shares the same rule; caller owner/department fields
cannot broaden it. Missing or unverified department/directory evidence fails closed.
This supersedes only the reviewer restriction on the aggregate period table.
Cross-owner audit/export, individual-owner metadata/attention, user search,
incoming-cover scope and individual-owner live subscriptions remain under the
existing reviewer policy. Persisted-owner-only create/edit/cancel remains mandatory.
Normal UI users see the same read-only table/filter/paging, with no management
commands. Keep current refresh mechanisms and old-server denial/error handling.
No new API shape, schema, dependency, configuration, timer or platform resource.
Release Workflow Service with existing migration/overlay guards then delegation1.3.3.

## Amendment: owner-managed periods and department reads (2026-10-22)

Supersede cross-user supervisor create/edit/cancel and global period evidence
reads. Only the authenticated stored owner may change a period. Supervisor/HOD/
superadmin can read another owner's periods only in their current exact nonempty
Entra department. Apply scope before directory paging and SQL audit/covering
counts/paging, including direct routes and live feed revalidation. Normal users
read only their own period evidence; preserve immutable history internally.
No caller ownerId, administrative reason or role bypasses ownership. Existing
superadmin cross-department nominee eligibility remains separate. UI department
view is read-only, attention exposes read failures/staleness, and native modality
blocks mouse/keyboard interruption throughout writes and refresh. No new schema,
host, configuration or background work. Workflow Service then DEV delegation
release with existing gate/overlays; no platform impact.

## Amendment: pending-task audit display (2026-10-21)

The user selected currently pending tasks including Needs attention. Public audit
list/CSV therefore resolve authorized task IDs through public active TaskService
queries in batches of 200, then restrict counts/order/paging within read-only
REPEATABLE_READ. Do not equate an old ACTIVE event/transfer with a live task.
Configuration-only/inactive-task events stay in immutable storage and internal
historical reads; no public full-history bypass is added. Preserve snapshots,
authorization, existing order and CSV fields. No schema or platform impact.

Date: 2026-10-16. Status: accepted for the initial delivery.

## Amendment: verification recovery is not assignment (2026-10-20)

Directory/eligibility failures can pause authority without removing an assigned
delegate. Match current and recorded task/rule/period/owner/delegate after full
revalidation under existing participant locks. ACTIVE remains silent;
NEEDS_ATTENTION restores ACTIVE and appends TASK_COVER_VERIFIED / SUCCEEDED once
per recovery with unchanged assignment evidence. Do not call engine setAssignee
or emit another assignment audit/execution event/alert. Preserve genuine initial
assignment, explicit reassignment, test exclusion and decision-time checks.
Retain all historical audit rows. Existing transactions, leases and tables suffice;
no schema/platform change or UI release is needed.

## Amendment: status-priority audit ordering (2026-10-20)

Sort globally before paging by Singapore day descending, explicit native case
presence, business status priority, then time/id descending. Classify only the
days intersecting the authorized page, batch public history lookups and reuse
context per request. A read-only repeatable-read transaction preserves consistency
without new storage, raw engine-table joins or business-key guesses. UI/CSV use
Status wording while wire outcome remains compatible. No schema/platform change.

## Amendment: readable audit detail (2026-10-20)

Keep all technical identities and before/after snapshots in append-only storage,
while the standard detail card shows only original/delegate names, configured
period and task name. Project historical period dates from the latest same-period
lifecycle snapshot at/before the event after authorized paging; never relabel old
events from mutable current schedules. Optional JSON fields tolerate independent
rollout/rollback. Existing CSV/storage/auth/indexes suffice; no migration/platform
change or gateway/Notification ownership change.

## Amendment: exclude workflow tests (2026-10-20)

Native root TEST origin excludes a task from automatic cover before Graph calls,
including reusable children. Record a deduplicated immutable skip per task/period
under the existing owner lock. Return pending legacy automatic cover only while
its recorded assignment still matches; retain explicit reassignment and all
history. Audit/CSV project native origin and CASE-only case number after existing
authorization/paging, without guessing from business-key format. Existing tables,
indexes, authentication and service boundaries suffice; no migration/config.

Historical EKS key-channel implementation (superseded for delegation by ADR-018 on 2026-10-19): reuse the existing execution-recovery gateway credential via
the shared workflow-execution-recovery Secret; never store its value in Git or
regenerate it implicitly. Explicit-context provisioning refuses a conflicting
Secret. Helm gates serving replacement with separate application/watch migration
Jobs. See docs/delegation-eks-trust.md for operational steps and remaining publisher
requirements. No live EKS rollout is implied by checked-in configuration.

## Context

Internal Workbench staff need to record absence even without current tasks. Delegation must release independently from Cases and the shell, cover existing/future assignments and provide retrievable evidence. RBAC and pending task counts do not form a responsibility catalogue.

## Decision

Use a standalone `mfe-delegation` with its own build/deployment and host contract. Keep policy, availability, effective assignment and audit in Workflow Service, where engine assignments/decisions can be transactional. Reuse authenticated gateway identity and the personal inbox channel. The first selection policy is Singapore + exact department + selected shared transitive Entra group. Dates and cover are independent. Conflicting scopes pause safely; supervisors resolve saved cover with a reason. Expiry/cancellation is enforced at the action boundary and reconciled by leased bounded workers.

Audit is append-only, identity-rich, server-filtered and exportable, preserving original and actual actors and immutable rule snapshots. Existing engine history remains the execution source; no Case API tables or Flowable tables are queried directly.

## Alternatives and consequences

Embedding into Cases couples releases; rebuilding a shell SPA couples static releases. A separate backend service would require a new cross-service consistency boundary for every assignment and decision. This design independently releases the MFE while backend policy changes require Workflow Service release and initial integration requires gateway/shell changes. There is no RBAC responsibility inference, automatic queue claim, recursive delegate chain or automatic approval. New policy providers and responsibility catalogues can be added later without changing the absence model. Read `docs/availability-delegation.md` for contracts, limits, migration and runtime requirements.
