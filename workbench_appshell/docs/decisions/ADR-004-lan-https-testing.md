# ADR-004: Opt-in LAN HTTPS for the local Workbench

Status: implemented hosting configuration, 2026-10-08; remote sign-in acceptance pending.

## Context

The user requested sharing the Docker Workbench through the PC IP while retaining
Microsoft login. HTTP LAN origins do not meet Entra redirect requirements or the
secure-context requirement used by the MFE integrity loader. Existing business
manifest URLs also point at localhost.

## Decision

Add an opt-in TLS listener to the existing frontend nginx container on 5443, bound
to the selected LAN IP, retaining local HTTP 5173. Generate and mount a registry
with relative MFE asset addresses; proxy only explicit known services. Compile
origin-based login/logout redirects only for the LAN build. Register that exact
HTTPS URI in the existing frontend Entra app, preserve roles/authentication, and
require trusted TLS on each client. No domain-service or MFE rebuild is needed.
Keep certificate keys and machine settings ignored and mounted, never in images.

## Consequences

The normal deployment command retains the optional LAN override and reuses
the mounted registry. Registry regeneration is an explicit setup/API operation
after source review (frontend-only separation amendment, 2026-10-14). Use PowerShell 7. Local testing certificates require client
trust and renewal; long-lived sharing should use an IT-managed certificate/address.
An IP change requires aligned certificate, Entra URI, Docker bind and firewall.
Remote accessibility/login remain unverified until another client tests them.
See [LAN instructions](../../local-deployment/LAN-ACCESS.md).

## Deployment checkout update (2026-10-12)

The local hosting checkout is now `C:/Projects/WorkflowSystem/DEV/Workbench/workbench_appshell`
on `dev` at the cutover. LAN setup continues to enforce that branch; local UI
deployment now requires `feature/workbench_ui_update` (2026-10-14). Retain the existing TLS
identity and ignored configuration while regenerating checkout-specific mount
paths. This changes the source of application builds, preserving the same Compose
project, infrastructure, data, origins and authentication boundaries.

## Frontend-only separation amendment (2026-10-14)

UI maintenance must preserve the existing registry/TLS/lan.env byte-for-byte and
never invoke setup-lan automatically: the registry is consumed by the running
API, so rewriting it during a UI update would change API navigation. Explicit
setup continues to require a reviewed ModulesConfigPath; API CORS/registry
cutover belongs to the independent API repository. Old lan.env files without
LAN_MODULES_SOURCE remain valid for UI maintenance. No listener/origin/role or
certificate changes are introduced.
