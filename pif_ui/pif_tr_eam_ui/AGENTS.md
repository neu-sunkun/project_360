# PIF TR and EAM portals

The TR portal defaults to Awaiting Review and filters Awaiting Review, Awaiting
Acceptance, Returned for Correction and Completed at the server. The TR list shows
only these four status tabs; All orders is not offered. New received orders appear
in Awaiting Review even before a Workflow Case exists. V12 backend
provides additive reference/businessStatus fields; keep the existing raw status
for action guards. Display the stable PIF-YYYY-MM-NNNN reference in TR and EAM.
Completed means client acceptance, independently of EAM notice acknowledgment.
Client and Workflow action integrations remain unimplemented. Release gated V12
backend first, then only the affected portal images with current private overlays.
All TR and EAM tables use server-side received-time descending order before paging.
Display each client as Client Name [Account number], preserving account strings and
leading zeroes. EAM Received uses the owning order's receivedAt; queuedAt is retained
for queue semantics. Local synthetic fixtures use fictional personal names and random
seven-digit accounts. Immutable prior sample snapshots remain stored as history.

TR and EAM remain separate React/Vite builds, Docker images and Compose projects.
The root npm workspace shares confidential login UI and API handling through shared/.
Run npm ci at this root; npm run build:tr and npm run build:eam build independently.
Run npm exec --workspace shared -- vitest run --config ../vitest.config.ts for portal tests.
TR's original static navigation/model tests remain available with npm test --workspace TR.

The live entries are TR/src/LiveApp.tsx and EAM/src/LiveApp.tsx. Original App.tsx files
are retained reference mockups and are not imported by the production entry points.
Preserve existing compact tables, rounded borders, hash navigation and keyboard access.
Live list/review pages and the header use90% viewport width, with readable14px table
text and shared mock-style tabs, blue actions, badges and rounded outer frames.
Branding is PIF. Narrow screens scroll only the table; review panels stack. Preserve
real API statuses and do not invent mock due dates, counts or client data.
All browser API calls are same-origin through Nginx to Java pif-service's portal adapter.
Tokens and private channel keys never enter browser bundles/storage/responses. Session
cookies are HttpOnly, app-specific and Secure on HTTPS. Writes require exact Origin
and session CSRF. No browser-provided actor, firm or TR code authorizes a request.

Identity-to-TR/firm assignments are explicit tenant+object-ID PIF DB mappings, with no
automatic user grants or email-domain inference. The production register is undecided.
EAM can see only minimal immutable per-client notices; no raw email, internal prices
or other client details. Acceptance records exact notice/version, identity/time and audit.
Queued means handed to Notification, not SMTP delivery confirmation. No invented due dates.

Local backend Compose creates its own PostgreSQL volume on loopback15437. Preserve all
existing Workbench databases, legacy Node PIF data and the active kind JWT runtime.
The backend Compose service is pif-portals-backend. Never name it backend on the
shared Workbench network: Compose automatically advertises that service name and
would collide with Workbench's Gateway. Portal Nginx retains pif-portals-backend.
Migrations run with --migrate-only, never serving startup. Local workers stay disabled;
portal submission/return default off until verified Workflow JWT/session integration.
Do not turn off those guards to enable business actions.

Ignored .local holds credentials and rollback evidence. prepare-local.ps1 refuses to
overwrite it. connect-local-entra.ps1 preserves the existing shared Entra image/IP,
Workbench registry and credentials. Its private overlay must be retained on later Entra
releases. Microsoft Web redirect registration is separate and needs an authorized admin.
No cloud rollout or shared Gateway authentication replacement is implied. See
POST_IMPLEMENTATION_CHECKLIST.md and docs/decisions/0001-independent-portals.md.

Shared login source supports first sign-in, idle timeout and absolute expiry using
the adapter's 401 codes. A per-app HttpOnly `_RECENT` cookie stores only the
absolute deadline and never authorizes identity. The server selects Microsoft
prompts; switching accounts is an exact-Origin POST without Microsoft global
sign-out. Explicit sign-out clears the marker even after idle expiry. Nginx permits
the switch form's Microsoft redirect through a narrow form-action allowlist.
Login actions have a 44px minimum height and retain keyboard access.

The approved local migration repair renumbers only the local portal migrations to
V10 (mappings/notices/acceptance), V11 (labels) and V12 (references/stages), with
contents unchanged. Committed batch/Bedrock/Graph V4-V9 remain unchanged. The local
repair and release completed on 12 November: backup and rehearsal passed, only the
local PIF history was relabeled, and V4-V9 were applied once with invocation-only
out-of-order mode. Normal validate/info accepts all 1-12 with nothing pending.
Clean verification passed before backend-first TR/EAM replacement; both deployed
login journeys and responsive checks passed. Never enable out-of-order in serving
or committed configuration. Retain current private overlays and rollback images;
an old rollback image may serve, but its old migration bundle must not run against
the repaired history. See docs/login-session-states-report-20261112.md for evidence.
