# Java API separation

This guide's certificate/trust requirements remain applicable. Supply `-ModulesConfigPath` explicitly to setup-lan.ps1. Deploy UI using `-Services frontend`; deploy Java CORS/module-registry mounts separately with its `compose/compose.lan.yml` and the same generated lan.env. Older combined `-Services backend,frontend` commands are superseded. UI maintenance preserves existing TLS/lan.env/registry without refreshing it;
Java cutover is complete; API now uses the existing LAN CORS/registry mounts. See docs/deployment.md.

# Workbench LAN testing over HTTPS

Prepared on 2026-10-08 for PC `10.160.102.6`. The deployment checkout moved to
`C:/Projects/WorkflowSystem/DEV/Workbench/workbench_appshell` on 2026-10-12.
As of 2026-10-14, local UI deployment requires `feature/workbench_ui_update`;
the separate LAN setup helper still requires `dev`. UI deployment reuses existing
TLS material, LAN settings and registry without running setup.
Shared address: **https://10.160.102.6:5443**. Local **http://localhost:5173** remains available.
This is private-network testing; users must be able to route to this PC, which must remain running.

## Deployment

Use PowerShell 7 (`pwsh`). From the repository root:

```powershell
./local-deployment/setup-lan.ps1 -LanIp 10.160.102.6 -ModulesConfigPath <reviewed-absolute-modules.json>
./local-deployment/deploy-local.ps1 -Services frontend
```

`setup-lan.ps1` creates ignored `deployment/lan.env`, a deployment registry copied
from the explicitly reviewed API registry and a local testing TLS certificate. The signing
CA private key is discarded; only the server key is saved. The server certificate
expires after 90 days. Repeated setup preserves the certificate and validates its
IP/expiry. Renew/reissue and redistribute the public root before expiry or an IP
change; an internal company certificate is preferable for longer-lived hosting.

`deploy-local.ps1` automatically includes `compose.lan.yml` whenever `lan.env`
exists and reuses the existing deployment registry without rewriting it.
Registry refresh is an explicit setup/API operation; ordinary UI maintenance
works with older lan.env files that have no LAN_MODULES_SOURCE.
This retains the TLS listener during subsequent application updates. It mounts TLS
material read-only, publishes 5443 on this exact LAN IP, and preserves existing
credential mounts, service networks, volumes and independently built MFEs.

The frontend build uses the non-secret `WORKBENCH_ENTRA_REDIRECT_URI=origin` override.
Login/logout therefore return to the origin the browser opened. Normal builds
retain the existing configured redirect. The gateway deployment registry uses
relative `/ui/.../manifest.json` URLs for supported LAN modules. Nginx proxies a fixed list
of business asset services and the existing Cases proxy. No remote rebuild is
required. Navigation roles, bearer authentication, task permissions and SSE remain
unchanged. The gateway accepts the localhost and this HTTPS origin in CORS.

## Required Entra registration

Frontend application/client ID: `2049b968-1864-4ad1-a385-38eb417098d5` (public application identifier).

An app owner/admin must open [Microsoft Entra](https://entra.microsoft.com/), find
this application under **App registrations**, and open **Authentication**.
Under **Single-page application**, add exactly:

```text
https://10.160.102.6:5443
```

Keep `http://localhost:5173`. The HTTPS listener alone does not register this URI;
an unregistered redirect fails with `AADSTS50011`. Microsoft requires HTTPS for
non-localhost HTTP-based redirects; see [the official requirements](https://learn.microsoft.com/en-us/entra/identity-platform/reply-url).
No permissions, users, roles, consent or secrets need to change for this redirect.

## Certificate trust on each Windows test PC

Share ONLY `.local/lan/tls/workbench-lan-root.cer`, the public testing root.
Do not share `server.key`, server credentials or the whole `.local` folder.
Verify the public certificate fingerprint with the host before installing it.
On each PC, including this host if opening the HTTPS URL, install it into the
current user's **Trusted Root Certification Authorities** store:

```powershell
certutil -user -addstore Root C:\path\to\workbench-lan-root.cer
```

Managed company PCs may require IT to distribute/trust it. A certificate warning
must be resolved by trusting the certificate, rather than skipping browser
certificate validation. When testing ends, remove this particular root certificate
from the user's trust store. The app does not change trust stores automatically.

## Windows Firewall

In an administrator PowerShell 7 terminal, run:

```powershell
./local-deployment/setup-lan.ps1 -LanIp 10.160.102.6 -ModulesConfigPath <reviewed-absolute-modules.json> -ConfigureFirewall
```

This idempotently creates/enables `Workbench-LAN-HTTPS-5443`, allowing inbound TCP
5443 only to `10.160.102.6`, from `LocalSubnet`, on Domain/Private profiles. It does
not change Public-profile rules or open backend/database/service ports. Corporate
policy can still block traffic. Users on another routed subnet/VPN need an IT
approved source range rather than a global firewall opening.

From another PC:

```powershell
Test-NetConnection 10.160.102.6 -Port 5443
```

Then open the shared HTTPS URL, sign in using the user's own account and check
Workflow, Email, Cases and notifications. Host-side HTTP checks do not prove
another PC can reach it or that Entra registration/client trust has been completed.

## Disable LAN hosting

```powershell
Move-Item -LiteralPath deployment/lan.env -Destination .local/lan/lan.env.disabled
./local-deployment/deploy-local.ps1 -Services frontend
```

Remove only `Workbench-LAN-HTTPS-5443` from Windows Firewall and the particular
public testing root from client trust stores. Keep application data/volumes and
other firewall/certificate entries. When the IP changes, also update Entra's SPA
redirect, the certificate SAN, deployment address and scoped firewall address.

Public root SHA-256 for this deployment: `7A3B3E3E00BFB48374649221368EB2E8ED09F02B63BA3A2E55FD5BBE11599531`.
