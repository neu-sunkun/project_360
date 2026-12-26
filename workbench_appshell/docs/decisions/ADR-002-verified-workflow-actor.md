# ADR-002: Verified actors for Workflow, Cases and Email Templates

Status: accepted and implemented 2026-10-08 for this checkout.

## Context

Feature clients configured fixed actors, and the gateway replaced those actors with a mutable login name. New changes must record the actual signed-in user's stable identity. The requested scope excludes shared Notification Service changes.

## Decision

Use the existing authenticated gateway as the actor authority for the three Workflow service registrations. Entra actors use verified `tid` and `oid`, formatted as lowercase `entra-<tid>-<oid>` to match the existing Workflow directory. Supported non-Entra identities stay provider-qualified. Never fall back to names or generic defaults. Reject unsupported/missing identity on writes; remove client actor/provider/internal credential headers before forwarding verified values. Preserve existing token/session/role checks, display-name headers, streaming and domain authorization.

Remove actor configuration and headers from Workflow/Cases/Email feature clients. Existing owning APIs persist the gateway's actor without service/schema changes. Read-only history may resolve the actor name through the existing Workflow directory and must show the stored ID when resolution fails. Do not modify existing audit rows or task-assignee/approvedBy values. Notification delivery/retry/replay remains outside scope.

## Consequences and validation

Rebuild/deploy gateway, SPA and Cases consumers for this change; no Java or shared Notification Service deployment is needed. Attribution is reliable for writes through this gateway; a directly exposed service retains its existing defaults and is not made secure by this header. Production service ingress remains deployment-owned.

Signed JWT fixture tests cover separate users with the same names, a renamed login retaining the same actor, tenant separation, invalid/missing identities and spoofed headers on all three write paths. Frontend tests preserve JSON/multipart requests without actor headers and directory failure shows the stored ID. Real signed-in browser saves and their persisted audit fields remain a separate acceptance check.
