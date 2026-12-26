# ADR-003: Draft and publish versioning

## Context

Authors need editable work while running process definitions must remain stable.

## Decision

Store drafts and published versions in application tables. Saving never deploys. Publishing changes the current draft to immutable `PUBLISHED`; later edits start a new numbered draft copied from the latest published version. Use optimistic locking for draft saves.

## Consequences

Published content cannot be overwritten and concurrent draft edits fail explicitly. The UI may present a single Edit action, but it creates the next versioned draft automatically. Physical deletion is limited to definitions that have never been published so execution history and pinned references remain stable.

## Alternatives

Deploy-on-save and mutable published versions were rejected.
