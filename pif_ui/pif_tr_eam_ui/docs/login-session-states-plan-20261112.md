# PIF login session states implementation plan

Approved specification: the 12 November user brief, including its exact messages,
cookie flags, Origin checks, prompt rules and release boundaries.

1. Back up shared source/tests and both Nginx folders before editing. Record the
   active repositories, existing changes, container images and Compose overlays.
2. Backend: extend `PortalAuthentication` and `PortalController`; test marker
   validation, three anonymous codes, prompt selection, switch Origin/logout/safe
   return behavior, exact session-cookie forwarding and explicit logout. Run
   `mvn -B -ntp verify` with Java 21 before building the runtime image.
3. Shared UI: render the approved cards from the anonymous error code, retaining
   links, auth error and retry behavior. Add the native switch form. Run the
   shared Vitest command and both production builds. Backend and UI edits have
   separate owners in the existing worktree; no Git history changes.
4. Add a browser regression under `shared/tests/` using already-installed
   Playwright. Use actual portal APIs and intercept only Microsoft navigation.
   Cover both portals, all three states, redirect prompts and switch POST.
5. Review the integrated security changes independently. Verify Nginx routing and
   browser CSP behavior; change Nginx only if the new flow requires it.
6. Tag the three running images for rollback, preserve current private overlays,
   back up the PIF database, run the migration gate, replace only the backend,
   then TR/EAM. Check readiness, Nginx configuration and both login screens.
7. Record actual checks, failures/skips, files, release and remaining limitations
   in `docs/login-session-states-report-20261112.md` unless another output path
   is supplied. Keep cookie values, tokens and credentials out of artifacts.

No shared-service, Workbench, Source, credential, kind, dependency, schema or
business-action changes are authorized. No commit, branch, stash or push.
