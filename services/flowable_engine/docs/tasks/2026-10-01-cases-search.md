# Cases search


## Cases search (2026-10-01)

GET /api/v1/cases/page accepts optional search (maximum 200 characters). Case API trims the term and applies a parameterized case-insensitive literal substring filter to case number, request type name/code, stored status and creator. Search count and rows use identical joins/filter with existing stable ordering, maximum page size 100 and zero-based pagination. Blank search preserves the existing contract; the legacy array endpoint is unchanged. Workbench Search/Clear reset to page zero while retaining page size and refreshing only visible cases in batches of five. No migration or Workflow/Notification Service change. Search does not query payload, workflow names or assignees. Source files: CaseController.java, CaseService.java, CaseServicePaginationTest.java. Current Phase 1/2 remains unchanged.


Verification/deployment: 11 Cases UI tests passed; Case API Maven verify ran 20 tests with 18 passed and two Testcontainers database tests skipped because the isolated container lacks a Docker socket. Backend image and all six UI images built; Case API is healthy and UIs deployed. Live read-only Workbench gateway checks passed for case-number search, case-insensitive matching, filtered counts/paging, literal special characters and no results. Served Cases bundle integrity/search control verified. Both repositories whitespace checks passed. No schema migration, case mutation, staging or commit. Browser-rendered QA was not performed.
