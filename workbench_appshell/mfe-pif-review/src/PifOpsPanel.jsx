import { useCallback, useEffect, useRef, useState } from "react";
import { errorMessage, isCancelled, needsConfirmation, opsChoices, opsDecisionPath,
  opsDecisionRequest, OPS_NOTE_MAX, OPS_ORDERS_PATH, timedOutStep, validateOpsNote } from "./view";

const panel = { border: "1px solid #d9e0e8", borderRadius: 8, padding: 16, background: "#fff" };
const button = { border: "1px solid #c8d3df", borderRadius: 6, padding: "7px 12px", cursor: "pointer", background: "#fff", color: "var(--wb-navy, #1a3a5c)" };

export default function PifOpsPanel({ apiClient, onDecision }) {
  const [open, setOpen] = useState(false);
  const [list, setList] = useState({ status: "idle", items: [], error: null });
  const mounted = useRef(true);
  const loadGeneration = useRef(0);
  useEffect(() => () => {
    mounted.current = false;
    loadGeneration.current += 1;
  }, []);
  const load = useCallback(async signal => {
    const generation = loadGeneration.current + 1;
    loadGeneration.current = generation;
    const isCurrent = () => mounted.current && loadGeneration.current === generation && !signal?.aborted;
    setList(current => ({ ...current, status: "loading", error: null }));
    try {
      const response = await apiClient.get(OPS_ORDERS_PATH, { signal });
      if (isCurrent()) setList({ status: "ready", items: response.data, error: null });
    } catch (error) {
      if (isCurrent() && !isCancelled(error)) setList(current => ({ ...current, status: "failed", error: errorMessage(error, "ops") }));
    }
  }, [apiClient]);
  useEffect(() => {
    if (!open) return undefined;
    const controller = new AbortController();
    load(controller.signal);
    return () => controller.abort();
  }, [open, load]);

  return <section style={panel} aria-label="PIF ops">
    <h3 style={{ margin: "0 0 8px" }}>PIF ops</h3>
    <p>Resolve orders whose send or return notice timed out. Only configured PIF ops members can save decisions.</p>
    {!open ? <button style={button} type="button" onClick={() => setOpen(true)}>Show PIF ops</button> : <>
      <button style={button} type="button" disabled={list.status === "loading"} onClick={() => load()}>Refresh PIF ops</button>
      {list.status === "loading" && <p role="status">Loading orders waiting on PIF ops…</p>}
      {list.status === "failed" && <OpsError error={list.error} />}
      {list.status === "ready" && (list.items.length ? <div style={{ display: "grid", gap: 12, marginTop: 12 }}>
        {list.items.map(order => <OpsDecision key={`${order.id}-${order.version}`} order={order} apiClient={apiClient}
          onSaved={data => { onDecision(data); load(); }} />)}
      </div> : <p>No orders are waiting on PIF ops.</p>)}
    </>}
  </section>;
}

function OpsDecision({ order, apiClient, onSaved }) {
  const [outcome, setOutcome] = useState("RETRY");
  const [note, setNote] = useState("");
  const [error, setError] = useState(null);
  const [busy, setBusy] = useState(false);
  const [confirming, setConfirming] = useState(false);
  const [savedRequest, setSavedRequest] = useState(null);
  const mounted = useRef(true);
  const sendGeneration = useRef(0);
  useEffect(() => () => {
    mounted.current = false;
    sendGeneration.current += 1;
  }, []);
  const name = order.caseNumber || order.id;
  const locked = busy || confirming || !!savedRequest;

  async function send(payload) {
    const generation = sendGeneration.current + 1;
    sendGeneration.current = generation;
    const isCurrent = () => mounted.current && sendGeneration.current === generation;
    setConfirming(false);
    setBusy(true);
    setError(null);
    try {
      const response = await apiClient.post(opsDecisionPath(order.id), payload);
      if (!isCurrent()) return;
      onSaved(response.data);
    } catch (failure) {
      if (isCurrent() && !isCancelled(failure)) {
        setError(errorMessage(failure, "ops"));
        if (failure?.response?.data?.code === "WORKFLOW_NOT_UPDATED") setSavedRequest(payload);
      }
    } finally {
      if (isCurrent()) setBusy(false);
    }
  }
  function submit(event) {
    event.preventDefault();
    if (busy) return;
    if (savedRequest) { send(savedRequest); return; }
    const problem = validateOpsNote(note);
    if (problem) { setError({ message: problem }); return; }
    if (needsConfirmation(outcome)) { setConfirming(true); return; }
    send(opsDecisionRequest(outcome, note));
  }

  return <form aria-label={`Ops decision for ${name}`} onSubmit={submit} style={panel}>
    <h4 style={{ margin: "0 0 8px" }}>{name} · {order.status} · v{order.version}</h4>
    <p>Timed-out step: {timedOutStep(order.status)}</p>
    <p>{order.trName} {order.trEmail} · {order.product || order.subject} · {(order.clientNames || []).join(", ")}</p>
    <fieldset disabled={locked} style={{ border: 0, padding: 0, margin: "12px 0" }}>
      <legend>Outcome</legend>
      {opsChoices(order.status).map(choice => <div key={choice.outcome} style={{ marginTop: 8 }}>
        <label><input type="radio" name={`ops-outcome-${order.id}`} value={choice.outcome}
          checked={outcome === choice.outcome} onChange={() => setOutcome(choice.outcome)} /> {choice.label}</label>
        <p style={{ margin: "3px 0 0 24px", fontSize: 13 }}>{choice.description}</p>
      </div>)}
    </fieldset>
    <label htmlFor={`ops-note-${order.id}`}>Decision note (required, max {OPS_NOTE_MAX} characters)</label>
    <textarea id={`ops-note-${order.id}`} maxLength={OPS_NOTE_MAX} value={note} disabled={locked}
      onChange={event => setNote(event.target.value)} style={{ display: "block", boxSizing: "border-box", width: "100%", minHeight: 72, margin: "6px 0 12px" }} />
    {error && <OpsError error={error} />}
    {confirming ? <div role="alertdialog" aria-label={`Cancel ${name}?`} aria-describedby={`ops-cancel-${order.id}`}>
      <p id={`ops-cancel-${order.id}`}>Cancel {name}? This ends the order and its case and cannot be undone.</p>
      <button type="button" style={button} autoFocus onClick={() => setConfirming(false)}>Keep order</button>{" "}
      <button type="button" style={button} onClick={() => send(opsDecisionRequest(outcome, note))}>Confirm cancellation</button>
    </div> : <button type="submit" style={button} disabled={busy}>{busy ? "Saving decision…" : savedRequest ? "Send same decision again" : "Save ops decision"}</button>}
  </form>;
}

function OpsError({ error }) {
  return <div role="alert" style={{ margin: "10px 0", padding: 10, color: "#8a1f1f", background: "#fdf3f3" }}>
    {error.code && <strong>{error.code}: </strong>}{error.message}
    {error.details?.length > 0 && <ul>{error.details.map((item, i) => <li key={i}>{typeof item === "string" ? item : JSON.stringify(item)}</li>)}</ul>}
  </div>;
}
