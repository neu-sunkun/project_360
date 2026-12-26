# Independent CDB workspace

Client 360's CDB compliance card calls exact read-only
`GET /api/cdb/clients/{numericClientId}/accounts` through the same authenticated
proxy. Both gateway and CDB channel allowlists bind this route, method and query;
only the gateway asserts the verified user. The client MFE gets no service URL or
database credentials. CDB owns GOLD account membership, classification hints and
native risk assignments. Existing records open their native CDB profile; missing
primary profiles open the typed Create screen with a GOLD reference to revalidate.
There is no write, database migration or new peer trust grant in this integration.

The Regulatory Services CDB link keeps `/clients/inhouse-systems/cdb` but the
longest-path module registration now selects key `cdb`, not `inhouse-systems`.
The child registration is linked-only, with the same authenticated-user access
policy as Regulatory Services. It does not add a second sidebar entry.

`workbench_appshell/mfe-cdb` owns the self-contained React UI and v1 manifest.
Local assets pass through `/ui/cdb` with an exact manifest/hashed-JS allowlist;
only cache validation is forwarded. Browser cookies, tokens, roles and identity
headers never go to the static server. Cloud uses the existing `/modules/cdb`
init-copy delivery, with matching API MFE_KEYS and frontend image descriptors.

`GET /api/cdb/workspace` uses the gateway's existing Entra/session/current RBAC
filter. FeatureProxyController sends only its verified User via the v2 ES256
feature assertion, audience cdb, exact method/path/query and 60-second maximum
lifetime, to fixed CDB_SERVICE_URL. Unsigned/browser identity headers are not
forwarded. The read grants permit accounts, native detail/related, history, report previews and client summaries. Audited create/change routes are separately allowlisted; client summaries remain GET-only.

Sibling `cdb_service` is Java21/SpringBoot4.1.2 with its own package-local build,
Compose/chart and private identity. Its separate public pin registry contains
gateway and CDB only. The gateway's existing five-peer registry/key and all other
service identities remain byte-for-byte unchanged: CDB is a destination-only
reader and has no callback/export/service grant to the gateway or other peers.

This is LIVE_READ_ONLY integration. cdb_service alone holds the dedicated
cdb_service_reader URL. Its read-only transactions use the login's own FDW mapping
and resolve static information through existing GOLD-first views.
No gateway database credential, business write, DDL, scheduler or maintenance
command is added. Lists/search/related/history/report previews are server-paged.
Multiple accounts uses each native legal holder/applicant ID without a new table.
AML/tax assignment scopes remain separate. Migration/maintenance audit kinds
remain distinct from business events. Legacy source wall times are unconverted.
Create/Edit/Export remain disabled. The browser has no sample fallback.
Local release must preserve all current Compose overlays reported by the active
workbench_backend API container, existing shared Entra/inbox configuration,
sessions, PIF/export volumes and peer keys. The old scripts/deploy-local.ps1 is for
the historical workbench_gateway_api cutover, not this active workbench_backend
Compose installation; do not drop active overlays to use its stale defaults.
Save rollback images and compare effective configuration before replacement.
The pre-existing global Workflow/Cases readiness degradation is recorded, not
repaired by a CDB release. No cloud deployment is implied.

