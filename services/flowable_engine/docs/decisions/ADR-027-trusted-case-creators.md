# ADR-027 Trusted service case creators for workflow approvals

- Status: Accepted
- Date: 2026-11-23

## Context

Case API records PIF case creators as `service:pif-service`. The PIF service
completes single approval tasks on behalf of approvers in the TR portal.
Workflow Service verifies the original creator for single approvals, reviews
and group voting.

## Decision

Allow Workflow Service operators to set `trusted-case-creators.file` through
`TRUSTED_CASE_CREATORS_FILE`. The file is named `Trusted_Service_Account_List.json`
(Kubernetes ConfigMap `trusted-service-account-list`, mounted as a directory at
`/run/config/trusted-service-account-list/`). The local configuration
(2026-11-24) lists three service accounts; an entry takes effect only once Case
API also grants that service case creation.

```json
["service:pif-service","service:pdpa-service","service:rws-service"]
```

The file can be up to 16 KB and must contain a JSON array of at most 50 strings
matching `service:[a-z0-9][a-z0-9-]{0,79}`. A blank setting means an empty list.
Workflow Service resolves the configured path at startup and fails to start if
the path cannot be resolved. It reads and validates the file on every lookup,
including after replacements that preserve file metadata. A missing,
unreadable, oversized or invalid file provides an empty list. Workflow Service
logs the path and reason when a file failure first occurs or its reason changes.
List contents stay out of error logs.

Workflow Service reads Case API for the root CASE reference and checks the
case number before testing creator eligibility. Single approvals and reviews
on the user and service routes accept canonical Entra creators, `local-…`
development identities or an exact service match on the list. A human creator
cannot approve or review their own case. Workflow Service logs the case reference,
case number and creator at DEBUG when a service identity matches the list.

| HTTP status | Error code | Condition |
| --- | --- | --- |
| 403 | `TASK_CREATOR_NOT_TRUSTED` | Case creator is not a trusted person or service. This includes unlisted services and missing or malformed creator identities on a matching case. |
| 403 | `TASK_CREATOR_UNAVAILABLE` | Workflow Service could not verify the case number or obtain the creator from Case API. |
| 403 | `TASK_SELF_APPROVAL_FORBIDDEN` | The case creator attempted to approve or review their own case. |
| 403 | `TASK_SERVICE_BOUND` | A user attempted to complete a task with BPMN `app:delegatedService`, or to claim or reassign an approval or review with that attribute. |

The owning service completes tasks that declare `app:delegatedService` through
the private task operation. This preserves the workflow-selected assignee or
candidate queue on delegated approvals and reviews, including when a supervisor
views the case. Workbench Cases shows these tasks read-only to authorized viewers.

Group voting uses the same rule and also blocks local creators. Entra creators
are excluded from their own voter snapshot. Every otherwise eligible member
receives a task when the creator is a listed service.

The user accepted on 2026-11-23 that PIF records the service identity as the
creator and excludes nobody for creator identity. The human who sent the order
may intentionally approve if otherwise eligible. Choose PIF approval groups
with this rule in mind.

Case creator lookup always uses Case API's private `/api/v1/internal/cases/{id}`
route with service credentials, and deployments require a Workbench Gateway URL (`WORKBENCH_RBAC_URL`). A Case API follow-up should still reject
`service:*` actors on the public create route.

Trust applies to the service across its request types. Adding another Case API
create grant for `pif-service` extends this behavior to the granted request type.

The shared approval rule applies to approval and review actions and to group
voting eligibility. Case starts continue to use the Case API binding check.

## Consequences

A verified supervisor can rerun eligibility through **Change approval group**
to resume a blocked stage after its creator is listed. Stage recovery remains
explicit, and pending stages retain their snapshots. Mount the containing
directory so file replacements are visible. In Kubernetes, use a ConfigMap
directory volume without `subPath`. See the [operator setup](../group-voting.md#trusted-service-case-creators).
