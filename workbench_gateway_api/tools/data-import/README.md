# Operator-only data tools

For the standalone EKS gold refresh schedule (10:00 Singapore time, Monday-Friday),
see [the administrator deployment package](../../deployment/gold-refresh/README.md).
It renders a suspended CronJob and reuses the existing importer image and Secret
references; it does not schedule or refresh anything on the local machine.

The separately installed Windows weekday task is documented in
[local gold refresh](../../docs/local-gold-refresh.md). Its runner uses the ignored
`.env.gold-refresh.local` and refuses non-local PostgreSQL targets.

These unchanged SQL/provisioning algorithms were relocated from the old Node backend. They are **not required by the Java API** and never run at application startup.

```powershell
cd tools/data-import
npm ci
npm run data:setup
npm run data:sync:gold
npm run data:link:gold
npm run data:setup:ca
```

They load ignored repository-root `.env.local` by default; `WORKBENCH_ENV_FILE` selects an operator-specific file. Supply `CLIENT_DATA_ADMIN_URL` (or `MASTER_SEARCH_STORE_URL`) and Redshift credentials only for the selected operator action. Never run tools with runtime restricted roles or expose credentials in the browser.

`data:import:pdpa` is a **one-time replacement import**, not a routine refresh. Stop CARS writers, back up the database and obtain explicit authorization before running it. PostgreSQL already owns CARS writes in this installation; the decoupling does not require any import/provisioning command. Gold refresh does not overwrite CARS. See [Gold copies](../../../database/README.md#gold-copies-instead-of-postgres_fdw) for first fill and ongoing refresh.
