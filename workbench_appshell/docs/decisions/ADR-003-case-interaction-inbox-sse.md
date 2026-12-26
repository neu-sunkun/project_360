# ADR-003: Durable case alerts and authenticated SSE

- Date: 2026-10-08
- Status: Accepted

Use Workflow Service's transactionally captured task intents to populate the
existing Workbench personal inbox through a dedicated server-only credential.
Assigned users have priority; unassigned tasks fan out to all enabled mapped
candidate-group members. Commit duplicate receipts with inbox writes and preserve
receipts on clearing. The shared navbar subscribes to bearer/session-authenticated,
recipient-scoped SSE snapshots, reconciles on reconnect and preserves idle expiry.
Session ownership must remain bound to stable provider/user identity after token
refresh. Alerts grant no task or module permissions.

Shared Notification Service and explicit email activities remain unchanged.
Workbench backend/SPA and Source Workflow Service need builds; Cases MFE and Case
API do not. Per-stream polling, bounded group expansion, missing retention and
legacy session refresh are documented limitations. See
[implementation and configuration](../case-interaction-notifications.md).
