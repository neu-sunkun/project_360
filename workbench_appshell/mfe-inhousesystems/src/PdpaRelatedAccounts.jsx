import React, { useEffect, useState } from "react";

const show = value => value == null || value === "" ? "—" : String(value);

export default function PdpaRelatedAccounts({ apiClient, accountId, selectedRecord = null }) {
  const [page, setPage] = useState(0);
  const [data, setData] = useState({ items: [] });
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState("");
  const [retry, setRetry] = useState(0);

  useEffect(() => {
    let active = true;
    const controller = new AbortController();
    setLoading(true);
    setError("");
    setData({ items: [] });
    const request = selectedRecord
      ? apiClient.post("/inhouse-systems/pdpa/consents/update-preview", {
        accountNumber: selectedRecord.accountNumber, applicantIndex: selectedRecord.applicantIndex ?? null, revision: selectedRecord.revision,
      }, { signal: controller.signal })
      : apiClient.get(`/inhouse-systems/pdpa/available-accounts/${encodeURIComponent(accountId)}/related-accounts`, {
        params: { page, size: 50 }, signal: controller.signal,
      });
    request.then(({ data: result }) => { if (active) setData(result); })
      .catch(failure => {
        if (active) setError(failure.response?.status === 404 || failure.response?.status === 409 ? "The selected account or consent has changed. Reselect the account." : "Related accounts could not be loaded. Please try again.");
      })
      .finally(() => { if (active) setLoading(false); });
    return () => { active = false; controller.abort(); };
  }, [apiClient, accountId, selectedRecord, page, retry]);

  return (
    <section className="pdpa-related-accounts" aria-label="Other accounts with the same NRIC">
      <h4>Multiple Accounts</h4>
      <p className="pdpa-related-help">{selectedRecord ? "Existing PDPA records matched by the selected applicant's NRIC. Missing consents will not be created." : "Accounts matched by the selected identity in gold or existing CARS consents. Create will overwrite existing matching consents and create missing ones."} Related closed accounts are excluded. Eligibility is checked again when saving; other applicants' consents are not changed.</p>
      {loading && <p role="status">Checking for other accounts…</p>}
      {error && <><p className="pdpa-list-error" role="alert">{error}</p><button type="button" className="pdpa-secondary" onClick={() => setRetry(value => value + 1)}>Retry</button></>}
      {!loading && !error && !data.items.length && <p role="status">{data.missingIdNumber ? "The selected account has no ID number available for this check." : "No other non-closed accounts were found with the same ID number."}</p>}
      {!loading && !error && data.items.length > 0 && <>
        <div className="pdpa-table-scroll pdpa-related-scroll" tabIndex={0} role="region" aria-label="Related accounts list">
          <table><thead><tr>{(selectedRecord ? ["Account number", "Applicant", "Action"] : ["Account number", "Account name", "Account group code", "Category", "Status"]).map(label => <th key={label}>{label}</th>)}</tr></thead>
            <tbody>{data.items.map((account, index) => <tr key={`${account.accountNumber}-${account.applicantIndex ?? account.accountId}-${index}`}><td>{show(account.accountNumber)}</td>{selectedRecord ? <><td>{show(account.applicantIndex)}</td><td>Update existing consent</td></> : <><td>{show(account.accountName)}</td><td>{show(account.accountGroupCode)}</td><td>{show(account.accountCategory)}</td><td>{show(account.accountStatus)}</td></>}</tr>)}</tbody>
          </table>
        </div>
      </>}
      {!loading && !error && (data.items.length > 0 || data.hasPrevious) && <div className="pdpa-list-pagination">
        <span>{selectedRecord ? `${data.items.length} related consent record(s) · ${data.recordCount} record(s) in the update batch including the selected consent` : `Page ${page + 1} · ${data.items.length} other accounts shown`}</span>
        {(data.hasPrevious || data.hasNext) && <div><button type="button" className="pdpa-secondary" disabled={!data.hasPrevious} onClick={() => setPage(value => value - 1)}>Previous</button><button type="button" className="pdpa-secondary" disabled={!data.hasNext} onClick={() => setPage(value => value + 1)}>Next</button></div>}
      </div>}
    </section>
  );
}
