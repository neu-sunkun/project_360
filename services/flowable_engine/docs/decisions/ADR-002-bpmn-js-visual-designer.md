# ADR-002: bpmn-js visual designer

## Context

Authors must create executable workflows from a blank canvas without editing XML or engine details.

## Decision

Use bpmn-js Modeler with an application-controlled palette, properties panel and custom `app` metadata attributes. Use bpmn-js Viewer for runtime diagrams.

## Consequences

BPMN XML remains canonical while engine-specific details are resolved by the backend at publish time.

## Alternatives

XML-first authoring and a proprietary JSON workflow definition were rejected.

