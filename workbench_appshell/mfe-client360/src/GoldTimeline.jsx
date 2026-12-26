import React, { useEffect, useId, useState } from "react";
import { formatDate, formatDateTime } from "./utils/dateTime";

const EVENT_LABELS = {
  ADDED: "Account added to Gold",
  CHANGED: "Account updated",
  REMOVED: "Account removed from Gold",
  LINKED: "Account linked to client",
  UNLINKED: "Account unlinked from client",
  PROFILE: "Profile update recorded on account",
};
const FIELD_LABELS = {
  account_id_number: "Account identity number",
  account_permanent_residence: "Account PR status",
  correspondence_postal_code: "Correspondence postal code",
  customer_company_address: "Client company address",
  customer_id: "Primary client link",
  customer_id_number: "Client identity number",
  customer_key: "Client key",
  customer_pr_status: "Client PR status",
  customer_record_present: "Client record availability",
  date_account_open: "Account opening date",
  date_closured: "Account closure date",
  joint_customer_id_1: "First joint holder link",
  joint_customer_id_2: "Second joint holder link",
  joint_customer_key_1: "First joint holder key",
  joint_customer_key_2: "Second joint holder key",
  joint_id_number_1: "First joint holder identity number",
  joint_id_number_2: "Second joint holder identity number",
  joint_record_present_1: "First joint holder record availability",
  joint_record_present_2: "Second joint holder record availability",
};

function label(field) {
  return FIELD_LABELS[field] || field.replaceAll("_", " ").replace(/^./, letter => letter.toUpperCase());
}

function displayValue(field, value) {
  if (value == null || (typeof value === "string" && !value.trim())) return "Not recorded";
  return field.startsWith("date_") ? formatDate(value) : String(value);
}

export default function GoldTimeline({ apiClient, path, grouped = false }) {
  const [page, setPage] = useState(0);
  const [retry, setRetry] = useState(0);
  const [response, setResponse] = useState(null);
  const heading = useId();
  const title = grouped ? "Client activity" : "Account history";

  useEffect(() => {
    const controller = new AbortController();
    apiClient.get(path, { params: { page }, signal: controller.signal })
      .then(({ data }) => {
        if (!controller.signal.aborted) setResponse({ data });
      })
      .catch(() => {
        if (!controller.signal.aborted) setResponse({ error: true });
      });
    return () => controller.abort();
  }, [apiClient, path, page, retry]);

  function goTo(nextPage) {
    setResponse(null);
    setPage(nextPage);
  }

  const data = response?.data;
  return <section role="tabpanel" aria-labelledby={heading} aria-busy={!response} style={panel}>
    <header style={header}>
      <h3 id={heading} style={titleStyle}>{title}</h3>
      <p style={muted}>Changes observed in Gold {grouped ? "across linked accounts, grouped by publication." : "for this account."}</p>
    </header>
    {!response && <p role="status" style={state}>Loading Gold history…</p>}
    {response?.error && <div style={state}>
      <p role="alert" style={muted}>Gold history could not be loaded.</p>
      <button type="button" style={{ ...button, marginTop: 8 }} onClick={() => {
        setResponse(null);
        setRetry(value => value + 1);
      }}>Retry</button>
    </div>}
    {data && !data.items.length && <p style={state}>No Gold changes recorded for this {grouped ? "client" : "account"}.</p>}
    {data?.items.length > 0 && <ol style={list}>
      {data.items.map(event => <li key={event.runId} style={row}>
        <div style={rowHeading}>
          <strong>{grouped
            ? `${event.accounts.length} affected ${event.accounts.length === 1 ? "account" : "accounts"}`
            : EVENT_LABELS[event.kind]}</strong>
          <time dateTime={event.observedAt} style={time}>{formatDateTime(event.observedAt)}</time>
        </div>
        {grouped ? <ClientPublication event={event}/> : <AccountPublication event={event}/>}
      </li>)}
    </ol>}
    {(data?.hasPrevious || data?.hasNext) && <footer style={pagination}>
      <button type="button" style={button} disabled={!data.hasPrevious} onClick={() => goTo(page - 1)}>Newer</button>
      <span style={muted}>Page {page + 1}</span>
      <button type="button" style={button} disabled={!data.hasNext} onClick={() => goTo(page + 1)}>Older</button>
    </footer>}
  </section>;
}

function ClientPublication({ event }) {
  return <>
    {event.profileFields.length > 0 && <p style={{ ...muted, marginTop: 5 }}>Client profile updated</p>}
    <details style={details}>
      <summary style={summary}>View changes</summary>
      {event.profileFields.length > 0 && <p style={{ ...muted, marginTop: 8 }}>
        <strong>Profile fields</strong> · {event.profileFields.map(label).join(", ")}
      </p>}
      <ul style={detailList}>
        {event.accounts.map(account => <li key={account.accountId}>
          <strong>{account.accountNumber ? `Account ${account.accountNumber}` : `Account ID ${account.accountId}`}</strong>
          {" · "}{EVENT_LABELS[account.kind]}
          {account.fields.length > 0 && <p style={muted}>{account.fields.map(label).join(", ")}</p>}
        </li>)}
      </ul>
    </details>
  </>;
}

function AccountPublication({ event }) {
  if (!event.changes.length) return null;
  return <details style={details}>
    <summary style={summary}>{event.changes.length} {event.changes.length === 1 ? "field changed" : "fields changed"}</summary>
    <ul style={detailList}>
      {event.changes.map(({ field, before, after }) => <li key={field}>
        <strong>{label(field)}</strong>
        {before !== undefined && <dl style={valueComparison}>
          <div style={valueColumn}>
            <dt style={muted}>Before</dt>
            <dd style={comparisonValue}>{displayValue(field, before)}</dd>
          </div>
          <div style={valueColumn}>
            <dt style={muted}>After</dt>
            <dd style={comparisonValue}>{displayValue(field, after)}</dd>
          </div>
        </dl>}
      </li>)}
    </ul>
  </details>;
}

const ink = "var(--wb-navy, #1a3a5c)";
const line = "var(--wb-n200, #dbe4ee)";
const panel = { border: `1px solid ${line}`, borderRadius: 10, background: "#fff", boxShadow: "0 1px 2px #162a3d0d" };
const header = { padding: "16px 18px", borderBottom: `1px solid ${line}` };
const titleStyle = { margin: "0 0 4px", fontSize: 15, color: ink };
const muted = { margin: 0, color: "var(--wb-n600, #607080)", fontSize: 12, lineHeight: 1.5 };
const state = { ...muted, padding: "20px 18px" };
const list = { margin: 0, padding: "0 18px", listStyle: "none" };
const row = { borderBottom: "1px solid #eef2f6", padding: "13px 0", fontSize: 13, color: ink };
const rowHeading = { display: "flex", justifyContent: "space-between", flexWrap: "wrap", gap: "4px 16px" };
const time = { ...muted, whiteSpace: "nowrap" };
const details = { marginTop: 6 };
const summary = { cursor: "pointer", color: "var(--wb-teal, #0f766e)", fontSize: 12, width: "fit-content" };
const detailList = { display: "grid", gap: 8, margin: "8px 0 0", paddingInlineStart: 22, overflowWrap: "anywhere" };
const valueComparison = { display: "flex", flexWrap: "wrap", gap: "8px 16px", margin: "6px 0 0", maxWidth: 720 };
const valueColumn = { flex: "1 1 220px", minWidth: 0, padding: "8px 10px", borderRadius: 6, background: "#f5f7f9" };
const comparisonValue = { margin: "3px 0 0", whiteSpace: "pre-line" };
const pagination = { display: "flex", flexWrap: "wrap", alignItems: "center", gap: 10, padding: "12px 18px" };
const button = { border: `1px solid ${line}`, borderRadius: 6, padding: "6px 10px", background: "#fff", color: ink };
