# ADR-001: Workflow/Email in the Workbench SPA, Cases as MFE

Status: accepted and implemented 2026-10-08 for this checkout.

## Context

Workflow and Email should use the existing Workbench navbar, sidebar, auth and routing with one frontend build/deployment. Cases must retain independent manifest MFE delivery. The user explicitly chose shared source without publishing packages and requested the flowable/, mfe-cases/ and flowable-shared-components/ folders. The latest gateway branch and other business features must be preserved.

## Decision

frontend/package.json and its lockfile own the shell, local Workflow/Email routes and shared-source dependencies. flowable/ is an organizational folder, not a separate application build. Cases uses its own Vite library build/config and generated manifest but compiles the same shared source from a repository-root build context. This is an explicit exception to the original root MFE rule that dependencies and source must be package-local.

Keep React 18 and existing MSAL/auth wiring in the destination; adapt the imported Workflow source where React 19 tests or DMN JSX declarations conflict. Keep Cases on the existing custom manifest contract rather than introducing a new federation framework. Extend the loader additively for same-origin manifests and integrity-verified CSS while retaining old JS-only manifests/cache/retry.

Add three authenticated application-service paths to the existing gateway dispatcher, preserve stream ordering and verified actor/security guards, and proxy Cases static assets on the same origin. Preserve original backend startup, session behavior and five business MFE packages. Domain services and databases are outside this migration.

## Consequences

Workflow or Email releases require rebuilding/deploying the complete Workbench SPA. Cases-compatible UI changes need only the Cases artifact. Shared-source changes require rebuilding whichever consumers use them; controlled rollouts use immutable application artifacts rather than shared-package versions. There is no shared-package server/release step.

Cases lives at repository-root mfe-cases/ beside frontend/ and is independently built/deployed, but not an independently installable source package: its Docker context and CI source inputs include frontend/package*.json and flowable-shared-components/. Watch shared-source changes in both consumer pipelines. Preserve source/API compatibility during staggered deployments. Existing root MFEs retain their package-local rules.

See [the integration guide](../workflow-spa-integration.md) for verification and remaining live-environment checks.

## Local hosting implementation (2026-10-08)

For Docker testing, the frontend image now executes the combined SPA build and serves compiled assets with nginx rather than a Vite development server. Preserve SPA deep-link fallback and proxy `/api/` plus `/ui/cases/` before fallback. This does not change the independent Cases release boundary. The repeatable deployment script deliberately reuses infrastructure/volumes and only replaces selected applications; separately owned service and identity-provider configuration remains outside ordinary UI deployment.

## Workflow incident navigation amendment (2026-10-12)

The existing supervisor module key/path now opens all Workflow Service incidents
in the SPA. The prior Notification DLQ page moves to a child route beneath that
same registered module, retaining its separate API/recovery ownership. Both
routes remain governed by the existing role-filtered registry and authenticated
host client; no new remote or domain service is introduced. See
[Workflow Incidents](../workflow-incidents.md).
