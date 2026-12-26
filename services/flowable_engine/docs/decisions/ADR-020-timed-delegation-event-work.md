# ADR-020: Timed delegation and event-driven background work

Date: 2026-10-21. Status: accepted.

## Amendment: current-minute start (2026-10-21)

The UI defaults new timed windows to the current Singapore minute and one minute
later. Accept a new start in the current whole minute, rejecting earlier minutes
and dates. Repeat validation after directory checks/participant locks before
insert to reject a window that became stale. Active-period edit/expiry guards,
whole-minute payloads and exact end-exclusive authority remain unchanged. This
adds no migration, platform setting, background work or external dependency.

## Context

Availability needs date and time. Repeated15-second processing of unchanged tasks
creates operational writes and Entra requests in the EKS/RDS deployment, despite
not creating a business audit record. Recovery audit must remain distinguishable
from an assignment. Expiry authority must not depend on background latency.

## Decision

Use TIMESTAMPTZ start/end fields and all_day; Singapore is the supported display
zone. Start inclusive/end exclusive; reject real interval overlaps. Convert old
whole-day periods explicitly through Asia/Singapore without rewriting old audits.
Keep date fields and a migration compatibility trigger for old all-day writers.
An old client cannot silently change dates on an exact-time period. Exact creation
is gated until every serving replica supports V19/V20. Date-only runtime rollback
after timed records exist is unsafe even though the schema is additive.

Use existing transactional Flowable task intents and period-change scheduling.
Queue generations prevent events from being lost while their receipt is leased.
One after-commit executor wakeup accelerates processing; durable pending work,
expired leases and due period boundaries are rechecked every60 seconds. All native
engine access is through public APIs. Discovery pages are read in one snapshot
before workers change assignments. Local date/cancellation checks do not call
Entra; stable assignments do not generate periodic work. Required new/changed cover
and delegated decisions retain directory checks. Recheck expiry after Graph calls.
Permanent eligibility failure needs correction; transient failures retain retries.

Hourly bounded cleanup removes DONE work after24h from completion, configurable
within1–720h. Pending receipts and immutable business audits are not purged.
Historical completed receipts without a completion timestamp retain a full day
after migration. Hikari sessions display timestamps using Asia/Singapore; no global
RDS role/parameter change. Timestamp instants remain unshifted. New audit snapshot
timestamp strings retain +08:00; external viewers set their own session zone.

## Consequences and release

No EventBridge, Lambda, new queue service, public endpoint or permanent pod. EKS
keeps a bounded local wakeup executor; RDS remains durable. Due queries and real
changes still consume resources; no fixed cost reduction is claimed. Task return
usually follows within a minute plus processing/retry delay; authority expires
at the precise time on every action. A large period transition enumerates its
task pages in one snapshot and must be monitored for transaction duration.

Run common V19 and PostgreSQL V20 in the existing explicit migration gate. Keep
the PostgreSQL compatibility trigger/partial index vendor-specific so H2 reminder
regressions retain their supported test database. Drain old writers for local
cutover; cloud timed capability stays off until the serving rollout completes.
Release Workflow Service then independent Delegation UI1.1.0, preserving overlays,
publisher/credential mounts and Entra authentication. No Case API/gateway/shared
Notification replacement. Keep a time-capable rollback image after enabling times.
