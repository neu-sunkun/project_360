# workbench-inbox.notify.v1

Owner: shared Inbox Notification Service. Durable direct exchange `workbench-inbox`, queue/routing key
`workbench-inbox.notify.v1`; rejection exchange `workbench-inbox.dlx`, queue `workbench-inbox.notify.v1.dlq`.
Names are preserved from the initial gateway implementation so no queue recreation is required.

UTF-8 JSON envelope, maximum 256 KiB:

```json
{"version":1,"kind":"notification","body":{"recipient":{"provider":"entra","oid":"11111111-1111-4111-8111-111111111111"},"source":"master-search","eventType":"export-completed","eventId":"example-export-1","title":"CSV export ready","preview":"Your CSV is ready to download.","targetPath":"/clients/master-search/exports/example-export-1"}}
```

Set `content_type=application/json`, `delivery_mode=2`, `user_id` to the authenticated broker user and
a stable `message_id`. Use mandatory routing and publisher confirms; publish via a transactional
outbox, then mark that row published only after confirmation without an unroutable return. Consumer
ACK follows database commit, so redelivery must keep the exact source/type/event/recipient identity.

| Kind | Publisher / body |
|---|---|
| `client` | Gateway user only; existing Master Search/PDPA confirmation envelope |
| `notification` | Gateway or registered module publisher; source must match that module's account registration |
| `cases` | Workflow user only; existing Case interaction event including resolved recipients and tenant |
| `delegation` | Workflow user only; bounded existing delegation events |
| `workflows` | Workflow user only; existing review event; service resolves stored watchers |

Unknown fields/envelopes, duplicate JSON keys, trailing JSON, wrong versions, unregistered publishers
or cross-source claims are rejected. Existing Case/delegation tenant checks are preserved. New
generic module sources must register a safe internal route prefix. Keys and personal payloads never
appear in logs. Viewing or reading notifications does not replay commands or restart a workflow.
