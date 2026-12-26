# Case Configuration and Email Template personal editing

Edit immediately opens the authenticated editor's own active draft. If no active
draft exists, the owning API copies the latest publication into a new draft.
Editors have independent draft IDs and revisions; opening another editor's draft
does not grant access. Published and submitted revisions remain read-only. Saving
does not change live configuration or email delivery. An independent Publisher
publishes the exact submitted revision and content hash as a new version.

Roles: Case Configuration uses `case-configuration-editor` and
`case-configuration-publisher`; Email Templates use `email-template-editor` and
`email-template-publisher`. The Gateway's `POST /api/rbac/authoring-access`
resolves them from current RBAC on every call; `superadmin` shows the menu entry
but grants neither role.

Workbench uses its existing authenticated Gateway runtime for all authoring calls.
My drafts, Review drafts and Create entry points do not create drafts on entry.
An Edit open failure is visible and retries only on request. Same-route Case
navigation to another request type opens the corresponding draft.

The manual Open personal draft form is removed from Case and Email authoring.
Key entry is available only through Create and disappears when the new draft
opens. Legacy Email drafts have a GET-only viewer and cannot be forked through
the UI. Historical revisions, superseded saved revisions and personal drafts
based on an older publication are read-only. Explicit restart uses the latest
published configuration; it never copies the old revision. Known obsolete
revision/publication evidence is retained when paging the personal-draft list.

Case API implementation, migration command and runtime requirements are documented
in [Case authoring](../../case_api_service/AUTHORING.md). Apply the additive V13 gate
with legacy configuration writers frozen before deploying a compatible API. This
Source checkout retains the current service-JWT transport and V1–V10 migration
baseline. Resolve the coordinated single-writer/backup gates before any separately
authorized rollout; local verification does not authorize deployment.

Email's owning repository is services/notification_email_service. Its V8 personal
authoring contract is retained; V9 adds an UPDATE/DELETE prohibition for published
template rows. Apply V9 through that service's existing separate migration gate.
Neither migration should run as a side effect of frontend deployment or testing.
Keep published records, authoring history and additive tables on rollback.

Frontend changes need no new platform configuration. Case authoring requires a
configured approved Gateway origin (`workbench-rbac.base-url`, environment
`WORKBENCH_RBAC_URL`) and permitted outbound
traffic to verify the exact current session and domain roles. In JWT mode,
`access/ServiceJwt` owns transport enforcement under the existing TLS or explicit
namespace-dev HTTP test policy. Database migrations and API rollout
must precede enabling authoring in environments without the existing contract.
