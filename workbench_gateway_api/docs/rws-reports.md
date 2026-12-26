# RWS reports

`RwsReportDefinition` is a Spring `ReportDefinition` extension registered as `rws-accounts`, version 1. It uses the existing `/api/exports` queue, leases, snapshot reader, shared CSV/formula-safety writer, row/byte limits, progress, cancellation, one-hour file expiry, ownership and download endpoints. No independent CSV writer, queue, credentials or database objects are created.

The Regulatory Services Reports tab follows PDPA's preview/download interaction. `POST /api/inhouse-systems/rws/reports/preview` accepts `action`, optional `startDate` and required `endDate` and returns a count, up to 50 rows, columns and canonical parameters. Omitting Start Date selects only End Date. The browser queues the canonical parameters with reportType `rws-accounts`; it never uploads the limited preview as the export data.

| UI report | action | Selection |
|---|---|---|
| RWS Account Opening | OPENING | Current rws_clients rows by created_date |
| RWS Account Amendment | AMENDMENT | Current rws_clients rows by updated_date; null timestamps excluded |
| RWS Account Closing | CLOSING | DELETE rws_audit_log entries by occurred_at, using before_values |

Date windows are Singapore calendar days: start inclusive, midnight after the end date exclusive. A preview cutoff excludes source timestamps later than the preview request. Each preview/export reads its own consistent repeatable-read database snapshot; current Opening/Amendment values may change between preview and export. These are current-record reports, not full creation/amendment event history. Closing retains deleted records' pre-deletion values and adds deleted-by, audit ID and operation ID.

Columns include report timestamp, account number, NRIC/passport, RWS date, channel code/description, block indicator/date/remarks, general remarks and creation/update metadata. Timestamps are formatted GMT+8. Full exports read a transaction-local cursor in batches of 1,000 so legacy duplicate rows are preserved without loading all records into JVM memory. Cancellation is checked before fetches and between emitted records. No gold enrichment joins are required.

The RWS page retains report state and polling while switching operation tabs. Criteria changes clear the reviewed preview. The UI supports progress, cancellation, download retries and expired-file regeneration through the shared service. This change adds no new inbox notifications.

Validated and deployed locally on 23 October 2026: 83 backend tests (3 skipped, zero failures), including Singapore boundaries, invalid dates, closing snapshots, a 1,050-row multi-batch export, shared queue/worker CSV generation, formula safety, ownership and cancellation. Twenty existing MFE tests plus build/contract checks passed. Synthetic browser verification covered all report choices, date input, preview, export enqueue/progress/cancel, and Remarks being hidden until View. Live read-only checks against the deployed artifact verified Opening/Amendment/Closing previews and cursor sources. Only API and mfe-inhousesystems are replaced. Rollback tags: `workbench-backend:before-rws-reports-20261023` and `workbench_appshell-mfe-inhousesystems:before-rws-reports-20261023`.
