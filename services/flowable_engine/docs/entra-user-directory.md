# Microsoft Entra user selection

Delegation candidate search requests Graph displayName ascending before cursor paging, retaining its Singapore/exact-department/shared-group filters. Continuations bind this ordering; restart a search rather than reusing a token issued for an older query. Supervisor search already orders by display name. See docs/availability-delegation.md.

Delegation adds canonical profile country/department/userType and transitive group reads. Candidates require Singapore, enabled Member, exact department, selected shared group and no overlapping absence. All readable owner groups are offered; membership lookup failure is an error. General designer search is unchanged. See [delegation policy](availability-delegation.md).

## Workflow draft assignee names (2026-10-14)

DEV Workbench's Workflow Editor displays the selected Entra name in editable
assignee fields, including reusable assignee overrides, while retaining the
stable ID in BPMN. Browse users replaces the selection; Clear selection focuses
the empty field for manual expression entry. Draft reopening resolves the current
name through the existing authenticated directory API, falling back to the saved
ID if unavailable. Notification email snapshots and immutable viewers retain
their behavior. This is a UI-only change; Workflow Service, API contracts and
schemas require no rebuild. Rebuild the current Workbench SPA for release and
verify shared-source Cases compatibility. See the DEV Workbench integration guide.

Workflow Service supports `disabled`, `local` and `entra` directory providers.
This requested Phase 1/2 extension supplies the same directory to DMN authoring,
publication, current-contact resolution at execution and workflow user picking.
Workbench login and task authorization remain separate concerns.

## Entra registration

In [Entra admin center](https://entra.microsoft.com), create/select a backend app
registration in the directory whose users should be selectable:

1. API permissions -> Add a permission -> Microsoft Graph -> **Application permissions**.
2. Add **User.Read.All** and have a tenant administrator **Grant admin consent**.
3. From Overview copy Directory (tenant) ID and Application (client) ID.
4. Under Certificates & secrets create a client secret and retain its **Value**,
   not Secret ID. The value is shown only on creation.

Delegated User.Read/User.ReadBasic.All do not authorize this app-only adapter.
No directory redirect URI is needed. The frontend login registration, redirect
URI and Workbench API scope remain separate. This adapter supports Microsoft's
global cloud (`login.microsoftonline.com` and `graph.microsoft.com`).
See [Graph permissions](https://learn.microsoft.com/en-us/graph/api/user-list?view=graph-rest-1.0)
and [client credentials](https://learn.microsoft.com/en-us/entra/identity-platform/v2-oauth2-client-creds-grant-flow).

## Enter configuration

Create/edit the ignored `C:\Projects\WorkflowSystem\Source\.env` alongside
Source/docker-compose.yml. Use [.env.example](../.env.example) as a template and
preserve other existing settings:

```dotenv
USER_DIRECTORY_PROVIDER=entra
USER_DIRECTORY_ENTRA_TENANT_ID=your-directory-tenant-guid
USER_DIRECTORY_ENTRA_CLIENT_ID=your-backend-app-client-guid
USER_DIRECTORY_ENTRA_CLIENT_SECRET='your-secret-value'
```

IDs must be GUIDs. Keep credentials in Workflow Service deployment configuration,
never in React/VITE settings, BPMN/DMN, a browser form or committed files. Native
and production deployments use the same environment names through protected
deployment configuration. The adapter sets `grant_type=client_credentials` and
`scope=https://graph.microsoft.com/.default` automatically and caches tokens
server-side until shortly before expiry.

After changing configuration, run from Source:

```powershell
docker compose up -d --no-deps workflow-service
```

Compose recreates the service when its environment changes. If the provider code
has not been built, use `docker compose up -d --build --no-deps workflow-service`.
Secret rotation likewise requires updating the value and recreating/restarting
Workflow Service. No Workbench or Case API credential/rebuild is needed. Local
Compose remains `local` until explicitly changed; other deployments default disabled.

## Decision editor

1. Edit a draft output, name it `approverUser`, and set Type to **User (directory)**.
2. Click its Select user cell. Type name words (for example `sin hao` or `tan sin`
   for Tan Sin Hao), or the start of an email/sign-in name. Results update after
   a 300 ms pause; Search/Enter also runs immediately. Choose an active user with
   mail, then Save, Validate and Publish.
3. Pin that decision version on a BPMN Business Rule Task. Explicitly map
   `approverUser`, `approverName`, `approverEmail` to process variables.
4. Set a later User Task assignee to `${approverUser}`. Configure an explicit
   Send notification with `${approverEmail}` and optional `${approverName}`, an
   exact shared template version and its data mappings.
5. For reusable children, pass the needed variables through Call Activity inputs.

Immutable rules save `entra-<tenant GUID>-<user object GUID>`, not mutable email.
Each evaluation resolves current contacts. Disabled/deleted users, missing mail,
directory outage or denied permissions fail explicitly; UPN is never guessed as
mail. Empty optional outputs remain supported. Switching providers does not
convert published local IDs: select Entra users in new drafts and adopt new versions.

## Workflow editor

Use **Browse users** beside User Task Assignee to save the stable user ID. Use
Browse users beside Recipient email or expression on Send notification or Reminder
notification to save the current mail/name in the draft. Direct email picking is
a snapshot; use DMN expressions above for current contacts at execution. Typed
expressions, normal modeling undo/save and immutable published viewers remain.

Assignment alone never sends email. Explicit activities/reminders use the existing
transactional outbox and shared Notification Service. SMTP and that service's
recipient policy must permit the selected address; local allowlists may block real
company mail. Directory membership grants no approval/task authorization.

## Test and troubleshoot

Sign in to Workbench and use a draft's picker. It identifies **Microsoft Entra**
and returns directory users when configuration works. No full-tenant download occurs.
The existing authenticated gateway/API contract is
`GET /api/v1/directory/users?search=Alice&page=0&size=10`.
Entra responses include optional `nextCursor`; send it on the next page request.
Graph does not support numeric `$skip`. Next uses continuation rather than the
eventual count. Search/size changes reset continuation. Cursors are restricted to
the fixed Graph users endpoint and original query; arbitrary URLs are never proxied.
Name lookup uses Graph `$search` to obtain word candidates, then Workflow Service
checks the entered phrase against the display name in the same contiguous order,
ignoring case and repeated whitespace. `sin hao` matches Tan Sin Hao; `hao sin`
and `tan hao` do not. Email and sign-in name retain prefix matching.
Graph word lookup still limits the candidates; arbitrary fragments within words
are not guaranteed. `$filter` still requires `accountEnabled eq true`.
Filtering can leave short/empty candidate pages. `nextCursor` remains authoritative;
the picker offers Next when more candidates exist. `totalElements` is exact for
a complete first page and otherwise a Graph candidate-count estimate, not an exact
count of phrase matches. One bounded Graph page is fetched per API request.
Quoted search clauses escape double quotes/backslashes and the query is URL encoded.
Older requests cannot replace results for newly entered text; selection remains explicit.

| Error code | Action |
|---|---|
| DIRECTORY_CONFIG_REQUIRED | Supply all three Entra credential settings. |
| DIRECTORY_AUTH_FAILED | Check IDs, Secret Value and expiry. |
| DIRECTORY_PERMISSION_REQUIRED | Check Application User.Read.All and admin consent. |
| DIRECTORY_USER_EMAIL_MISSING | Select a user with populated Graph mail. |
| DIRECTORY_USER_UNAVAILABLE | Select an active user in the configured tenant. |
| DIRECTORY_THROTTLED | Wait before searching again. |
| DIRECTORY_UNAVAILABLE | Check outbound HTTPS access to Entra and Graph. |

Tests simulate token/Graph HTTP responses and cover credential encoding/cache,
tenant IDs, escaped search clauses, paging guards, disabled/missing contacts and safe errors.
Flowable acceptance covers current-email DMN enrichment, stable assignment and
outbox creation. This is not evidence of live tenant consent or SMTP delivery.

### Readable runtime identity labels (2026-10-06)

The Workbench execution view resolves stored Entra identity IDs through the
existing get-user directory API and displays current names in variables,
task assignees and timeline actor/assignee labels. This is presentation only:
process variables and audit/task command identities keep their stable IDs.
Lookups are deduplicated within the mounted view and limited to five concurrent
calls; nested variable values also resolve. Directory failures show User name
unavailable without blocking the rest of the execution. The original ID remains
in the label's title attribute. Current directory names must not be described as
historical snapshots or used to derive approval authority.

## Directory names throughout view pages (2026-10-06)

All Workflow view surfaces now display current names for tenant-qualified Entra
user IDs through the existing authenticated Workflow Service directory API.
This includes Case list/detail assignment options, completed and pending approval
people, case/process timeline sentences, variables and nested data, definition
and configuration audit actors, incident history/resolver labels, published-version
publisher labels, read-only BPMN assignees and literal DMN output cells. Email
Template configuration, versions and history also resolve creator identities
through the injected Workbench client. Ordinary values and process expressions
retain their existing meaning; original IDs remain in storage and hover titles.

Shared Workflow routes scope name caching to the mounted page, deduplicate IDs
and permit at most five concurrent lookups. Email Templates retains an independent
build and its own bounded view cache. Missing directory names display User name
unavailable without blocking inspection. Names are current directory data, not
historical snapshots or task authority. No service/schema, published XML, stored
identity or notification delivery changes. Phase 1/2 remains current. Rebuild the
six shared-source Workflow UI images plus email-template-editor for this change.

## Case inbox membership extension (2026-10-08)

EntraUserDirectory.groupMembers now follows bounded transitive Graph user pages,
rejects unsafe continuation, requires readable accountEnabled and returns only
enabled identities, deduplicated. UserDirectory's default/local implementation
fails explicitly for group lookup. Backend-only membership read permission and
named-group-to-object-ID mapping are required; see
[case interaction setup](case-interaction-notifications.md) and ADR-015.
This lookup grants neither task claim authority nor Workbench roles. Current
Updated_WorkbenchGateway UI builds Workflow/Email inside one SPA and Cases in
root mfe-cases; prior independent UI build notes above describe earlier releases.
