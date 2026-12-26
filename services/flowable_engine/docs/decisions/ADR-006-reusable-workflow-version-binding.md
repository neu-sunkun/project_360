# ADR-006: Reusable workflow version binding

## Context

Calling by process key selects the latest deployment and can silently change an already-published parent.

## Decision

At publication, resolve each selected application child version to its exact Flowable process-definition ID and emit `flowable:calledElementType="id"`. Persist the application dependency beside the BPMN.

## Consequences

Parent versions are deterministic. A parent must be republished to adopt a new child version.

## Alternatives

Latest-by-key and same-deployment coupling were rejected.

## Invocation configuration amendment (2026-10-06)

ADR-011 preserves the exact child-definition pin while allowing parent-owned
element overrides. Override bindings are checked against that exact child XML and
resolved once when the call starts. Changing those bindings requires a new parent
version; old executions/templates are not rewritten. Runtime definition inspection
uses the selected execution's snapshot with its pinned XML, never a newer child.

