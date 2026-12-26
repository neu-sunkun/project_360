# mfe-reporting

Independently built/deployed Reporting remote inside the Workbench shell.
Its contract-v1 entry exports `mount`, `unmount` and `contractVersion`, and
receives `{ apiClient, roles, pathname, navigate }`. React is bundled locally;
no shell, backend or sibling source imports are needed for its build.

## API boundary

The package declares `/reporting` in `mfe.config.json` and calls these relative
paths through the injected authenticated client:

- `/reporting/reports` — catalogue.
- `/reporting/reports/:key` — column metadata.
- `/reporting/reports/:key/data` — filtering, sorting and pagination.
- `/reporting/reports/:key/export` — filtered CSV download.

The main backend owns these APIs under `/api/reporting/reports` in
`backend/src/reporting/`. No separate Reporting process, service folder,
M2M client or port 5201 is needed. Old `/api/services/reporting/reports` URLs
remain compatible during rollout. Reporting still uses deterministic
synthetic data; it does not imply a live gold/client data connection.

## Package-local commands

```powershell
npm ci
npm test
npm run build
npm run test:artifact
npm run dev
```

The dev command builds and serves the manifest/bundle on port 5178; it is not
a standalone login application. Run the shell and main backend separately.
UI-only Docker updates use `docker compose up -d --build --no-deps mfe-reporting`;
API updates rebuild `backend`. No shell rebuild is required for a remote release.

## Adding a report

Add a report definition in `backend/src/reporting/catalogue.js` and its data
handler in `backend/src/reporting/routes.js`, following the existing reports.
`ReportingModule.jsx` reads the catalogue and column metadata to generate the
picker, filters and table automatically; no UI change is needed for compatible
column definitions. Rebuild the backend and add query/route tests there. The
current synthetic generators are in `backend/src/reporting/data/generate.js`.
