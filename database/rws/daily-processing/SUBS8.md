# RWS SUBS8 feed cutover

The RWS batch reads the three checksum-verified PostgreSQL gold mirrors of
SUBS8 CLIADD, CLICHG and CLIDEL. It continues reading gold dimensions for
account eligibility, holders and identity validation. Existing curated facts
remain available for their other consumers.

1. Save the installed capture and master procedure definitions. Use the existing
   RWS write hold and check that no batch is running.
2. Run [the SUBS8 mirror column upgrade](../../gold-client-sources/004_subs8_mirror_columns.sql) as owner in gold. Deploy the matching importer
   and make a gold-only publication. Published metadata includes the contract
   version and checksum-verified mirror counts for the DATEPF business day.
3. Run `021_inhousesystems_subs8.sql` and `022_subs8_identity_evidence.sql` as owner
   in inhousesystems. Refresh the `inhousesystems` and `rws` copy sets before preview.
   The migration preserves the existing ledger and holds writes. It refuses an
   automatic switch if the old planner processed any post-baseline events.
4. Validate with `CALL rws_processing.run_daily_rws_from_gold('PREVIEW');`.
   For a single-business-day validation, set `settings.cutover_date` to that date
   within a transaction, call PREVIEW, compare the planned rows and exceptions,
   and roll back. Keep the original cutover for the separate missed-event preview.
   Review differences and approve the backlog scope before enabling APPLY.
5. After backlog approval, preview against the latest ready publication with
   the original cutover. Review the plan before applying. Use the existing
   guarded batch reversal procedure if a committed replay must be undone.

For a 27 November run, the expected date is 26 November. The default is the last
weekday before the run date. For an upstream holiday or a different publication
calendar, a database owner records the expected date and its evidence in
`rws_processing.source_calendar_override`. The readiness check compares that
date with the publication and the mirrored DATEPF row, then checks the full and
business-day counts for each feed. An empty feed needs upstream evidence recorded
in `rws_processing.source_empty_confirmation`. A presence and count check verifies
the copy of a **nonempty** source snapshot. Independent upstream completion
attestation for nonempty feeds requires a source manifest from the feed owner.
Readiness diagnostics appear in `rws_processing.daily_status.summary` before
event capture. A readiness failure leaves the gold publication available for
other systems and allows a later RWS retry.

The importer retains change descriptions and old/new values for RWS codes 01,
05, 06, 15 and 34, and retains the existing code 64 values for CDB. The source
name evidence is limited to code 15. The ADD mirror carries a source CFD flag.
Clock and compact timestamps normalize to HHMMSS. Missing or invalid times stay
unknown for ordering. CLICHG record numbers are retained as event evidence and
used in the event key. The prior curated-source history is retained separately.

For a masked code 01 event, the planner uses gold's clear identity when both
source masks agree, a single relevant event is recorded for that account and
business date, and a dated gold change confirms the new identity against the
same account and holder. The batch retains the source masks. Cases without that
evidence become exceptions. The code 15 path still requires a clear source value
that agrees with gold.

Rollback before replay restores the original capture, identity and master procedures while
the write hold is in place and restores the prior rule version. The added
columns, local copy tables and diagnostic records can remain during rollback.
If a SUBS8 replay was already committed, first follow the guarded reversal
procedure and reconcile the ledger. For EKS, apply the gold and RWS owner SQL
before enabling the matching images. The inhousesystems job still calls the
expected-publication wrapper followed by the RWS master.
