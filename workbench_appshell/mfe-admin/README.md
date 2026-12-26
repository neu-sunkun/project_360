# Administration MFE

## RBAC dashboard and maintenance

Access Rights now opens a Postgres-backed dashboard with six metric cards, recorded grant distribution, sync health and recent changes. Tabs provide Users, Groups, Roles, Memberships, Assignments and Audit; the existing live Entra directory is retained for superadmins.

Assign Role is available only in the Assignments tab, which also lists existing decisions for inspection, editing and removal. The Roles tab contains Create role, and the page header contains Refresh.

Maintenance uses the authenticated `/rbac` API: create/edit/deactivate local groups and roles; add/remove local memberships; grant roles to groups or users; deny roles per user; manage expiry; suspend/restore local access; inspect audit history. Audit Note is mandatory in every dialog and must contain nonblank text; explicit removal dialogs and record versions support safe changes. Entra-owned memberships and profiles remain read-only. Times render in Asia/Singapore.

`superadmin` manages everything. `admin` cannot maintain administrative roles, privileged users or privileged groups; the API enforces these restrictions. Administrative roles are not automatically assigned. Workbench resolves roles from PostgreSQL on every interactive API request. The legacy supervisor bootstrap is retired. Existing downstream case/task ownership remains with its owning service.

The API requires the restricted `ENTRA_ACCESS_DATABASE_URL` connection. See the backend `docs/rbac-management.md` for configuration, authorization and rollback. No daily import scheduler is added by this UI.

Role, user and group maintenance fields share `EntityPicker.jsx`: open a dropdown to search its server-paged results, use arrow keys and Enter to select, or Escape to dismiss. Memberships restrict the group picker to local groups. Dialog bodies scroll independently of their header/actions and constrain long directory labels to the available width.

User and group pickers allow multiple selections across searches, with removable selected labels and a Done button. Assignments apply one role to all selected users or groups; memberships add all selected users to every selected local group. Saves are atomic: any duplicate or rejected target prevents the entire batch. Role selection remains singular. Each field supports up to 100 selections, with at most 500 membership relationships per save.

Independent React/JavaScript package for **Access Rights** at `/admin/access`. Public module key `access`; package/Compose service `mfe-admin`. The seven existing Workflow/Email Administration pages are not part of this MFE and remain unchanged.

The shell injects `{apiClient, roles, pathname, navigate}`. This package owns its build, React root, scoped CSS and contract-v1 SHA-384 manifest. It does not import frontend/backend/sibling source or contain credentials or a login implementation. All policy mutations go through the authenticated backend.

## Develop and deploy

```powershell
# In mfe-admin (Node 26.13.0):
npm ci
npm test
npm run build
npm run dev
# In workbench_appshell:
docker compose up -d --build --no-deps --wait mfe-admin
```

Port `5180` serves the manifest/bundle, not a standalone signed-in application. Open the page through the shell at `http://localhost:5173/admin/access`. Both nginx and Vite proxy `/ui/admin/*` to this remote. Register `/ui/admin/manifest.json` in the independent Java API registry with `type: federated`, key `access`, path `/admin/access` and roles `["admin", "superadmin"]`.

## Directory behaviour

- Uses only the injected client's `GET /entra/groups` and `GET /entra/groups/:groupId/users` (the client adds `/api` and bearer/session headers).
- Java owns Graph app-only authentication, permissions, pagination, limits and caching. Entra superadmin and any configured user-OID allowlist remain authoritative. Backend Graph configuration lives in ignored `.env.graph.local`, never in an MFE.
- Retrieves the complete backend catalogue, then searches/sorts/filters locally and displays 25/50/100 rows per page. The default is All groups, A–Z, 50 rows. Security-enabled count and group-kind filters have distinct meanings; Microsoft 365 groups can also be security-enabled.
- Shows group name, Object ID, kind, security/mail flags, loading/retry/empty states and Singapore/GMT+8 retrieval time. Refresh honours the backend's five-minute cache and labels cached results accurately.
- Rejects malformed/partial catalogues; errors never show raw credentials, token data or upstream responses. Unmount aborts pending requests and removes the mounted styles/root.
- Select a group name to open `/admin/access/groups/:groupId`. Users shows direct users with name, sign-in name, email and Object ID; Nested Groups links to directly contained groups and further levels. Both lists support search/pagination. This is not a flattened transitive user list; devices/applications are excluded. Microsoft 365 groups cannot contain nested groups.
- Graph can return IDs with null user details when Application `User.ReadBasic.All` is missing; the UI preserves members/counts and shows a notice. Hidden membership needs administrator-approved `Member.Read.Hidden`. Restart the API after new grants to obtain a fresh app token, then refresh the page. Never bypass those restrictions.
- The Directory tab is read-only. Local groups, memberships and role assignments
  are maintained separately in the authenticated RBAC tabs described above.

`src/AccessRights.jsx` owns the page; `src/groupDirectory.js` owns response validation/filtering/messages; `src/styles.js` contains scoped theme styles. Unit/lifecycle tests are in `test/`. Root `scripts/test-mfe-browser.mjs` exercises actual built bundles with synthetic APIs; it is not live Entra sign-in proof.

## Module Access

The Module Access tab manages the Workbench catalogue's allowed roles through
`GET /rbac/module-access` and `PATCH /rbac/module-access/{key}` using the existing
injected client. The backend supplies role choices, edit capabilities, defaults
and optimistic revisions. Admins inspect; superadmins edit. Access Rights is
protected. Saves require an Audit Note; defaults/all-users/selected-roles/no-access
are explicit options. The UI never edits a JSON file or handles database access.

Release the backend module-access migration/API first, then this MFE and the shell
navigation-refresh change. The backend's `docs/module-access.md` describes the
seven-table storage, owner-only deployment Job and existing policy/audit/cache
integration. Existing feature-specific permissions remain authoritative.

Run `npm test`, `npm run build`, and `npm run test:artifact`. The artifact test uses
the package-local jsdom development dependency to mount the production bundle
and check the new tab, forms, version conflicts and read-only capabilities.
