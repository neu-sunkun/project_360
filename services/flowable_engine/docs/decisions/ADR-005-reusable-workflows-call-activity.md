# ADR-005: Reusable workflows use Call Activity

2026-10-15 extension: [ADR-016](ADR-016-workflow-dependency-review.md) adds direct-caller draft preparation/review after reusable publication. Native Call Activity, immutable published pins and acyclic dependencies remain required. Draft preparation never publishes or cascades an unpublished reusable.

## Context

Reusable processes must be independently authored and reused by multiple parents.

## Decision

Model Reusable Flow as BPMN Call Activity. Flowable creates the child process, waits, maps output and resumes the parent natively.

## Consequences

Parent and child BPMN remain separate and runtime history preserves their relationship.

## Alternatives

Copying child nodes and manually starting a process from a service task were rejected.

## Invocation override amendment (2026-10-06)

ADR-011 adds optional validated element/property/value inputs on the Call Activity.
The child snapshot is passed through a native Flowable input mapping; task APIs and
activity adapters apply supported values for that invocation. Parent/child BPMN
remain independent, with no copied nodes, manual child starts or cached-model edits.

