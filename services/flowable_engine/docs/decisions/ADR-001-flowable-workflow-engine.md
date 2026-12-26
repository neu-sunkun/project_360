# ADR-001: Flowable workflow engine

## Context

Phase 1 needs standards-based BPMN execution, user tasks, history and parent/child process composition.

## Decision

Embed Flowable Open Source 8 in the Workflow Service and access it only through Flowable service APIs behind application services.

## Consequences

Flowable controls runtime state and owns its schema. The application does not manipulate `ACT_*` tables.

## Alternatives

A custom state machine and direct Flowable REST exposure were rejected because both violate the platform boundaries.

