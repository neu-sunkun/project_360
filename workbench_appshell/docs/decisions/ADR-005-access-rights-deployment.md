# ADR-005: Include Access Rights in deployment

Date: 2026-10-22. Status: accepted by the user's explicit deployment request.

## Context

The Access Rights implementation exists, but the mounted local LAN registry still
marks access as an internal placeholder. Java has no /ui/admin asset proxy and the
dev deployment descriptors omit this module. This leaves an empty page despite
the independently available RBAC API and data.

## Options

Keep a placeholder, embed the page in the shell, or release the existing MFE using
the established local service and cloud static-copy delivery model.

## Decision

Release mfe-admin independently. Activate only the access registry entry with
type federated, /admin/access, admin/superadmin roles and same-origin assets.
Java exposes only manifest/hashed JavaScript with a bounded upstream timeout,
without forwarding user credentials. Data and writes retain existing RBAC guards.
Use the shared cloud MFE Dockerfile with MFE=mfe-admin and
NODE_IMAGE=node:26.9.0-alpine; other MFEs retain the default Node20 builder.
Add mfes.access and matching gateway MFE_KEYS.

Toolchain update (2026-11-06): all shell/MFE builders now use Node26.13.0,
including the shared Dockerfile default and Admin's explicit override.

## Consequences

Local replacement affects Java API and mfe-admin only. Keep prior images, exact
registry backup and saved overlays. Cloud retains the existing frontend
init-container copy model, resource/security settings and same browser origin;
no new static service/pod, secret, schema or scheduler. The optional Java cloud
asset proxy uses the existing frontend:8080 /modules/access path. Cloud rollout
and real signed-in acceptance require separate evidence.
