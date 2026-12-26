# DMN output-column editing


## DMN output-column editing (2026-10-01)

Workbench's editable DmnEditor now preserves inner event targets for its own Shadow DOM canvas before dmn-js/Inferno document-level handlers run. This fixes output-header rename popup positioning and premature popup dismissal during column removal. Double-click an output header to edit its display label/output variable name; right-click for native add/remove operations. Published viewers remain immutable and existing modeling/undo rules are unchanged. A real-modeler Shadow DOM regression reproduces the original popup failure and verifies rename/add/remove through saved DMN XML. No service/API/schema change. Source tracking: docs/tasks/2026-10-01-dmn-output-editing.md.


Verification: four relevant UI tests/files passed, including real dmn-js rename/add/remove and saved-XML behavior inside Shadow DOM plus immutable viewer/lifecycle checks. All six UI builds/deployments and served module integrity checks passed. Whitespace checks passed. Browser connection failed because the native bridge was unavailable/untrusted; no rendered browser verification. No service/schema changes, existing decision mutation, staging or commit.
