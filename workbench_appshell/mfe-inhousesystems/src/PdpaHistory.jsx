import React, { useEffect, useRef, useState } from "react";
import { formatDateTime as time } from "./utils/dateTime";

const emptyFilters = () => ({ accountNumber: "", actorUsername: "", action: "", dateFrom: "", dateTo: "" });
const labels = { consentDate: "Consent date", updatedDate: "Consent updated date", phoneIndicator: "Phone",
  textMessageIndicator: "Text message", faxIndicator: "Fax", remark: "Remark" };
function Value({ field, value, absent }) {
  if (absent) return <span className="pdpa-history-absent">Record does not exist</span>;
  if (field.endsWith("Indicator")) {
    const label = value === 1 || value === "1" ? "Yes" : value === 0 || value === "0" ? "No" : "—";
    return <span style={{ fontWeight: 650, color: label === "Yes" ? "var(--wb-teal, #0d6e56)" : label === "No" ? "var(--wb-red, #c0392b)" : undefined }}>{label}</span>;
  }
  return <span style={{ whiteSpace: "pre-wrap", overflowWrap: "anywhere" }}>{field === "sourceUpdatedAt" ? time(value) : value == null || value === "" ? "—" : String(value)}</span>;
}

export default function PdpaHistory({ apiClient, onSourceState, initialOperationId }) {
  const initialFilters = () => ({ ...emptyFilters(), ...(initialOperationId ? { operationId: initialOperationId } : {}) });
  const [filters, setFilters] = useState(initialFilters);
  const [criteria, setCriteria] = useState(initialFilters);
  const [page, setPage] = useState(0);
  const [refresh, setRefresh] = useState(0);
  const [data, setData] = useState({ items: [], hasPrevious: false, hasNext: false });
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState("");
  const [expandedId, setExpandedId] = useState(null);
  const [detail, setDetail] = useState(null);
  const detailVersion = useRef(0);
  const detailController = useRef(null);
  useEffect(() => () => { detailVersion.current += 1; detailController.current?.abort(); }, []);
  useEffect(() => {
    let active = true;
    const controller = new AbortController();
    detailVersion.current += 1;
    detailController.current?.abort();
    setExpandedId(null);
    setDetail(null);
    setLoading(true);
    setError("");
    apiClient.post("/inhouse-systems/pdpa/audit-history/search", { ...criteria, page, size: 50 }, { signal: controller.signal })
      .then(({ data: result }) => { if (active) { setData(result); onSourceState?.("PostgreSQL connected"); } })
      .catch(failure => { if (active) { setData({ items: [], hasPrevious: false, hasNext: false }); setError(failure.response?.data?.error || "Audit history could not be loaded. Try again."); if (failure.response?.status !== 400) onSourceState?.("Source unavailable"); } })
      .finally(() => { if (active) setLoading(false); });
    return () => { active = false; controller.abort(); };
  }, [apiClient, criteria, page, refresh, onSourceState]);

  const loadDetail = async id => {
    const version = ++detailVersion.current;
    detailController.current?.abort();
    if (expandedId === id && !detail?.error) { setExpandedId(null); setDetail(null); return; }
    setExpandedId(id);
    setDetail({ loading: true });
    const controller = new AbortController();
    detailController.current = controller;
    try {
      const { data: event } = await apiClient.get(`/inhouse-systems/pdpa/audit-history/${encodeURIComponent(id)}`, { signal: controller.signal });
      if (version === detailVersion.current) setDetail({ event });
    } catch (failure) {
      if (version === detailVersion.current) setDetail({ error: failure.response?.data?.error || "Audit details could not be loaded. Select Show changes to retry." });
    }
  };
  const submit = event => { event.preventDefault(); setPage(0); setCriteria({ ...filters }); };
  const reset = () => { setFilters(emptyFilters()); setCriteria(emptyFilters()); setPage(0); };
  const change = (field, value) => setFilters(current => ({ ...current, [field]: value }));
  return <>
    <div className="pdpa-list-heading"><div><h3>PDPA DNC Consent History Log</h3><p>Review successful Create, Update and Delete operations. Times and date filters use Singapore time (GMT+8).</p></div><span>{loading ? "Loading…" : `${data.items.length} shown`}</span></div>
    {criteria.operationId && <p className="pdpa-action-message" role="status">Showing the operation linked from your notification. Select Reset to view all history.</p>}
    <form className="pdpa-list-search pdpa-history-filters" onSubmit={submit}>
      <label>Account number<input value={filters.accountNumber} maxLength={7} onChange={event => change("accountNumber", event.target.value)} placeholder="Full or partial Clino" /></label>
      <label>Changed by<input value={filters.actorUsername} maxLength={50} onChange={event => change("actorUsername", event.target.value)} placeholder="Login account name" /></label>
      <label>Action<select value={filters.action} onChange={event => change("action", event.target.value)}><option value="">All actions</option><option value="CREATE">Created</option><option value="UPDATE">Updated</option><option value="DELETE">Deleted</option></select></label>
      <label>From date (GMT+8)<input type="date" value={filters.dateFrom} onChange={event => change("dateFrom", event.target.value)} /></label>
      <label>To date (GMT+8)<input type="date" value={filters.dateTo} onChange={event => change("dateTo", event.target.value)} /></label>
      <button type="submit" className="pdpa-primary" disabled={loading} aria-busy={loading}>{loading && <span className="pdpa-spinner" aria-hidden="true" />}{loading ? "Loading history…" : "Search history"}</button>
      <button type="button" className="pdpa-secondary" disabled={loading} onClick={reset}>Reset</button>
      <button type="button" className="pdpa-secondary" disabled={loading} onClick={() => setRefresh(value => value + 1)}>Refresh</button>
    </form>
    {error && <p className="pdpa-list-error" role="alert">{error}</p>}
    <div className="pdpa-table-scroll pdpa-history-scroll" tabIndex={0} role="region" aria-label="PDPA audit events">
      <table><thead><tr><th>Date / Time (GMT+8)</th><th>Action</th><th>Account number</th><th>Applicant</th><th>Changed by</th><th>Operation</th><th>Changes</th></tr></thead>
        <tbody>{loading ? <tr><td colSpan={7} className="pdpa-table-empty" role="status">Loading audit history…</td></tr> : data.items.length === 0 ? <tr><td colSpan={7} className="pdpa-table-empty">{error ? "History unavailable." : "No audit events match this view. Tracking starts when audited PDPA writes are enabled; earlier changes are not reconstructed."}</td></tr> : data.items.map(item => <React.Fragment key={item.id}>
          <tr><td>{time(item.occurredAt)}</td><td><span className={`pdpa-history-action pdpa-history-${item.action.toLowerCase()}`}>{({ CREATE: "Created", UPDATE: "Updated", DELETE: "Deleted" })[item.action] || item.action}</span></td><td>{item.accountNumber}</td><td>{item.applicantIndex ?? "—"}</td>
            <td>{item.actorUsername}<small className="pdpa-history-provider">{item.actorProvider === "bypass" ? "Local development login" : item.actorProvider}</small></td>
            <td title={`Operation ID: ${item.operationId}`}>{item.operationSize} consent{item.operationSize === 1 ? "" : "s"}</td>
            <td><button type="button" className="pdpa-secondary" aria-expanded={expandedId === item.id} aria-controls={`pdpa-audit-${item.id}`} onClick={() => loadDetail(item.id)}>{expandedId === item.id && !detail?.error ? "Hide changes" : "Show changes"}</button></td></tr>
          {expandedId === item.id && <tr><td colSpan={7} className="pdpa-expanded-cell"><div id={`pdpa-audit-${item.id}`} className="pdpa-history-detail">
            {detail?.loading && <p role="status">Loading change details…</p>}
            {detail?.error && <p className="pdpa-list-error" role="alert">{detail.error}</p>}
            {detail?.event && <>
              <p>{item.action === "CREATE" ? "Consent created. Values below show the newly saved record." : item.action === "DELETE" ? "Consent deleted. The previous values are preserved in this audit entry." : item.changedFields.length ? "Changed consent fields are shown below." : "No consent-field values changed. The Update action and audit stamps were still recorded."}</p>
              {item.changedFields.length > 0 && <table className="pdpa-history-values"><thead><tr><th>Field</th><th>Before</th><th>After</th></tr></thead><tbody>
                {item.changedFields.map(field => <tr key={field}><th>{labels[field] || field}</th><td><Value field={field} value={detail.event.before?.[field]} absent={!detail.event.before} /></td><td><Value field={field} value={detail.event.after?.[field]} absent={!detail.event.after} /></td></tr>)}
              </tbody></table>}
              <details><summary>Audit reference and record snapshots</summary><dl className="pdpa-history-references"><dt>Event ID</dt><dd>{item.id}</dd><dt>Operation ID</dt><dd>{item.operationId}</dd><dt>Authenticated identity</dt><dd>{item.actorProvider} / {item.actorSubject}</dd><dt>Snapshot version</dt><dd>{item.snapshotVersion}</dd></dl>
                <table className="pdpa-history-values"><thead><tr><th>Field</th><th>Before</th><th>After</th></tr></thead><tbody>
                  {Object.keys(labels).map(field => <tr key={field}><th>{labels[field]}</th><td><Value field={field} value={detail.event.before?.[field]} absent={!detail.event.before} /></td><td><Value field={field} value={detail.event.after?.[field]} absent={!detail.event.after} /></td></tr>)}
                  {[['updatedBy', 'Previous record updated by'], ['sourceUpdatedAt', 'Record update timestamp']].map(([field, label]) => <tr key={field}><th>{label}</th><td><Value field={field} value={detail.event.before?.[field]} absent={!detail.event.before} /></td><td><Value field={field} value={detail.event.after?.[field]} absent={!detail.event.after} /></td></tr>)}
                </tbody></table>
              </details>
            </>}
          </div></td></tr>}
        </React.Fragment>)}</tbody></table>
    </div>
    <div className="pdpa-list-pagination"><span>Page {page + 1} · Up to 50 consent events per page</span><div><button type="button" className="pdpa-secondary" disabled={loading || !data.hasPrevious} onClick={() => setPage(value => value - 1)}>Previous</button><button type="button" className="pdpa-secondary" disabled={loading || !data.hasNext} onClick={() => setPage(value => value + 1)}>Next</button></div></div>
  </>;
}
