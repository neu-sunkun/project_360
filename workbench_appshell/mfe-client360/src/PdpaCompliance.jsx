import React, { useEffect, useState } from "react";
import { consentAction, consentKey } from "./utils/pdpaNavigation";

const display = value => value == null || value === "" ? "—" : String(value);
const FIELDS = [
  ["Consent date", "consentDate"],
  ["Phone indicator", "phoneIndicatorLabel"],
  ["Text message indicator", "textMessageIndicatorLabel"],
  ["Fax indicator", "faxIndicatorLabel"],
];

export default function PdpaCompliance({ apiClient, clientId, navigate }) {
  const [data, setData] = useState({ items: [], hasNext: false, hasPrevious: false });
  const [page, setPage] = useState(0);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState("");
  const [refresh, setRefresh] = useState(0);
  const [selectedKey, setSelectedKey] = useState("");

  useEffect(() => {
    if (!clientId) {
      setLoading(false);
      setError("PDPA information is unavailable for this profile.");
      return;
    }
    let active = true;
    const controller = new AbortController();
    setLoading(true);
    setError("");
    setSelectedKey("");
    setData({ items: [], hasNext: false, hasPrevious: false });
    apiClient.get(`/inhouse-systems/pdpa/clients/${encodeURIComponent(clientId)}/consents`, { params: { page, size: 50 }, signal: controller.signal })
      .then(({ data: result }) => { if (active) setData(result); })
      .catch(() => { if (active) setError("PDPA consent information could not be loaded."); })
      .finally(() => { if (active) setLoading(false); });
    return () => { active = false; controller.abort(); };
  }, [apiClient, clientId, page, refresh]);

  const selectedRecord = data.items.find(record => consentKey(record) === selectedKey) || data.items[0];
  const action = !loading && !error ? consentAction(data, selectedRecord) : null;

  return (
    <section style={panel} aria-label="PDPA consent information">
      <div style={heading}>
        <div style={headingTop}>
          <div><p style={eyebrow}>Privacy</p><h3 style={title}>PDPA</h3></div>
          {action && <button type="button" style={{ ...actionButton, opacity: action.path && navigate ? 1 : .5 }}
            disabled={!action.path || !navigate} onClick={() => navigate(action.path)}
            title={action.label === "Edit" ? "Open the selected account/applicant with its current consent values" : "Open Create PDPA DNC Consent"}>{action.label}</button>}
        </div>
        <p style={subtitle}>Consent records for this client’s linked accounts.</p>
        {action?.label === "Edit" && selectedRecord && <label style={selectionLabel}>
          Account / applicant to edit
          {data.items.length > 1 ? <select aria-label="PDPA consent to edit" value={consentKey(selectedRecord)} onChange={event => setSelectedKey(event.target.value)} style={selectionControl}>
            {data.items.map(record => <option key={consentKey(record)} value={consentKey(record)}>Account {record.accountNumber} · Applicant {record.applicantIndex ?? "not recorded"}</option>)}
          </select> : <span style={{ color: "var(--wb-navy, #1a3a5c)" }}>Account {selectedRecord.accountNumber} · Applicant {selectedRecord.applicantIndex ?? "not recorded"}</span>}
        </label>}
      </div>
      {loading && <p style={notice} role="status">Loading PDPA consent information…</p>}
      {error && <div style={notice}><p style={{ margin: "0 0 10px", color: "var(--wb-red, #b42318)" }} role="alert">{error}</p>{clientId && <button type="button" style={button} onClick={() => setRefresh(value => value + 1)}>Retry</button>}</div>}
      {!loading && !error && !data.items.length && <p style={notice}>No PDPA consent records are available for this client.</p>}
      {!loading && !error && data.items.length > 0 && <>
        <div style={records}>
          {data.items.map((record, index) => (
            <article key={`${record.accountNumber}-${record.applicantIndex}-${page}-${index}`} style={recordCard}>
              <div style={recordHeading}><strong>Account {display(record.accountNumber)}</strong>{record.applicantIndex != null && <span style={applicant}>Applicant {record.applicantIndex}</span>}</div>
              <dl style={fieldGrid}>
                {FIELDS.map(([label, field]) => <div key={field} style={fieldCell}>
                  <dt style={fieldLabel}>{label}</dt><dd style={{ ...fieldValue, color: record[field] === "Yes" ? "var(--wb-teal, #0d6e56)" : record[field] === "No" ? "var(--wb-red, #c0392b)" : "inherit", fontWeight: record[field] === "Yes" || record[field] === "No" ? 650 : undefined }}>{display(record[field])}</dd>
                </div>)}
              </dl>
            </article>
          ))}
        </div>
        {(data.hasPrevious || data.hasNext) && <div style={pagination}>
          <span>Page {page + 1}</span><div style={{ display: "flex", gap: 7 }}>
            <button type="button" style={button} disabled={!data.hasPrevious} onClick={() => setPage(value => value - 1)}>Previous</button>
            <button type="button" style={button} disabled={!data.hasNext} onClick={() => setPage(value => value + 1)}>Next</button>
          </div>
        </div>}
      </>}
    </section>
  );
}

const panel = { minWidth: 0, alignSelf: "start", border: "1px solid var(--wb-n200, #dbe4ee)", borderRadius: 10, background: "#fff", boxShadow: "0 1px 2px #162a3d0d", color: "var(--wb-navy, #1a3a5c)" };
const heading = { padding: "16px 18px 12px", borderBottom: "1px solid #eef2f6" };
const eyebrow = { margin: 0, color: "var(--wb-teal, #0f766e)", fontSize: 10, fontWeight: 700, textTransform: "uppercase", letterSpacing: ".05em" };
const title = { margin: "4px 0 0", fontSize: 15 };
const subtitle = { margin: "7px 0 0", color: "#607080", fontSize: 12, lineHeight: 1.5 };
const notice = { margin: 0, padding: "16px 18px 20px", color: "#607080", fontSize: 12, lineHeight: 1.6 };
const records = { display: "grid", gap: 10, maxHeight: 360, overflowY: "auto", padding: "14px 18px" };
const recordCard = { minWidth: 0, padding: 12, border: "1px solid #e2e9ef", borderRadius: 7, background: "#f8fafc" };
const recordHeading = { display: "flex", justifyContent: "space-between", gap: 8, flexWrap: "wrap", fontSize: 12 };
const applicant = { color: "#607080", fontSize: 10 };
const fieldGrid = { display: "grid", gridTemplateColumns: "repeat(2, minmax(0, 1fr))", gap: "12px 14px", margin: "14px 0 0" };
const fieldCell = { minWidth: 0 };
const fieldLabel = { color: "#607080", fontSize: 10, fontWeight: 650 };
const fieldValue = { margin: "4px 0 0", fontSize: 12, overflowWrap: "anywhere" };
const pagination = { display: "flex", justifyContent: "space-between", alignItems: "center", flexWrap: "wrap", gap: 8, padding: "0 18px 14px", fontSize: 11, color: "#607080" };
const button = { border: "1px solid #c8d3df", borderRadius: 6, padding: "7px 10px", background: "#fff", color: "var(--wb-navy, #1a3a5c)", fontSize: 12, cursor: "pointer" };
const headingTop = { display: "flex", justifyContent: "space-between", alignItems: "flex-start", gap: 12 };
const actionButton = { ...button, background: "var(--wb-navy, #1a3a5c)", color: "#fff", borderColor: "var(--wb-navy, #1a3a5c)", fontWeight: 650 };
const selectionLabel = { display: "grid", gap: 6, marginTop: 12, fontSize: 11, color: "#607080" };
const selectionControl = { width: "100%", minWidth: 0, padding: "7px 8px", border: "1px solid #c8d3df", borderRadius: 6, background: "#fff", fontSize: 12, color: "var(--wb-navy, #1a3a5c)" };
