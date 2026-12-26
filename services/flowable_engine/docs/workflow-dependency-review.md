# Workflow dependency review

Implemented Phase 1/2 authoring extension, 2026-10-15. See [ADR-016](decisions/ADR-016-workflow-dependency-review.md).

1. Publish a new DMN, reusable workflow or email template version. Saving its draft has no propagation effect.
2. Direct dependent workflows receive one next draft with latest pins if no draft exists. Further updates merge into an untouched prepared draft. Existing/open author drafts retain their XML and receive pending review entries.
3. Workflows shows Needs review first, ordinary Draft next, then other statuses. Opening a draft displays the dependency names and old/new versions. Apply updates and mark reviewed saves the live canvas with matching newer pins. Keep selected versions for this draft explicitly acknowledges current selections. Both actions reject stale draft/review revisions without replacing the editor on failure.
4. Validate and publish explicitly. Another publication discovered before publishing requires fresh review. Existing published versions/running instances stay pinned. A deferred version can be reconsidered in a later draft.
5. For nested reuse: DMN publication prepares the reusable draft; only publishing that reusable prepares its callers. There are no cross-editor waiting locks.

Watch this workflow opts the current authenticated user into future personal inbox/bell alerts. It grants no ownership or permission. The Java Workbench API checks the current workflow module role, and filters workflow-review inbox reads when access is absent. The existing gateway still guards workflow reads/mutations. Watcher reads/writes never accept a recipient identity. Alerts use the existing Workbench inbox channel, without sending email.

## Email template review (2026-10-29)

Static notification/reminder template pins, explicit final-reminder pins and literal
per-call template-key/version override pairs participate in the same review flow.
Runtime-expression overrides cannot be resolved statically. Reusable workflow
internals are reviewed in that reusable workflow; callers receive its update only
after explicit reusable publication. The review banner links to the exact published
email template version. Apply updates only version pins and preserves live edits
and data mappings. Keep acknowledges the author's current pins for this draft.
Authors must check mappings, validate and publish explicitly. Published workflows,
running executions and accepted delivery content retain their original versions.

Notification exposes `GET /api/v1/templates/published-page?afterKey=&size=100`, a
bounded, key-ordered projection of latest published metadata. Draft content is
excluded. V23 stores Workflow's latest observed versions and a durable catalogue
cursor/lease. The existing dependency worker fetches at most one 100-key page per
60 seconds, outside a database transaction, then atomically records monotonic
versions and deduplicated publication work. Completed sweeps restart from the
beginning so inserts/updates behind a cursor and out-of-order commits are recovered.
Failures retain the cursor and retry. Detection is eventual; large catalogues and
existing publication work add delay. There is no new scheduler or publisher key.

Release Notification first, run Workflow's separate V23/V24 migration gate, replace
only Workflow's image, then release DEV frontend. V23/V24 add two small metadata
tables and expand the review-kind constraint; they do not backfill or rewrite
published XML. The constraint change briefly locks the review table. Retain these
additive schema objects on rollback. Existing migration Jobs and DB Secrets apply.
The active local runtime is kind: preserve pod templates, projections, TLS, Secrets
and storage and update only the Deployment image after backup/migration. The legacy
Compose commands below are rollback guidance, not an active-kind update procedure.

Platform impact: V23/V24 must precede Workflow replacement. The metadata request uses
the existing Notification origin/port; path-restricted network policies must allow
the new read path. No new host, credential, environment variable, public port,
resource, filesystem write or dependency is required. EKS/ROSA rollout is separate.

## Data and concurrency

V13 stores per-draft element/dependency targets, a separate aggregate review revision, checkpointed publication work and alert outbox. V14 adds PostgreSQL partial unique indexes for one workflow/decision draft. Definition row locks serialize short draft commands; ordinary saves still require optimistic lockVersion. Publication and work capture share a transaction, as do review preparation/audit/alert capture. Work leases have owner tokens and expire after120 seconds, so retries/restarts remain idempotent. Alerts use1 bounded HTTP request per tick,3-second connect/10-second total timeouts and backoff capped at5 minutes.

The existing case notification enablement/base URL/key file config supplies the private Workbench channel. Its separate workflow endpoint receives only event ID, workflow ID/name, draft number, review revision and event timestamp. Workbench atomically deduplicates events and inserts inbox rows for subscriptions created before that event. Receipts survive inbox clearing. Queued alerts for resolved/superseded revisions are suppressed. No XML, variables, tokens or recipient lists cross this endpoint.

## Gated local migration and deployment

Inspect live Compose labels before choosing files; preserve local overrides and mounts. Build before replacement and retain the serving rollback image. On Source's existing combined Compose configuration, run:

```powershell
docker compose -f docker-compose.yml -f deployment/compose.case-notifications.local.yml build workflow-service
docker compose -f docker-compose.yml -f deployment/compose.case-notifications.local.yml run --rm --no-deps --entrypoint java workflow-service '-Dloader.main=com.uobkh.workflowplatform.tools.MigrateApplication' -cp /app/app.jar org.springframework.boot.loader.launch.PropertiesLauncher
docker compose -f docker-compose.yml -f deployment/compose.case-notifications.local.yml up -d --no-deps --no-build workflow-service
```

The migration process starts no engine/web server/scheduler and reads existing DB_URL/DB_USERNAME/DB_PASSWORD. Runtime application Flyway is disabled. Do not change applied migration files or bypass duplicate-draft failures. PostgreSQL migrations were tested against a disposable instance. Index creation scans authoring tables and briefly blocks writes; schedule the gate appropriately for large catalogues.

Workbench API's `scripts/deploy-local.ps1` runs `com.workbench.tools.MigrateWorkflowWatches` from its built image before replacement. This adds only its watch/receipt tables on the notifications store. Its established branch, backup, writer and health guards still apply. Deploy the API first, Workflow Service next, frontend last; use the DEV UI helper with `-Services @('frontend')`. Shared source compatibility also requires the Cases build/check, but Cases does not need release for these authoring-only changes.

The EKS dev charts now run these commands in separate pre-install/pre-upgrade migration Jobs using the release images and existing database credentials, before serving replacement. See [EKS trust setup](delegation-eks-trust.md) for optional recovery-key configuration and Job resource/network requirements. The private Workbench publisher channel still needs its documented egress and separate credential mount. No EKS/ROSA rollout is implied by local tests.

## Acceptance verification

Acceptance tests keep asynchronous post-commit wakeups enabled. Publication drains
wait up to 30 seconds with 50 ms checks and report unfinished events, cursors and
lease/retry times on timeout. The reusable pinning regression explicitly checks
that saving a newer pin does not bypass pending review, acknowledges the review
with current revisions, and verifies old/new executions use their selected pins.
Run `mvn -B -ntp verify` from `../workflow_service` with Java 21 and Docker;
the PostgreSQL dependency-review tests require disposable Testcontainers support.

## Local email review verification (2026-10-29)

Workflow's full Java21 verify passed240 tests; Notification's verify passed47.
UI review/conflict/outage tests, existing designer/template/route tests, SPA
typecheck/production build and shared Cases build/check passed. V23/V24 were
applied through the separate migration entry point after a validated Workflow
backup. Notification and frontend were replaced through retained Compose overlays;
only Workflow's image changed in kind, with pod template and environment Secret
hashes preserved. All36 persistent Docker containers were compared: only the two
selected Docker containers changed. Gateway and Case Deployment images stayed
unchanged. Six health routes, the metadata endpoint, exact-version SPA fallback,
served designer-asset hash, unauthenticated authoring rejection and18 established
live JWT checks passed. Workflow observed all3 current published template keys;
email publication work completed. Rollback images and private evidence are retained
under ignored local release directories. No commit/push or EKS rollout occurred.

Actual signed-in browser publication, watcher receipt and Apply/Keep acceptance
remain unverified; disposable PostgreSQL/UI tests cover those command semantics.

## Limits

Propagation is eventually consistent. The worker scans25 definitions per batch rather than maintaining a reverse XML reference index. Existing workflow-level authorization remains coarse; subscriptions are not an RBAC responsibility model. Applying a version does not guarantee mapping compatibility: validate before publishing. Explicit review may reset modeler undo history, but it includes the live unsaved XML; polling/normal saves preserve canvas and zoom. No unrelated historical workflows are rewritten during migration.
