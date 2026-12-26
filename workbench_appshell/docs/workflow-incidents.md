# Workflow Incidents

## Repeated workspace resizing (2026-10-15)

The incident table/pagination tracks every workspace height change, including
shrinking and expanding docked developer tools. The shared SPA surface now keeps
its root flex and parent-relative height rules through CSS scoping. Previously
shrinking stored a height that prevented later expansion. The table still scrolls
internally and narrow widths retain labelled records. Release frontend only.

## Conditional monitor return link (2026-10-15)

Review recovery adds returnTo=/workflow/dead-letters to the monitor URL, preserving
any source query/hash. Execution Monitor displays ← Back to Workflow Incidents only
when this target is present and validated as the internal incident route. Opening
the monitor directly, from another page or with incidentId alone does not show it.
Reload retains this navigation context. Apply filters removes returnTo while
retaining the selected incident scope; Clear removes all query parameters. Both
actions dismiss the incident back link.
Opening an execution and returning to the monitor retains the same link. No browser
history guessing, external redirect, new API call or service release is needed.
Validate incident/direct/other entry, reload and Apply/Clear; deploy frontend only.

Local deployment completed on 2026-10-15 for Workflow Service then frontend only.
Health, live case/event fields, affected-case filtering, served SPA assets and
certificate-validated LAN checks passed. Other services and local configuration
were preserved. Refresh the browser to load the new bundle; signed-in visual
acceptance is separate. Future authorized local changes deploy after validation
by default, as described in docs/deployment.md and AGENTS.md.

## Case number, readable events and scoped recovery (2026-10-15)

The list includes a separate Case number column from Workflow Service's optional
caseNumber field. It is based on explicit root CASE origin (including child
incidents) or a recorded CASE failed start, not the shape of a business reference.
Unlinked records and older API responses show a dash. Non-case business references
remain under Workflow / reference; a displayed case number is not duplicated there.

The service resolves optional activityName/activityType from the exact published
BPMN. Named boundary events include the attached task, for example Reminder —
Approval; unnamed events use Timer event/Message event/etc. The list does not show
raw activity IDs as labels. Details retains the activity ID plus resolved name/type.
Unavailable models show Workflow step name unavailable, never a newer version's
name. This identifies the failing step/event, not an unverified root cause.

Review recovery in Execution Monitor passes the affected case as businessKey and
origin=CASE. Non-case incidents use their incidentId, including test starts with
no business reference and no created process. The service matches the exact
failed-start row or its recorded root/recovered process before counting/paging.
Unknown IDs return404 and malformed UUIDs return400, without showing unrelated
runs. No workflow-key-only fallback remains. A scope notice explains the filter;
Apply keeps incidentId and Clear removes it. The monitor
reads URL filters on its first request, keeps them through paging/refresh and
process return navigation, and Clear removes them. No status restriction hides a
later retry/completion, and navigation never queues recovery.

Release Workflow Service first, then frontend only. No gateway, Notification,
Case API or database migration is needed. Verify Cases/shared tooling compatibility
because incident types are shared. Existing supervisor/server-key recovery checks,
15-second visible-page polling, server paging and mobile record cards remain.

The supervisor-only admin-dead-letters module retains /workflow/dead-letters.
It reads Workflow Service GET /api/v1/incidents without an implicit status or
category filter, with stable server pagination, safe diagnostics and authoritative
read-only history. Open task execution for task failures; use Execution Monitor
for authorized native Flowable job recovery. Queued or resolved failures are not
blindly retried. Notification incidents show service-owned intake/delivery guidance
and never authorize workflow restart.

As of 2026-10-13, the user requires Flowable recovery only. RabbitMQ Notification
DLQ screens and browser API clients are removed. The deployed Java API has
the matching SMTP-recovery cleanup; retired replay paths receive no credential. The previous
/workflow/dead-letters/notifications bookmark redirects to Workflow Incidents
without calling Notification Service. Existing error projection and the email
template proxy remain; in-app inbox/SSE is unchanged.

Build/test the SPA and Cases because shared error presentation has two consumers.
UI releases select only frontend/mfe-cases through local-deployment/deploy-local.ps1.
The script preserves existing API/LAN configuration. API and Notification
Service releases are independent; no Source service rebuild is needed.
