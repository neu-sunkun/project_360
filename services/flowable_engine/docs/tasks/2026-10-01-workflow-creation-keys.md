# Workflow creation layout and automatic keys

## Request and implementation

Fix the separated workflow-type labels/radio controls and remove the creation
Key field. The Workbench NewWorkflowPage now requests only Name, Workflow type
and Description. Source CreateWorkflowRequest.key is optional; the Workflow
Service generates the canonical key and uses it in the definition, blank BPMN
process/diagram references and existing creation audit. Explicit keys remain
accepted for compatibility; existing workflows are never re-keyed.


## Workflow creation keys and type selector (2026-10-01)

Workflow creation no longer asks authors for a Key. Workbench submits name,
workflow type and description; Workflow Service generates a stable key when key
is omitted. The name is Unicode-normalized, accents removed, ASCII words joined
with underscores and lowercased. Empty/non-Latin-only names use workflow; a
leading digit receives workflow_. The base is capped at 87 characters and
followed by the definition UUID without hyphens, keeping the complete key at
most 120 characters and satisfying BPMN's letter-first key rule. Same-name
workflows get independent keys without a check-then-allocate name counter.
Existing keys and metadata renames never change identity. Explicit valid keys
remain supported for existing API clients/fixtures; invalid explicit keys retain
request validation. Copy keeps its existing independent key policy.

The Workflow type choices now use scoped, compact selectable cards with the
radio beside its label, a shared radio name, visible focus, and a grid that
stacks when the workspace is narrow. Their CSS overrides the generic label/input
rules that had separated labels from full-width radio inputs. NewWorkflowPage
uses responsive-page and new-workflow-page; other form layouts are unchanged.
Current Phase 1/2 boundaries and version immutability remain unchanged.


## Files

- Source workflowdefinition/api/CreateWorkflowRequest.java.
- Source workflowdefinition/application/WorkflowDefinitionService.java.
- Source acceptance/DefinitionAuditAcceptanceTest.java.
- Workbench frontend/workflow-platform/src/pages/NewWorkflowPage.tsx and tests.
- Workbench api/client.ts and scoped workflow-type styles in styles.css.

## Verification

Final results and local deployment are recorded in HANDOFF.md.
No migration or Case API/Notification Service change is required.


### Final verification and deployment (2026-10-01)

- Workflow Service Maven verify: 41 tests, 40 passed, one PostgreSQL Testcontainers test skipped because the isolated Maven container has no Docker socket. Build succeeded.
- Workbench Workflow UI: 109 tests across 36 files passed. All six Workflow UI images and Workflow Service image built successfully.
- Workflow Service was recreated and reported healthy. All six Workflow UI containers were recreated. Served JS/CSS SHA-384 integrity matched their manifests on ports 5178, 5179, 5180, 5181, 5183 and 5184; the workflow bundle contains the updated type selector and omits the old creation-key helper.
- Live Workbench gateway POST /api/services/workflow-platform/api/v1/workflow-definitions accepted creation without a key; same-name drafts received distinct readable keys and a metadata rename retained the original key. Four temporary drafts from verification were deleted; append-only definition audit records remain as designed.
- Source and Workbench diff whitespace checks passed. Source Compose configuration validated. Source Graphify code refresh succeeded (1902 nodes, 5065 edges, 145 communities); community labels may need regeneration after label changes.
- Rendered browser verification was unavailable because the browser bridge was not trusted/available. Layout is covered by component tests and deployed asset checks, but no visual browser result is claimed.
- No database migration, case data change, publication, workflow execution, commit or staging was performed. Refresh Workbench to load the updated module assets. Phase 1/2 scope is unchanged.
