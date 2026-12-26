import { useCallback, useEffect, useRef, useState } from "react";
import PifOpsPanel from "./PifOpsPanel";
import SampleUpload from "./SampleUpload";
import EmailPreview from "./EmailPreview";
import {
  accessPath, actionPath, batchFields, canDecide, clientFields, decisionHint, draftAccessHint, editRequest, editState, errorMessage, formatTime,
  hasBlockingValidation, isCancelled, FILTER_STATUSES, ordersPath, ownerPresentation, statusTone,
  submitRequest,
} from "./view";

const navy = "var(--wb-navy, #1a3a5c)";
const card = { background: "#fff", border: "1px solid #d9e0e8", borderRadius: 8, padding: 16, minWidth: 0 };
const input = { width: "100%", border: "1px solid #c8d3df", borderRadius: 6, padding: "7px 8px", fontSize: 13, boxSizing: "border-box" };
const button = { border: "1px solid #c8d3df", background: "#fff", borderRadius: 6, padding: "7px 12px", cursor: "pointer", color: navy, fontSize: 13 };
const primary = { ...button, color: "#fff", background: navy, borderColor: navy };
const danger = { ...button, color: "#8a1f1f", borderColor: "#e0b4b4" };
const label = { display: "block", fontSize: 11, fontWeight: 700, textTransform: "uppercase", color: navy, marginBottom: 4 };
const muted = { color: "#5b6b7d", fontSize: 12 };
const th = { textAlign: "left", fontSize: 11, textTransform: "uppercase", color: "#5b6b7d", padding: "7px 8px", borderBottom: "1px solid #e6ebf1", whiteSpace: "nowrap" };
const td = { padding: "7px 8px", borderBottom: "1px solid #f0f3f6", fontSize: 13, verticalAlign: "top" };
const tones = { ok: { background: "#e8f5e9", color: "#2e7d32" }, warn: { background: "#fff3e0", color: "#a15c00" }, info: { background: "#e3f2fd", color: "#1565c0" }, muted: { background: "#eef1f4", color: "#5b6b7d" }, error: { background: "#fdecea", color: "#8a1f1f" } };

export default function PifReviewModule({ apiClient }) {
  const [config, setConfig] = useState({ status: "loading", data: null, error: null });
  const [orders, setOrders] = useState({ status: "loading", data: null, error: null });
  const [statuses, setStatuses] = useState(["AWAITING_VERIFICATION", "RETURNED"]);
  const [page, setPage] = useState(0);
  const [selectedId, setSelectedId] = useState(null);
  const [selectedAttempt, setSelectedAttempt] = useState(0);
  const [detail, setDetail] = useState({ status: "idle", data: null, error: null });
  const [editor, setEditor] = useState({ fields: {}, clients: [] });
  const [preview, setPreview] = useState(null);
  const [access, setAccess] = useState({ status: "idle", data: null });
  const [action, setAction] = useState({ status: "idle", error: null, info: null });
  const mounted = useRef(true);
  const selectedIdRef = useRef(null);
  const actionRun = useRef(null);
  const actionGeneration = useRef(0);
  const ordersRequest = useRef(0);
  const detailLoadGeneration = useRef(0);
  const configLoadGeneration = useRef(0);
  selectedIdRef.current = selectedId;

  useEffect(() => {
    mounted.current = true;
    return () => {
      mounted.current = false;
      actionGeneration.current += 1;
      actionRun.current?.controller.abort();
      actionRun.current = null;
    };
  }, []);

  function cancelAction() {
    actionGeneration.current += 1;
    actionRun.current?.controller.abort();
    actionRun.current = null;
  }

  function beginAction(id, kind) {
    cancelAction();
    const run = { id, kind, generation: actionGeneration.current + 1, controller: new AbortController() };
    actionGeneration.current = run.generation;
    actionRun.current = run;
    return run;
  }

  function isCurrentAction(run) {
    return mounted.current && actionRun.current === run && actionGeneration.current === run.generation &&
      selectedIdRef.current === run.id && !run.controller.signal.aborted;
  }

  useEffect(() => {
    const controller = new AbortController();
    const loadGeneration = configLoadGeneration.current + 1;
    configLoadGeneration.current = loadGeneration;
    const isCurrentLoad = () => mounted.current && configLoadGeneration.current === loadGeneration && !controller.signal.aborted;
    apiClient.get("/pif-test/reviews/config", { signal: controller.signal })
      .then(response => {
        if (!isCurrentLoad()) return;
        setConfig({ status: "ready", data: response.data, error: null });
      })
      .catch(error => {
        if (isCurrentLoad() && !isCancelled(error)) {
          setConfig({ status: "failed", data: null, error: errorMessage(error) });
        }
      });
    return () => controller.abort();
  }, [apiClient]);

  const loadOrders = useCallback((signal, requestedPage = page) => {
    const requestId = ordersRequest.current + 1;
    ordersRequest.current = requestId;
    const isCurrentRequest = () => mounted.current && requestId === ordersRequest.current && !signal?.aborted;
    const resetCancelledRequest = () => {
      if (mounted.current && requestId === ordersRequest.current) {
        setOrders(current => ({ ...current, status: current.data ? "ready" : "idle", error: null }));
      }
    };
    setOrders(current => ({ ...current, status: "loading", error: null }));
    return apiClient.get(ordersPath(statuses, requestedPage, 25), { signal })
      .then(response => {
        if (isCurrentRequest()) setOrders({ status: "ready", data: response.data, error: null });
        else if (mounted.current && requestId === ordersRequest.current && signal?.aborted) resetCancelledRequest();
      })
      .catch(error => {
        if (!mounted.current || requestId !== ordersRequest.current) return;
        if (signal?.aborted || isCancelled(error)) { resetCancelledRequest(); return; }
        setOrders(current => ({ ...current, status: "failed", error: errorMessage(error) }));
      });
  }, [apiClient, page, statuses]);

  useEffect(() => {
    if (config.status !== "ready") return undefined;
    const controller = new AbortController();
    loadOrders(controller.signal);
    return () => controller.abort();
  }, [config.status, loadOrders]);

  const openOrder = useCallback((id) => {
    cancelAction();
    detailLoadGeneration.current += 1;
    setSelectedId(id);
    setPreview(null);
    setAccess({ status: "loading", data: null });
    setAction({ status: "idle", error: null, info: null });
    setDetail({ status: "loading", data: null, error: null });
    setSelectedAttempt(value => value + 1);
  }, []);

  useEffect(() => {
    if (!selectedId) return undefined;
    cancelAction();
    setPreview(null);
    setAction({ status: "idle", error: null, info: null });
    setDetail({ status: "loading", data: null, error: null });
    setAccess({ status: "loading", data: null, error: null });
    const controller = new AbortController();
    const loadGeneration = detailLoadGeneration.current + 1;
    detailLoadGeneration.current = loadGeneration;
    const isCurrentLoad = () => mounted.current && detailLoadGeneration.current === loadGeneration &&
      selectedIdRef.current === selectedId && !controller.signal.aborted;
    apiClient.get(`/pif-test/reviews/orders/${encodeURIComponent(selectedId)}`, { signal: controller.signal })
      .then(response => {
        if (!isCurrentLoad()) return;
        setDetail({ status: "ready", data: response.data, error: null });
        setEditor(editState(response.data));
      })
      .catch(error => {
        if (isCurrentLoad() && !isCancelled(error)) setDetail({ status: "failed", data: null, error: errorMessage(error) });
      });
    // The server's access response controls draft editing; failed checks leave the order read-only.
    apiClient.get(accessPath(selectedId), { signal: controller.signal })
      .then(response => {
        if (isCurrentLoad()) setAccess({ status: "ready", data: response.data });
      })
      .catch(error => {
        if (isCurrentLoad() && !isCancelled(error)) setAccess({ status: "failed", data: null, error: errorMessage(error) });
      });
    return () => controller.abort();
  }, [apiClient, selectedId, selectedAttempt]);

  const retrySelected = useCallback(() => {
    if (!selectedId) return;
    cancelAction();
    detailLoadGeneration.current += 1;
    setPreview(null);
    setAccess({ status: "loading", data: null, error: null });
    setDetail({ status: "loading", data: null, error: null });
    setAction({ status: "idle", error: null, info: null });
    setSelectedAttempt(value => value + 1);
  }, [selectedId]);

  function toggleStatus(status) {
    setPage(0);
    setStatuses(current => current.includes(status) ? current.filter(item => item !== status) : [...current, status]);
  }

  function setDetailData(data, info = null) {
    if (actionRun.current?.kind === "preview") cancelAction();
    setDetail({ status: "ready", data, error: null });
    setEditor(editState(data));
    setPreview(null);
    setAction({ status: "idle", error: null, info });
  }

  function updateEditor(update) {
    if (busy && actionRun.current?.kind !== "preview") return;
    if (actionRun.current?.kind === "preview") cancelAction();
    setEditor(update);
    setPreview(null);
    setAction({ status: "idle", error: null, info: null });
  }

  async function saveFields(event) {
    event.preventDefault();
    if (!canEdit || busy) return;
    const run = beginAction(detail.data.id);
    setPreview(null);
    setAction({ status: "busy", error: null, info: null });
    try {
      const response = await apiClient.put(actionPath(detail.data.id, "fields"), editRequest(detail.data, editor), { signal: run.controller.signal });
      if (!isCurrentAction(run)) return;
      setDetailData(response.data, "Changes saved.");
      await refreshList(run.controller.signal, page);
      if (!isCurrentAction(run)) return;
    } catch (error) { if (isCurrentAction(run) && !isCancelled(error)) setAction({ status: "failed", error: errorMessage(error), info: null }); }
  }

  async function showPreview() {
    if (!canEdit || dirty || busy) return;
    const run = beginAction(detail.data.id, "preview");
    setPreview(null);
    setAction({ status: "busy", error: null, info: null });
    try {
      const response = await apiClient.post(actionPath(detail.data.id, "preview"), {}, { signal: run.controller.signal });
      if (!isCurrentAction(run)) return;
      setPreview(response.data);
      setAction({ status: "idle", error: null, info: null });
    } catch (error) {
      if (isCurrentAction(run) && !isCancelled(error)) setAction({ status: "failed", error: errorMessage(error), info: null });
    } finally {
      if (actionRun.current === run) actionRun.current = null;
    }
  }

  async function submit() {
    if (!canSubmit) return;
    const run = beginAction(detail.data.id);
    setAction({ status: "busy", error: null, info: null });
    try {
      const response = await apiClient.post(actionPath(detail.data.id, "submit"), submitRequest(detail.data, preview), { signal: run.controller.signal });
      if (!isCurrentAction(run)) return;
      setDetailData(response.data, "Decision submitted.");
      await refreshList(run.controller.signal, page);
      if (!isCurrentAction(run)) return;
    } catch (error) {
      if (!isCurrentAction(run) || isCancelled(error)) return;
      const failure = errorMessage(error);
      if (["PREVIEW_REQUIRED", "PREVIEW_OUTDATED", "VERSION_CONFLICT"].includes(failure.code)) setPreview(null);
      setAction({ status: "failed", error: failure, info: null });
    }
  }

  async function retryCase() {
    if (!detail.data) return;
    const run = beginAction(detail.data.id);
    setPreview(null);
    setAction({ status: "busy", error: null, info: null });
    try {
      const response = await apiClient.post(actionPath(detail.data.id, "case"), undefined, { signal: run.controller.signal });
      if (!isCurrentAction(run)) return;
      setDetailData(response.data, "Case opening retried.");
    } catch (error) { if (isCurrentAction(run) && !isCancelled(error)) setAction({ status: "failed", error: errorMessage(error), info: null }); }
  }

  async function refreshList(signal, requestedPage = page) {
    await loadOrders(signal, requestedPage);
  }

  const canEdit = canDecide(access.data) && detail.data && ["AWAITING_VERIFICATION", "RETURNED"].includes(detail.data.status);
  const blockingValidation = hasBlockingValidation(detail.data?.flags);
  const busy = action.status === "busy";
  const dirty = detail.data && JSON.stringify(editor) !== JSON.stringify(editState(detail.data));
  const approvedPreview = typeof preview?.approvalToken === "string" &&
    preview.approvalToken.trim() !== "" && !preview.problems?.length;
  const canSubmit = canEdit && !busy && !dirty && approvedPreview && detail.data.canSubmit !== false && !blockingValidation;
  const pageData = orders.data || { items: [], page, size: 25, totalElements: 0 };

  if (config.status === "loading") return <p style={{ fontSize: 13 }}>Loading PIF Review (test)…</p>;
  if (config.status === "failed") return <Failure title="PIF Review (test) is unavailable" error={config.error} />;

  return (
    <div style={{ display: "grid", gap: 16, maxWidth: 1500 }}>
      <header>
        <h2 style={{ margin: "0 0 4px", color: navy }}>PIF Review (test)</h2>
        <p style={{ ...muted, margin: 0 }}>Review extracted PIF orders and preview their emails; Submit remains server-controlled until ownership is resolved.</p>
      </header>
      {selectedId && access.status === "failed" && <Failure title="Order access could not be checked" error={access.error} onRetry={retrySelected} />}
      {selectedId && access.status === "ready" && !canDecide(access.data) && <Notice tone="warn" title="Read-only order access" text={detail.data?.trCode ? decisionHint() : draftAccessHint()} />}
      <SampleUpload apiClient={apiClient} onUploaded={() => loadOrders()} onOrderReady={() => loadOrders()} />
      {config.data?.canOpsDecide && <PifOpsPanel apiClient={apiClient} onDecision={data => { if (data.id === selectedId) setDetailData(data, "Ops decision saved."); loadOrders(); }} />}
      <section style={card} aria-label="PIF order list">
        <div style={{ display: "flex", gap: 16, alignItems: "center", flexWrap: "wrap", marginBottom: 12 }}>
          <strong style={{ color: navy }}>Orders</strong>
          <span style={muted}>Filter status:</span>
          {FILTER_STATUSES.map(status => <label key={status} style={{ fontSize: 13 }}><input type="checkbox" checked={statuses.includes(status)} onChange={() => toggleStatus(status)} /> {status}</label>)}
          <button type="button" style={button} disabled={orders.status === "loading"} onClick={() => { setPage(0); loadOrders(undefined, 0); }}>Refresh</button>
        </div>
        {orders.status === "loading" && <p style={muted}>Loading orders…</p>}
        {orders.status === "failed" && <Failure title="Orders could not be loaded" error={orders.error} onRetry={() => loadOrders()} />}
        {orders.status === "ready" && <OrderTable items={pageData.items} onSelect={openOrder} />}
        <div style={{ display: "flex", alignItems: "center", gap: 10, marginTop: 12 }}>
          <button type="button" style={button} disabled={page <= 0 || orders.status === "loading"} onClick={() => setPage(value => Math.max(0, value - 1))}>Previous</button>
          <span style={muted}>Page {page + 1} · {pageData.totalElements ?? 0} total</span>
          <button type="button" style={button} disabled={(page + 1) * (pageData.size || 25) >= (pageData.totalElements || 0) || orders.status === "loading"} onClick={() => setPage(value => value + 1)}>Next</button>
        </div>
      </section>
      {selectedId && <section aria-label="PIF order detail">{detail.status === "loading" && <p style={muted}>Loading order…</p>}{detail.status === "failed" && <Failure title="Order could not be loaded" error={detail.error} onRetry={retrySelected} />}{detail.status === "ready" && <OrderDetailView detail={detail.data} products={config.data?.products} editor={editor} setEditor={updateEditor} preview={preview} approvedPreview={approvedPreview} dirty={dirty} canEdit={canEdit} canSubmit={canSubmit} reviewerCanDecide={canDecide(access.data)} busy={busy} action={action} onSave={saveFields} onPreview={showPreview} onSubmit={submit} onRetryCase={retryCase} blockingValidation={blockingValidation} />}</section>}
    </div>
  );
}

function OrderTable({ items, onSelect }) {
  if (!items?.length) return <p style={muted}>No PIF orders match the selected statuses.</p>;
  return <div style={{ overflowX: "auto" }}><table style={{ width: "100%", borderCollapse: "collapse" }}><thead><tr><th style={th}>Order</th><th style={th}>Status</th><th style={th}>Sender / ownership</th><th style={th}>Product / subject</th><th style={th}>Clients</th><th style={th}>Received</th><th style={th}>Checks</th></tr></thead><tbody>{items.map(item => { const owner = ownerPresentation(item); return <tr key={item.id}><td style={td}><button type="button" style={{ ...button, padding: "4px 7px", fontFamily: "var(--wb-mono, monospace)" }} onClick={() => onSelect(item.id)}>{item.caseNumber || item.id}</button><div style={muted}>v{item.version}</div></td><td style={td}><Badge label={item.status} tone={statusTone(item.status)} /></td><td style={td}><strong>{owner.heading}</strong><div style={muted}>{owner.detail}</div><div style={muted}>{owner.status}</div></td><td style={td}>{item.product || "–"}<div style={muted}>{item.subject || "–"}</div></td><td style={td}>{(item.clientNames || []).join(", ") || "–"}</td><td style={td}>{formatTime(item.receivedAt)}</td><td style={td}>{item.blockingChecks ? <Badge label={`${item.blockingChecks} blocking`} tone="warn" /> : <Badge label="None" tone="ok" />}</td></tr>; })}</tbody></table></div>;
}

// A batch-extraction order: each client's own product fields, under the product's labels (pif-service's catalog).
function BatchFieldsForm({ detail, products, editor, canEdit, busy, onSave, onChange }) {
  return <form onSubmit={onSave} style={card}><h4 style={{ margin: "0 0 10px", color: navy }}>Fields</h4>
    {(editor.modelClients || []).map((client, index) => {
      const registered = detail.clients?.[index];
      const view = detail.modelClients?.[index];
      const fields = clientFields(detail, index, client.values, products);
      return <fieldset key={client.clientKey} style={{ border: "1px solid #e3e8ef", borderRadius: 6, padding: 12, margin: "0 0 12px", minWidth: 0 }}>
        <legend style={{ fontWeight: 600, color: navy, padding: "0 4px" }}>{registered?.name || "Unknown client"}</legend>
        <div style={{ ...muted, marginBottom: 8 }}>{registered?.email || "no email"} · ownership: {registered?.ownership || "unknown"} · {registered?.registered ? "registered" : "not registered"}</div>
        <div style={{ display: "grid", gridTemplateColumns: "repeat(auto-fit, minmax(220px, 1fr))", gap: 10 }}>{fields.map(field => {
          const id = `pif-review-batch-${index}-${field.key}`;
          const missing = view?.missing?.includes(field.key) || (client.values[field.key] ?? "") === "";
          const value = client.values[field.key] ?? "";
          const change = event => onChange(index, field.key, event.target.value);
          const control = field.allowed?.length
            ? <select id={id} style={input} value={value} disabled={!canEdit} onChange={change}>
                {!field.allowed.includes(value) && <option value={value}>{value || "Choose…"}</option>}
                {field.allowed.map(option => <option key={option} value={option}>{option}</option>)}
              </select>
            : <input id={id} style={input} value={value} readOnly={!canEdit} onChange={change} />;
          return <div key={field.key}><label style={label} htmlFor={id}>{field.label}</label>{control}<div style={muted}>{missing ? "Missing" : view?.sources?.[field.key] === "EDITED" ? "Edited" : "Extracted"}</div></div>;
        })}</div>
      </fieldset>;
    })}
    {canEdit && <div style={{ marginTop: 14 }}><button type="submit" style={primary} disabled={busy}>{busy ? "Saving…" : "Save changes"}</button></div>}
  </form>;
}

function OrderDetailView({ detail, products, editor, setEditor, preview, approvedPreview, dirty, canEdit, canSubmit, reviewerCanDecide,
  busy, action, onSave, onPreview, onSubmit, onRetryCase, blockingValidation }) {
  const owner = ownerPresentation(detail);
  function fieldChange(key, value) { setEditor(current => ({ ...current, fields: { ...current.fields, [key]: value } })); }
  function clientChange(index, key, value) { setEditor(current => ({ ...current, clients: current.clients.map((client, i) => i === index ? { ...client, [key]: value } : client) })); }
  function addClient() { setEditor(current => ({ ...current, clients: [...current.clients, { accountNumber: "", currency: "", amount: "" }] })); }
  function removeClient(index) { setEditor(current => ({ ...current, clients: current.clients.filter((_, i) => i !== index) })); }
  function batchChange(index, key, value) { setEditor(current => ({ ...current, modelClients: current.modelClients.map((client, i) => i === index ? { ...client, values: { ...client.values, [key]: value } } : client) })); }
  const batch = batchFields(detail);
  return <div style={{ display: "grid", gap: 16 }}>
    <div style={{ display: "flex", justifyContent: "space-between", alignItems: "start", gap: 12, flexWrap: "wrap" }}><div><h3 style={{ margin: 0, color: navy }}>Order review</h3><p style={{ ...muted, margin: "4px 0 0" }}>ID {detail.id} · optimistic version {detail.version}</p></div><Badge label={detail.status} tone={statusTone(detail.status)} /></div>
    {action.info && <Notice title="Update" text={action.info} />}
    {action.error && <Failure title={action.error.code || "Request failed"} error={action.error} />}
    {!canEdit && <Notice tone="warn" title="Read-only order" text={detail.trCode ? "Write actions are hidden because the server did not grant confirmed TR access, or the order is not awaiting verification." : "Write actions are hidden because the server did not grant uploader access to this review draft, or the order is not awaiting verification."} />}
    <section style={card}><h4 style={{ margin: "0 0 10px", color: navy }}>Case and inbound email</h4><dl style={{ display: "grid", gridTemplateColumns: "140px 1fr", gap: "6px 12px", margin: 0, fontSize: 13 }}><dt style={muted}>Case number</dt><dd style={{ margin: 0 }}>{detail.caseNumber || "–"}</dd><dt style={muted}>Case ID</dt><dd style={{ margin: 0 }}>{detail.caseId || "–"}</dd><dt style={muted}>Case error</dt><dd style={{ margin: 0, color: detail.caseError ? "#8a1f1f" : undefined }}>{detail.caseError || "–"}</dd><dt style={muted}>Sender / ownership</dt><dd style={{ margin: 0 }}>{owner.heading} {owner.detail && <span>{owner.detail}</span>}<div style={muted}>{owner.status}</div></dd><dt style={muted}>From</dt><dd style={{ margin: 0 }}>{detail.email?.from || "–"}</dd><dt style={muted}>Subject</dt><dd style={{ margin: 0 }}>{detail.email?.subject || "–"}</dd><dt style={muted}>Received</dt><dd style={{ margin: 0 }}>{formatTime(detail.email?.receivedAt)}</dd></dl>{detail.caseError && <button type="button" style={{ ...button, marginTop: 12 }} disabled={busy || !reviewerCanDecide} onClick={onRetryCase}>Retry opening Case</button>}<div style={{ marginTop: 14 }}><strong style={{ fontSize: 13, color: navy }}>Plain-text inbound body</strong><pre style={preStyle}>{detail.email?.body || "(no text body)"}</pre></div></section>
    {batch.length > 0 ? <BatchFieldsForm detail={detail} products={products} editor={editor} canEdit={canEdit} busy={busy} onSave={onSave} onChange={batchChange} /> :
    <form onSubmit={onSave} style={card}><h4 style={{ margin: "0 0 10px", color: navy }}>Fields</h4><div style={{ display: "grid", gridTemplateColumns: "repeat(auto-fit, minmax(220px, 1fr))", gap: 10 }}>{(detail.fields || []).map(field => <div key={field.key}><label style={label} htmlFor={`pif-review-field-${field.key}`}>{field.label} {field.mandatory && <span title="Mandatory">*</span>} {field.internal && <span title="Internal Products Desk field">(internal)</span>}</label><input id={`pif-review-field-${field.key}`} style={input} value={editor.fields[field.key] ?? ""} readOnly={!canEdit} onChange={event => fieldChange(field.key, event.target.value)} /><div style={muted}>Source: {field.source || "–"}{field.mandatory ? " · mandatory" : ""}{field.internal ? " · Products Desk only" : ""}</div></div>)}</div><h4 style={{ margin: "18px 0 10px", color: navy }}>Clients</h4><div style={{ display: "grid", gap: 8 }}>{editor.clients.map((client, index) => <div key={index} style={{ display: "grid", gridTemplateColumns: "1.3fr .7fr 1fr auto", gap: 8, alignItems: "end" }}><div><label style={label} htmlFor={`client-account-${index}`}>Account number</label><input id={`client-account-${index}`} style={input} value={client.accountNumber} readOnly={!canEdit} onChange={event => clientChange(index, "accountNumber", event.target.value)} /></div><div><label style={label} htmlFor={`client-currency-${index}`}>Currency</label><input id={`client-currency-${index}`} style={input} value={client.currency} readOnly={!canEdit} onChange={event => clientChange(index, "currency", event.target.value)} /></div><div><label style={label} htmlFor={`client-amount-${index}`}>Amount</label><input id={`client-amount-${index}`} style={input} value={client.amount} readOnly={!canEdit} onChange={event => clientChange(index, "amount", event.target.value)} /></div>{canEdit && <button type="button" style={danger} onClick={() => removeClient(index)} aria-label={`Remove client ${index + 1}`}>Remove</button>}<div style={{ gridColumn: "1 / -1", ...muted }}>{detail.clients?.[index]?.name || "Unknown client"} · {detail.clients?.[index]?.email || "no email"} · ownership: {detail.clients?.[index]?.ownership || "unknown"} · {detail.clients?.[index]?.registered ? "registered" : "not registered"}</div></div>)}</div>{canEdit && <button type="button" style={{ ...button, marginTop: 10 }} onClick={addClient}>Add client</button>}{canEdit && <div style={{ marginTop: 14 }}><button type="submit" style={primary} disabled={busy}>{busy ? "Saving…" : "Save changes"}</button></div>}</form>}
    <ValidationFlags flags={detail.flags} />
    <section style={card}>
      <h4 style={{ margin: "0 0 10px", color: navy }}>Email preview</h4>
      {preview && <PreviewEmails preview={preview} />}
      {canEdit && dirty && <p style={muted}>Save changes before previewing the emails.</p>}
      {canEdit && !dirty && !preview && <p style={muted}>Preview the saved order before submitting.</p>}
      {preview && !approvedPreview && !preview.problems?.length && <p style={muted}>Generate a new preview before submitting.</p>}
      {canEdit && <button type="button" style={primary} disabled={busy || dirty} onClick={onPreview}>{busy ? "Working…" : "Preview emails"}</button>}
    </section>
    {canEdit && <section style={card}><h4 style={{ margin: "0 0 10px", color: navy }}>Decision</h4><p style={muted}>Submit sends the PIF to the client and the order to the Products Desk.</p><div style={{ display: "flex", gap: 8, marginTop: 12, flexWrap: "wrap" }}><button type="button" style={primary} disabled={!canSubmit} onClick={onSubmit}>Submit</button></div>{(detail.canSubmit === false || blockingValidation) && <p style={{ ...muted, color: "#8a1f1f" }}>Submit is blocked by the validation flags above.</p>}</section>}
    <History history={detail.history} />
  </div>;
}

function ValidationFlags({ flags }) { return <section style={card}><h4 style={{ margin: "0 0 10px", color: navy }}>Validation flags</h4>{!flags?.length ? <p style={muted}>No validation flags.</p> : <ul style={{ margin: 0, paddingLeft: 20 }}>{flags.map((flag, index) => <li key={`${flag.code}-${index}`} style={{ marginBottom: 5, color: flag.blocking ? "#8a1f1f" : "#7a5a00" }}><strong>{flag.blocking ? "Blocking" : "Warning"}</strong>{flag.code && <code style={{ marginLeft: 5 }}>{flag.code}</code>} — {flag.message || "No further details were provided."}{flag.field ? ` (${flag.field})` : ""}</li>)}</ul>}</section>; }

function PreviewEmails({ preview }) { return <div style={{ display: "grid", gap: 12, marginBottom: 12 }}>{preview.problems?.length > 0 && <Notice tone="warn" title="Preview problems" text={preview.problems.map(problem => `${problem.kind || "Email"}: ${problem.message}`).join("\n")} />}{(preview.emails || []).map((email, index) => <article key={`${email.templateKey}-${index}`} style={{ border: "1px solid #e6ebf1", borderRadius: 6, padding: 12 }}><div style={{ fontSize: 12, color: navy, fontWeight: 700 }}>{email.kind || "Email"} · template {email.templateKey || "–"} v{email.templateVersion ?? "–"}</div><div style={{ ...muted, marginTop: 4 }}>To: {addresses(email.to)}{email.cc?.length ? ` · Cc: ${addresses(email.cc)}` : ""}</div><h5 style={{ margin: "8px 0", fontSize: 14 }}>{email.subject || "(no subject)"}</h5><pre style={preStyle}>{email.textBody || "(no plain-text body)"}</pre>{email.htmlBody && <><div style={{ ...label, marginTop: 10 }}>HTML preview (sandboxed)</div><EmailPreview htmlBody={email.htmlBody} textBody={email.textBody} index={index} /></>}</article>)}</div>; }
function addresses(addressesList) { return (addressesList || []).map(address => address?.name ? `${address.name} <${address.email}>` : address?.email).filter(Boolean).join(", ") || "–"; }
function History({ history }) { return <section style={card}><h4 style={{ margin: "0 0 10px", color: navy }}>Audit history</h4>{!history?.length ? <p style={muted}>No audit events.</p> : <ol style={{ margin: 0, paddingLeft: 22 }}>{history.map((event, index) => <li key={`${event.occurredAt}-${index}`} style={{ marginBottom: 8 }}><strong>{event.eventType || "Event"}</strong> · {event.actor || "system"} · {formatTime(event.occurredAt)}{event.details && <pre style={{ ...preStyle, marginTop: 4, maxHeight: 130 }}>{JSON.stringify(event.details, null, 2)}</pre>}</li>)}</ol>}</section>; }
function Badge({ label: text, tone }) { return <span style={{ ...tones[tone], borderRadius: 10, padding: "2px 8px", fontSize: 12, fontWeight: 700, whiteSpace: "nowrap" }}>{text}</span>; }
function Notice({ tone = "info", title, text }) { return <div role={tone === "error" ? "alert" : undefined} style={{ border: "1px solid #d9e0e8", borderRadius: 6, padding: 10, background: tone === "warn" ? "#fffaeb" : "#f6f8fa" }}><strong style={{ fontSize: 13 }}>{title}</strong>{text && <p style={{ margin: "4px 0 0", fontSize: 13, whiteSpace: "pre-wrap" }}>{text}</p>}</div>; }
function Failure({ title, error = {}, onRetry }) { return <div role="alert" style={{ ...card, borderColor: "#e0b4b4", background: "#fdf3f3" }}><h3 style={{ margin: "0 0 6px", color: "#8a1f1f", fontSize: 15 }}>{title}{error.code ? ` — ${error.code}` : ""}</h3><p style={{ margin: 0, fontSize: 13, whiteSpace: "pre-wrap" }}>{error.message || "The request failed."}</p>{error.details?.length > 0 && <ul style={{ margin: "8px 0 0", fontSize: 12 }}>{error.details.map((item, index) => <li key={index}>{typeof item === "string" ? item : JSON.stringify(item)}</li>)}</ul>}{onRetry && <button type="button" style={{ ...button, marginTop: 10 }} onClick={onRetry}>Retry</button>}</div>; }
const preStyle = { whiteSpace: "pre-wrap", wordBreak: "break-word", fontSize: 12, background: "#f6f8fa", border: "1px solid #e6ebf1", borderRadius: 6, padding: 10, maxHeight: 360, overflow: "auto", margin: "8px 0 0" };
