# ADR-002: Event-driven bell summaries

Date: 2026-10-22. Status: accepted by the user's explicit trigger/20-second request.

## Context

The shared Inbox persists notifications and pushes owner invalidations. The gateway
previously reloaded every browser bell summary each 2 seconds for recovery and
session checks. This repeats remote reads during idle periods. The private SSE
feed does not replay events missed while disconnected.

## Decision

Read summaries only at initial browser connection, recipient invalidation,
successful private feed connection/reconnection and explicit requests. Signal
currently connected owners after the private feed is registered. Keep notification
persistence/receipts unchanged; the latest authorized summary reconciles missed
pushes. Subscribe before the first read, retain concurrent invalidations and
coalesce in-flight refreshes. Initial failures retain HTTP errors and unsubscribe.

Use a 20-second browser bell heartbeat: it is below the existing 45-second proxy
read timeout. Validate session/token without summary reads or idle touches; also
revalidate before/after event reads. Retain recipient isolation, stream bounds,
four-minute lifetime, cleanup and browser reconnect backoff. Other Workflow/Case
and private shared Inbox heartbeat timings are unchanged by this gateway change.

## Consequences

No periodic bell-summary polling, new thread pool, schema, API shape, external
dependency, credential, port or platform configuration. Each replica keeps its
own private feed/listeners and resyncs its own connections. Recover missed events
on reconnection, without claiming durable SSE replay. Shared service data remains
authoritative. Release only the gateway using saved overlays/common gates and the
approved local PDPA deferral; no shared service or UI replacement is required.
