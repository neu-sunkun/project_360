import React, { useEffect, useState } from "react";
import { rwsOperationPath } from "./utils/rwsNavigation";
import { formatDate } from "./utils/dateTime";

const display = value => value == null || value === "" ? "—" : String(value);

export default function RwsCompliance({ apiClient, clientId, navigate }) {
  const [data, setData] = useState({ items: [], availableAccounts: [] });
  const [page, setPage] = useState(0), [refresh, setRefresh] = useState(0);
  const [loading, setLoading] = useState(true), [error, setError] = useState("");
  const [editIndex, setEditIndex] = useState(0), [createIndex, setCreateIndex] = useState(0);
  useEffect(() => {
    const controller = new AbortController();
    setLoading(true); setError(""); setData({ items: [], availableAccounts: [] }); setEditIndex(0); setCreateIndex(0);
    if (!clientId) { setLoading(false); setError("RWS information is unavailable for this profile."); return () => controller.abort(); }
    apiClient.get(`/inhouse-systems/rws/clients/${encodeURIComponent(clientId)}/acknowledgments`, { params: { page }, signal: controller.signal })
      .then(({ data }) => { if (!controller.signal.aborted) setData(data); })
      .catch(() => { if (!controller.signal.aborted) setError("RWS acknowledgment information could not be loaded."); })
      .finally(() => { if (!controller.signal.aborted) setLoading(false); });
    return () => controller.abort();
  }, [apiClient, clientId, page, refresh]);
  const edit = rwsOperationPath(data.items[editIndex], "edit");
  const create = rwsOperationPath(data.availableAccounts[createIndex], "create");
  return <section style={panel} aria-label="RWS acknowledgment information">
    <div style={heading}><p style={eyebrow}>Regulatory services</p><h3 style={title}>RWS Acknowledgment</h3>
      <p style={subtitle}>Acknowledgments and account blocks for this client’s linked accounts.</p>
      {!loading && !error && <div style={actions}>
        {data.items.length > 0 && <div style={actionGroup}>
          <label style={selectionLabel}>RWS input to edit
            <select aria-label="RWS acknowledgment to edit" style={selectionControl} value={editIndex} onChange={e => setEditIndex(Number(e.target.value))}>
              {data.items.map((r, i) => <option key={i} value={i}>Account {r.accountNumber} · {r.channelDescription || `Channel ${r.channelType || "—"}`} · {r.rwsDate || "Date not recorded"}</option>)}
            </select>
          </label><button type="button" style={actionButton} disabled={!edit || !navigate} onClick={() => navigate(edit)}>Edit</button>
        </div>}
        {data.availableAccounts.length > 0 && <div style={actionGroup}>
          <label style={selectionLabel}>Account for a new acknowledgment
            <select aria-label="RWS account to create" style={selectionControl} value={createIndex} onChange={e => setCreateIndex(Number(e.target.value))}>
              {data.availableAccounts.map((r, i) => <option key={r.accountNumber} value={i}>Account {r.accountNumber} · {r.accountName || "Name unavailable"}</option>)}
            </select>
          </label><button type="button" style={actionButton} disabled={!create || !navigate} onClick={() => navigate(create)}>Create</button>
        </div>}
        {data.hasMoreAvailable && <p style={subtitle}>First 50 available accounts shown. Open RWS Create Input to search other accounts.</p>}
      </div>}
    </div>
    {loading && <p style={notice} role="status">Loading RWS acknowledgment information…</p>}
    {error && <div style={notice}><p style={{ margin: "0 0 10px", color: "var(--wb-red, #b42318)" }} role="alert">{error}</p>{clientId && <button type="button" style={button} onClick={() => setRefresh(v => v + 1)}>Retry</button>}</div>}
    {!loading && !error && !data.items.length && <p style={notice}>No RWS acknowledgments are available for this client.</p>}
    {!loading && !error && data.items.length > 0 && <>
      <div style={records}>{data.items.map((r, index) => <article key={`${r.revision}-${index}`} style={recordCard}>
        <strong style={{ fontSize: 12 }}>Account {display(r.accountNumber)}</strong>
        <dl style={fieldGrid}>{[
          ["RWS date", r.rwsDate ? formatDate(r.rwsDate) : "—"],
          ["Channel", r.channelDescription || r.channelType],
          ["Block indicator", r.blocked ? "Yes" : "No"],
          ["Block date", r.blockDate ? formatDate(r.blockDate) : "—"],
          ["Block remark", r.blockRemarks],
        ].map(([label, value]) => <div key={label} style={{ minWidth: 0 }}><dt style={fieldLabel}>{label}</dt><dd style={fieldValue}>{display(value)}</dd></div>)}</dl>
      </article>)}</div>
      {(data.hasPrevious || data.hasNext) && <div style={pagination}><span>Page {page + 1}</span><div style={{ display: "flex", gap: 7 }}>
        <button type="button" style={button} disabled={!data.hasPrevious} onClick={() => setPage(v => v - 1)}>Previous</button><button type="button" style={button} disabled={!data.hasNext} onClick={() => setPage(v => v + 1)}>Next</button>
      </div></div>}
    </>}
  </section>;
}

const panel = { minWidth: 0, alignSelf: "start", border: "1px solid var(--wb-n200, #dbe4ee)", borderRadius: 10, background: "#fff", boxShadow: "0 1px 2px #162a3d0d", color: "var(--wb-navy, #1a3a5c)" };
const heading = { padding: "16px 18px 12px", borderBottom: "1px solid #eef2f6" };
const eyebrow = { margin: 0, color: "var(--wb-teal, #0f766e)", fontSize: 10, fontWeight: 700, textTransform: "uppercase", letterSpacing: ".05em" };
const title = { margin: "4px 0 0", fontSize: 15 };
const subtitle = { margin: "7px 0 0", color: "#607080", fontSize: 12, lineHeight: 1.5 };
const notice = { margin: 0, padding: "16px 18px 20px", color: "#607080", fontSize: 12, lineHeight: 1.6 };
const records = { display: "grid", gap: 10, maxHeight: 360, overflowY: "auto", padding: "14px 18px" };
const recordCard = { minWidth: 0, padding: 12, border: "1px solid #e2e9ef", borderRadius: 7, background: "#f8fafc" };
const fieldGrid = { display: "grid", gridTemplateColumns: "repeat(2, minmax(0, 1fr))", gap: "12px 14px", margin: "14px 0 0" };
const fieldLabel = { color: "#607080", fontSize: 10, fontWeight: 650 };
const fieldValue = { margin: "4px 0 0", fontSize: 12, overflowWrap: "anywhere" };
const pagination = { display: "flex", justifyContent: "space-between", alignItems: "center", flexWrap: "wrap", gap: 8, padding: "0 18px 14px", fontSize: 11, color: "#607080" };
const button = { border: "1px solid #c8d3df", borderRadius: 6, padding: "7px 10px", background: "#fff", color: "var(--wb-navy, #1a3a5c)", fontSize: 12, cursor: "pointer" };
const actionButton = { ...button, background: "var(--wb-navy, #1a3a5c)", color: "#fff", borderColor: "var(--wb-navy, #1a3a5c)", fontWeight: 650 };
const actions = { display: "grid", gap: 10, marginTop: 12 };
const actionGroup = { display: "flex", alignItems: "end", gap: 8, flexWrap: "wrap" };
const selectionLabel = { display: "grid", gap: 6, flex: "1 1 170px", minWidth: 0, fontSize: 11, color: "#607080" };
const selectionControl = { width: "100%", minWidth: 0, padding: "7px 8px", border: "1px solid #c8d3df", borderRadius: 6, background: "#fff", fontSize: 12, color: "var(--wb-navy, #1a3a5c)" };
