# ADR-019: Base group voting with local Entra membership

2026-10-22 refinement: authoring metadata exposes only current group member count.
The editor and server Validate/Publish reject thresholds above that count; retain
incomplete draft saves and published/running state. Runtime creator/directory
exclusions, fixed snapshots and deadlock protection remain independent. No schema
or platform change; metadata reuses the existing authenticated RBAC boundary.

- Status: Accepted for local base implementation
- Date: 2026-10-19

## Extension: explicit paused-group recovery (2026-10-21)

The user authorizes verified Entra supervisors to replace only a BLOCKED,
vote-free stage's group. Preserve both thresholds and revalidate original CASE
creator/directory. Native public MI add/delete operations, new snapshot and full
before/after execution audit share the stage-locked transaction. Active/decided
groups and votes stay immutable. This is an explicit correction, not automatic
escalation or individual reassignment. Existing audit preserves replaced evidence
without a new table/migration. Cases exposes the action via an optional server
capability; ordinary approval assignment remains read-only. Base limitations below
are historical where this explicit recovery extension supersedes them.

## Context

Any-one candidate queues cannot count distinct votes. Business users need approval
and rejection thresholds while RBAC groups and escalation are pending.

## Decision

Compile Approval task settings to native parallel Flowable multi-instance tasks.
Persist an eligible-member snapshot, append-only votes and a stage projection.
Exclude the original creator resolved through Case API HTTP, including reusable
children. Independently validated Entra identity must match the assigned voter.

Serialize votes using a PostgreSQL stage lock in the engine transaction. The first
threshold reached sets aggregate `approved` and cancels remaining native tasks.
Unattainable/deadlocking policies pause safely. No automatic escalation, vote
delegation, reminders or threshold reduction is included.

Initial groups are operator-configured local Entra identity lists stored outside
source. Membership grants no application role. A future RBAC catalog can replace
that source while preserving snapshots, uniqueness and aggregation.

## Alternatives and consequences

Shared claimed tasks cannot count people. Completed-instance counts cannot
distinguish approval/rejection; per-vote shared process variables race. These
approaches are unsuitable.

V17/V18 require a separate migration gate. Existing case read, directory and Entra
authentication contracts are reused. No Case API/gateway/Notification source
deployment is needed. Blocked-stage recovery, policy-owner alerts, escalation
authority and production group management remain future work. See
[configuration and limits](../group-voting.md).
