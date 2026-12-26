# Java backend separation — local verification

Completed 13 October 2026 in the TROP checkout. This is local acceptance evidence, not EKS or real Microsoft MFA acceptance.

## What changed

- API moved from embedded Node/Express source to independent `workbench_backend`: Java21, Spring Boot3.5.16, Maven wrapper, Docker image and Git root. No frontend/TODP runtime or compile dependency.
- Frontend/MFEs retain their original HTTP routes and injected client. UI Compose and release/test scripts no longer build/start the backend. Java uses port4000 and the existing `backend` network alias.
- Existing PostgreSQL/Redis/CSV/PIF volumes and schemas remain. Operator-only Node import tools moved into the API repo; they are not part of the Java runtime. No imports or realm resets were run.
- Existing Keycloak container is untouched; its original tracked import file remains unchanged at the bound path for safe restart. New infrastructure configuration has its own realm copy; do not recreate that dev container without preserving its embedded users/state.
- Multi-root VS Code workspace: `C:/Users/raynerchia/Documents/TROP/360-platform.code-workspace`.

## Passed checks

- 354 UI tests: 34 Node host, 244 Vitest Workflow/Email/Cases, 76 business remote tests. SPA and all seven MFE builds/artifact checks passed.
- 16 Java tests: signed Entra versions/negative auth/session cases, raw gateway/M2M/actor/recovery, restricted live reads, disposable-database PDPA family/rollback/audit, asynchronous CSV/notification/preferences and report extension registry. All passed, no skips in the opt-in run.
- 22 signed API parity/functional checks against a frozen current-source Node reference, plus real built-MFE browser checks for profiles/accounts/PDPA tabs/Master Search linkage/PIF/Reporting. Stream returned the expected notification event with an existing signed session.
- Export fixture generated 2,103 synthetic rows across multiple batches; cancellation, ownership, formula safety, one-hour expiry/cleanup and notification delivery were checked.
- Actual running Java container verified gold/pdpa/centralised_address/workbench/export/notification pools and real SELECT permissions. Gold/CA roles remain default read-only; PDPA write/audit grants remain present.
- After cutover: 22 shell/deep-link/manifest/SHA-384/auth/proxy checks passed. Java and shell healthy; 14 existing UI/infrastructure/pgAdmin container IDs unchanged.
- Live CARS counts preserved: 52,111 consent records, 10 audit events. Existing PIF store remained empty. Export/PIF mounts retain their original volume names.

## Rollback

The original Node API container `workbench_appshell-backend-1` is stopped, not deleted. Stop Java first, then start that container. Local rollback image: `workbench-backend-rollback:20261012`. Original source/config/dependencies are recoverably archived in ignored `workbench_backend/.local/legacy-node-backend`; the smaller baseline remains there too. Never run both PIF writers/workers simultaneously. No commits, remote repository or push were created.

## Limits

Configured external Workflow/Case/Notification services were already offline locally and remain so; `/ready` is degraded for those upstreams, not database connectivity. Mock gateway/SPA tests passed, but live domain-service operations need their stacks running. Actual Microsoft MFA/SSO, optional LAN and EKS must be verified with their real origins/secrets/services; no authentication bypass was introduced.

Historical Node instructions were retained under `docs/history/`; current operating commands are in the root README and independent Java README.
