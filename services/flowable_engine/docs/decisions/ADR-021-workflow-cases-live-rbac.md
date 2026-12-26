# ADR-021: Scoped Workflow/Cases RBAC and durable live invalidations

Status: implemented and locally deployed after explicit scoped rollout approval
on 2026-10-22. PDPA remains deferred; default deployment gates are retained.

The local group catalog and short refresh loops no longer meet the requested
managed-group selection and case visibility rules. A browser role or an SSE
subscription must never authorize a case or delegated action.

Use a private read-only gateway RBAC lookup, keeping the directory/policy database
owned there. Workflow verifies Entra identity independently and uses current RBAC
superadmin. Case API applies creator/current-action scope before SQL paging and on
direct subresources. Private key-authenticated service projection stays separate
from user visibility. Preserve immutable voting snapshots and published local
group references. Record and revalidate the department-only delegation exception.
The approved 2026-10-22 selection refinement exposes only active LOCAL RBAC
groups with enabled members for new choices, managed in Access Rights. Filter
positive member counts before paging/search. Keep saved Entra/legacy local
IDs and fixed snapshots executable; do not rewrite published definitions or infer
application-role grants from approval-group membership. No schema/purpose flag.

Capture changes in a V21 application outbox within the domain transaction. Use a
separate in-app RabbitMQ exchange/queues and per-replica live fanout, followed by
authorized SSE invalidations and normal REST reads. Prefer post-commit wakeups;
retain 60-second durable recovery and expiry checks. Existing email delivery and
Flowable recovery remain separate. No shared Notification app changes.

Pure browser polling was rejected as the primary update path because it repeats
unchanged reads. In-memory-only publishing was rejected because rollback/restart
would lose or leak updates. Cross-service RBAC SQL was rejected because it would
duplicate policy ownership. Global operational authorization changes are outside
the requested Cases scope.

Consequences: V21 and new broker credentials/egress are required. Reconnection and
duplicates are expected; durable state, receipts and idempotent projection are
authoritative. Shared inbox must be available before activating the clients.
See [implementation and rollout](../workflow-cases-live-rbac.md).
