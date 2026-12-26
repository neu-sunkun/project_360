import React, { useEffect, useRef, useState } from "react";

export default function PdpaDeleteConsent({ apiClient, selectedRecord, onDeleted, onBusyChange, onClear }) {
  const [preview, setPreview] = useState(null);
  const [busy, setBusy] = useState("");
  const [error, setError] = useState("");
  const inFlight = useRef(false);
  const mounted = useRef(true);
  const heading = useRef(null);
  useEffect(() => { mounted.current = true; return () => { mounted.current = false; }; }, []);
  useEffect(() => { setPreview(null); setError(""); }, [selectedRecord]);
  useEffect(() => { if (preview) heading.current?.focus(); }, [preview]);
  const selection = () => ({ accountNumber: selectedRecord.accountNumber, applicantIndex: selectedRecord.applicantIndex ?? null, revision: selectedRecord.revision });

  const review = async () => {
    if (!selectedRecord?.revision || inFlight.current) return;
    inFlight.current = true;
    setBusy("review");
    setError("");
    onBusyChange(true);
    try {
      const { data } = await apiClient.post("/inhouse-systems/pdpa/consents/deletion-preview", selection());
      if (mounted.current) setPreview(data);
    } catch (failure) {
      if (mounted.current) setError(failure.response?.data?.error || "The deletion preview could not be loaded. Try again.");
    } finally {
      inFlight.current = false;
      if (mounted.current) { setBusy(""); onBusyChange(false); }
    }
  };
  const confirm = async () => {
    if (!preview || inFlight.current) return;
    inFlight.current = true;
    setBusy("delete");
    setError("");
    onBusyChange(true);
    try {
      const { data } = await apiClient.delete("/inhouse-systems/pdpa/consents", {
        data: { ...selection(), scopeRevision: preview.scopeRevision, confirmed: true },
      });
      if (mounted.current) { onBusyChange(false); onDeleted(data); }
    } catch (failure) {
      if (mounted.current) {
        // Never retry a destructive request automatically. Require a fresh review after any error.
        setPreview(null);
        setError(failure.response?.data?.error || "Deletion could not be confirmed. Check Accounts List and reload the record before trying again.");
      }
    } finally {
      inFlight.current = false;
      if (mounted.current) { setBusy(""); onBusyChange(false); }
    }
  };
  return <>
    <div className="pdpa-actions">
      <button type="button" className="pdpa-secondary" disabled={Boolean(busy)} onClick={onClear}>Clear Fields</button>
      <button type="button" className="pdpa-primary pdpa-danger" disabled={!selectedRecord?.revision || Boolean(busy) || Boolean(preview)} onClick={review} aria-busy={busy === "review"} title="Review the selected consent and related accounts before deleting">
        {busy === "review" && <span className="pdpa-spinner" aria-hidden="true" />}{busy === "review" ? "Reviewing accounts…" : "Delete"}
      </button>
    </div>
    {preview && <section className="pdpa-delete-confirm" aria-labelledby="pdpa-delete-heading" aria-busy={busy === "delete"}>
      <h4 id="pdpa-delete-heading" ref={heading} tabIndex={-1}>Confirm PDPA consent deletion</h4>
      <p>This will permanently delete <strong>{preview.recordCount} consent record{preview.recordCount === 1 ? "" : "s"}</strong> across <strong>{preview.accountCount} account{preview.accountCount === 1 ? "" : "s"}</strong> from CARS. This cannot be undone here.</p>
      <p className="pdpa-muted">The selected applicant is included, together with existing consents sharing that applicant’s stored NRIC/Passport number, including related CLOSED accounts. Related accounts missing from gold remain excluded. Other people’s consent records and gold data will not be changed.</p>
      <div className="pdpa-table-scroll pdpa-related-scroll" tabIndex={0} role="region" aria-label="Consent records to delete">
        <table><thead><tr><th>Account number</th><th>Applicant</th><th>Scope</th></tr></thead><tbody>
          {preview.items.map(item => <tr key={`${item.accountNumber}-${item.applicantIndex ?? "null"}`}><td>{item.accountNumber}</td><td>{item.applicantIndex ?? "—"}</td><td>{item.selected ? "Selected consent" : "Related same-NRIC consent"}</td></tr>)}
        </tbody></table>
      </div>
      <div className="pdpa-actions">
        <button type="button" className="pdpa-secondary" disabled={Boolean(busy)} onClick={() => setPreview(null)}>Cancel deletion</button>
        <button type="button" className="pdpa-primary pdpa-danger" disabled={Boolean(busy)} onClick={confirm} aria-busy={busy === "delete"}>
          {busy === "delete" && <span className="pdpa-spinner" aria-hidden="true" />}{busy === "delete" ? "Deleting consent…" : "Confirm deletion"}
        </button>
      </div>
      {busy === "delete" && <p role="status">Deleting the reviewed consent records from CARS…</p>}
    </section>}
    {error && <p className="pdpa-list-error" role="alert">{error}</p>}
  </>;
}
