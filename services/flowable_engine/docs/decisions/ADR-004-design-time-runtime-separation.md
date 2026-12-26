# ADR-004: Design-time and runtime separation

## Context

Flowable entities are engine internals, while the platform needs controlled application contracts.

## Decision

Keep `/api/v1/workflow-definitions` design-time APIs separate from `/api/v1/process-instances` and `/api/v1/tasks` runtime APIs. Return application DTOs only.

## Consequences

The engine can evolve without exposing its persistence model or Java API externally.

## Alternatives

Direct Flowable REST and shared controller/entity models were rejected.



## Creation identity amendment (2026-10-01)

Workflow Service owns automatic workflow-key allocation when creation omits key.
The authoring UI submits name/type/description; the server creates a normalized
name prefix plus definition UUID, retains the unique database constraint, and
uses the canonical key in BPMN and audit. Explicit keys remain compatible for
existing clients. Name edits never re-key an existing definition or execution.
See ../tasks/2026-10-01-workflow-creation-keys.md.
