# mfe-pif-review

Temporary PIF order-review Workbench remote. It lists orders awaiting verification, supports field/client edits, safe email previews, and Submit. The screen asks `/pif-test/reviews/orders/{id}/access` (`{canDecide}`) before allowing edits; dev's guarded first-uploader override permits draft editing for unresolved ownership, while Submit remains blocked until the server confirms ownership. There is no Return, because the confirmed TR verifies their own order.

Dev testing: **Upload sample emails** posts each chosen `.eml`/`.msg` file as a raw body to `/pif-test/intake/emails`
and polls the returned intake status until rejection, extraction failure, an order draft, or a bounded timeout. Accepted
emails become review drafts after extraction; in EKS dev (`PIF_TEST_UPLOADER_ACTS_AS_TR`) the original uploader may edit
their draft, but that does not confirm dealer ownership or enable Submit. The shell nginx allows
11m on that exact path.

It uses contract v1 and an API client scoped to `/pif-test/reviews` and `/pif-test/intake/emails`;
the gateway proxies these endpoints to pif-service.

Run `npm ci`, `npm test`, and `npm run build` in this package. The local preview is served on port 5183.

PIF ops lists timed-out sends and return notices through `/pif-test/reviews/ops-orders`.
Each decision requires a note (at most 2000 characters); Cancel asks for confirmation.
If the server saved the decision but could not update the workflow, the form keeps
the exact outcome and note for retry. Successful decisions refresh the list.
Cancelled orders can be selected in the status filter; audit history includes ops events.

The panel is shown only when `/pif-test/reviews/config` reports `canOpsDecide`, i.e. the caller holds a
PIF ops RBAC role (`PIF_OPS_ROLES` in pif-service). The service still enforces it on every decision.

Tests include the existing Node contract/helper tests and Vitest/Testing Library
tests of the mounted review screen with the host HTTP client mocked. Upload tests
exercise the package's real scoped client and declared API prefixes. This package has
no lint or typecheck script; `npm run build` checks the independent MFE artifact.
