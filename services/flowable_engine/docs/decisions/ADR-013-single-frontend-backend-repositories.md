# ADR-013: Single frontend application and separate backend repository

- Date: 2026-10-07
- Status: Proposed migration; user-requested target, implementation pending
- Scope: Workbench/Workflow product packaging and frontend composition

## Context

Source currently owns Workflow Service and Case API, while the sibling Workbench
checkout combines the shell, independently deployed manifest-backed UI apps and
Express gateway. The user requests one frontend repository and one backend
repository with no MFE. The current custom manifest loader is runtime MFE even
without the Module Federation plugin.

## Proposed decision

Create one React frontend application with feature folders, a shared dependency
set, root, router, authentication context and API client. Features use local imports
and may use application-local lazy chunks; all ship in one frontend release.
Remove independent manifest/mount/remote deployment boundaries after verified parity.

Use Source as the backend base and move the full Workbench Express gateway and
confirmed retained Workbench backend services into it. Preserve Workflow Service,
Case API and other services as independently buildable/deployable components with
their own domain/data ownership. The browser continues through the authenticated
gateway with stable API prefixes. Separate repositories may share one public origin.

Shared Notification remains independently owned outside these two product
repositories unless its ownership is explicitly broadened. No Flowable table access,
business ownership, numbering, version pinning or messaging contract changes follow
from this split.

## Consequences and adoption

Frontend features lose independent deployment; frontend releases become simpler
but require testing the combined application. React/auth dependency reconciliation
and replacing Shadow DOM CSS isolation are explicit migration work. Backend
independent builds and API compatibility remain required.

See [migration analysis](../frontend-backend-repository-split.md) for evidence,
transfer scope, stages, cutover, rollback and acceptance gates. Current MFE ADRs
remain accurate descriptions of the running implementation until cutover; this
proposal does not claim they are already superseded. Phase 1/2 status is unchanged.
