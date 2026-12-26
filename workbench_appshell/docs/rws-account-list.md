# RWS account list

The 23 October 2026 UI update keeps account/client profile links, nationality, residence, PR, dealer and remarks columns in the main table. The Actions column contains View/Hide. Only the expanded row shows Channel, Block account, Block date and Block remarks, alongside Edit Input and Delete Input actions. One row is expanded at a time, keyed by list position so multiple inputs for the same account remain distinct. Loading a new search/page clears expansion. The expanded area has an accessible View/Hide relationship and wraps fields/actions at narrow widths.

This is UI-only and uses the existing account response; no extra request is needed to expand a row. The operation buttons pass the exact loaded record and revision through the existing selection flow. No backend/database changes or live record mutations are needed.

RWS date is a visible column immediately after Dealer name, using the existing rwsDate value. Remarks was subsequently moved into the expanded details alongside Channel and block information. Expanded details now span all ten table columns.

Validation: 20 package tests, production build and contract/SHA-384 checks passed. A synthetic browser check covered collapsed initial state, all four fields and both actions in View, switching between two inputs with the same account number, pagination resetting expansion and Edit Input loading the selected record. Only mfe-inhousesystems is replaced for this release. Rollback image: `workbench_appshell-mfe-inhousesystems:before-rws-list-view-20261023`.
