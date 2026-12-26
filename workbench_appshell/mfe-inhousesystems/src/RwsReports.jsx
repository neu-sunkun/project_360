import React, { useCallback, useEffect, useRef, useState } from "react";
import { formatDate, formatDateTime } from "./utils/dateTime";

const reportType = "rws-accounts";
const pending = job => ["queued", "running"].includes(job?.status);
const labels = { OPENING: "RWS Account Opening", AMENDMENT: "RWS Account Amendment", CLOSING: "RWS Account Closing" };

export default function RwsReports({ apiClient, linkedExportId }) {
  const [criteria, setCriteria] = useState({ action: "OPENING", startDate: "", endDate: "" });
  const [preview, setPreview] = useState(null);
  const [job, setJob] = useState(null);
  const [generating, setGenerating] = useState(false);
  const [starting, setStarting] = useState(false);
  const [downloading, setDownloading] = useState(false);
  const [cancelling, setCancelling] = useState(false);
  const [error, setError] = useState("");
  const [downloadError, setDownloadError] = useState("");
  const mounted = useRef(false);
  const submitLocked = useRef(false);
  const autoDownload = useRef(null);
  const downloadAttempted = useRef(null);

  useEffect(() => {
    mounted.current = true;
    return () => { mounted.current = false; };
  }, []);

  useEffect(() => {
    if (!linkedExportId) return;
    let active = true;
    const controller = new AbortController();
    apiClient.get(`/exports/${encodeURIComponent(linkedExportId)}`, { signal: controller.signal })
      .then(({ data }) => {
        if (data.reportType !== reportType) throw new Error("Unexpected export type");
        if (active) setJob(data);
      })
      .catch(failure => {
        if (active) setError(failure.response?.status === 404
          ? "This report file has expired or is unavailable to your account. Generate a new report below."
          : "The linked report could not be loaded. Please reopen the notification to retry.");
      });
    return () => { active = false; controller.abort(); };
  }, [apiClient, linkedExportId]);

  useEffect(() => {
    if (!pending(job)) return;
    let active = true;
    let inFlight = false;
    const controller = new AbortController();
    const timer = setInterval(async () => {
      if (inFlight) return;
      inFlight = true;
      try {
        const { data } = await apiClient.get(`/exports/${encodeURIComponent(job.id)}`, { signal: controller.signal });
        if (data.reportType !== reportType) throw new Error("Unexpected export type");
        if (active) {
          // A late polling response must not restore "running" after Cancel.
          setJob(current => current?.id === data.id && pending(current) ? data : current);
          setError("");
        }
      } catch (failure) {
        if (active) {
          if (failure.response?.status === 404) {
            setJob(null);
            autoDownload.current = null;
            setError("This export is no longer available. Generate a new report.");
          } else setError("Could not check report progress. Retrying…");
        }
      } finally { inFlight = false; }
    }, 3000);
    return () => { active = false; controller.abort(); clearInterval(timer); };
  }, [apiClient, job?.id, job?.status]);

  const download = useCallback(async item => {
    if (!item || item.status !== "completed" || item.reportType !== reportType) return;
    setDownloading(true);
    setDownloadError("");
    try {
      const { data } = await apiClient.get(`/exports/${encodeURIComponent(item.id)}/download`, { responseType: "blob" });
      if (!mounted.current) return;
      const url = URL.createObjectURL(data);
      const link = document.createElement("a");
      link.href = url;
      link.download = `rws-accounts-${item.id}.csv`;
      document.body.appendChild(link);
      link.click();
      link.remove();
      setTimeout(() => URL.revokeObjectURL(url), 60000);
    } catch {
      if (mounted.current) setDownloadError("The CSV is ready, but the download failed. Select Download CSV to retry.");
    } finally { if (mounted.current) setDownloading(false); }
  }, [apiClient]);

  useEffect(() => {
    if (job?.status === "completed" && autoDownload.current === job.id && downloadAttempted.current !== job.id) {
      downloadAttempted.current = job.id;
      download(job);
    }
  }, [job, download]);

  const busy = generating || starting || downloading || cancelling || pending(job);
  const submit = async event => {
    event.preventDefault();
    if (submitLocked.current || busy) return;
    if (!criteria.endDate) { setError("End date is required."); return; }
    if (criteria.startDate && criteria.startDate > criteria.endDate) { setError("Start date must not be after end date."); return; }
    submitLocked.current = true;
    setGenerating(true);
    setPreview(null);
    setJob(null);
    autoDownload.current = null;
    setError("");
    setDownloadError("");
    const parameters = { ...criteria, startDate: criteria.startDate || criteria.endDate };
    try {
      const { data } = await apiClient.post("/inhouse-systems/rws/reports/preview", parameters);
      if (mounted.current) setPreview(data);
    } catch (failure) {
      if (mounted.current) setError(failure.response?.data?.error || "Could not generate the report preview. Please try again.");
    } finally {
      submitLocked.current = false;
      if (mounted.current) setGenerating(false);
    }
  };

  const exportCsv = async () => {
    if (!preview || busy || submitLocked.current) return;
    if (job?.status === "completed" && Date.parse(job.expiresAt) > Date.now()) {
      await download(job);
      return;
    }
    submitLocked.current = true;
    setStarting(true);
    setJob(null);
    setError("");
    setDownloadError("");
    try {
      // Send only the reviewed criteria/cutoff, never the browser's limited rows.
      const { data } = await apiClient.post("/exports", { reportType, parameters: preview.parameters });
      if (mounted.current) {
        autoDownload.current = data.id;
        downloadAttempted.current = null;
        setJob(data);
      }
    } catch (failure) {
      if (mounted.current) setError(failure.response?.data?.error || "Could not start the CSV export. Check your exports before retrying if the connection was interrupted.");
    } finally {
      submitLocked.current = false;
      if (mounted.current) setStarting(false);
    }
  };

  const cancel = async () => {
    if (!pending(job) || cancelling) return;
    setCancelling(true);
    try {
      const { data } = await apiClient.post(`/exports/${encodeURIComponent(job.id)}/cancel`);
      if (mounted.current) { setJob(data); setError(""); }
    } catch (failure) {
      if (mounted.current) setError(failure.response?.data?.error || "Could not cancel the report. Please try again.");
    } finally { if (mounted.current) setCancelling(false); }
  };

  const completed = job?.status === "completed";
  const expired = completed && Date.parse(job.expiresAt) <= Date.now();
  const cancelled = job?.error === "Cancelled by user";
  const percent = completed ? 100 : job?.estimatedRows > 0 ? Math.min(99, Math.floor(job.processedRows / job.estimatedRows * 100)) : null;
  const change = (field, value) => {
    if (busy) return;
    setCriteria(current => ({ ...current, [field]: value }));
    setPreview(null);
    setJob(null);
    setError("");
    setDownloadError("");
    autoDownload.current = null;
  };
  const submitted = preview?.parameters;
  const display = (column, value) => {
    if (value == null || value === "") return "—";
    if (["reportDate", "createdDate", "updatedDate"].includes(column.key)) return formatDateTime(value);
    if (["rwsDate", "blockDate"].includes(column.key)) return formatDate(value);
    if (column.key === "blocked") return <span className={value === "Yes" ? "rws-indicator-yes" : "rws-indicator-no"}>{value}</span>;
    return String(value);
  };
  return <>
    <h3>RWS Reports</h3>
    <p className="rws-muted">Generate a preview, review the matching RWS records, then download the CSV. Dates use Singapore time (GMT+8), including the entire end date.</p>
    <form onSubmit={submit}>
      <fieldset disabled={busy} className="rws-report-fields">
        <label className="rws-field rws-narrow"><span>Report Type</span><select value={criteria.action} onChange={event => change("action", event.target.value)}>{Object.entries(labels).map(([key, label]) => <option key={key} value={key}>{label}</option>)}</select></label>
        <div className="rws-form-grid">
          <label className="rws-field"><span>Start Date <small>(optional)</small></span><input type="date" value={criteria.startDate} max={criteria.endDate || undefined} onChange={event => change("startDate", event.target.value)} /></label>
          <label className="rws-field"><span>End Date <span aria-hidden="true">*</span></span><input type="date" required aria-required="true" value={criteria.endDate} min={criteria.startDate || undefined} onChange={event => change("endDate", event.target.value)} /></label>
        </div>
      </fieldset>
      <p className="rws-report-help">End date is required. Leave Start Date empty to use just that day. Opening covers the first RWS record on an account, Amendment covers changes to existing accounts, and Closing covers removal of the last RWS record. Closing uses the saved pre-deletion values.</p>
      <div className="rws-actions">
        <button type="submit" className="rws-primary" disabled={busy} aria-busy={generating}>
          {generating && <span className="rws-spinner" aria-hidden="true" />}
          {generating ? "Generating report…" : "Generate Report"}
        </button>
        <button type="button" className="rws-secondary" disabled={!preview || busy} aria-busy={starting || downloading || pending(job)} onClick={exportCsv}>
          {(starting || downloading || pending(job)) && <span className="rws-spinner" aria-hidden="true" />}
          {downloading ? "Downloading CSV…" : starting ? "Starting export…" : cancelling ? "Cancelling…" : job?.status === "queued" ? "Export queued…" : job?.status === "running" ? "Generating CSV…" : "Download CSV"}
        </button>
        {pending(job) && <button type="button" className="rws-secondary" disabled={cancelling} onClick={cancel}>Cancel export</button>}
      </div>
    </form>
    {error && <p className="rws-error" role="alert">{error}</p>}
    {downloadError && <p className="rws-error" role="alert">{downloadError}</p>}
    {!preview && linkedExportId && job?.status === "completed" && <div className="rws-actions">
      <button type="button" className="rws-secondary" disabled={busy || expired} onClick={() => download(job)} aria-busy={downloading}>
        {downloading && <span className="rws-spinner" aria-hidden="true" />}{downloading ? "Downloading CSV…" : "Download linked CSV again"}
      </button>
    </div>}
    {preview && <section className="rws-report-preview" aria-label="RWS report preview">
      <h4>Report preview</h4>
      <p>{labels[submitted.action]} · {formatDate(submitted.startDate)} – {formatDate(submitted.endDate)} (GMT+8)</p>
      <p role="status">{Number(preview.totalCount).toLocaleString()} matching records. Showing {preview.items.length.toLocaleString()} of {Number(preview.totalCount).toLocaleString()} (up to {preview.limit} rows). Download CSV exports all matching records, not just this preview.</p>
      <div className="rws-table-scroll rws-report-preview-scroll" tabIndex={0} role="region" aria-label="Report results; scroll to review all columns">
        <table><thead><tr>{preview.columns.map(column => <th key={column.key} scope="col">{column.label}</th>)}</tr></thead>
          <tbody>{preview.items.length ? preview.items.map((row, index) => <tr key={row.id || index}>{preview.columns.map(column => <td key={column.key}>{display(column, row[column.key])}</td>)}</tr>) : <tr><td colSpan={preview.columns.length} className="rws-empty">No records match this report. Download CSV will contain column headers only.</td></tr>}</tbody>
        </table>
      </div>
    </section>}
    {(preview || linkedExportId) && job && <div className="rws-report-status" role="status">
      <h4>{cancelled ? "Export cancelled" : job.status === "failed" ? "Export failed" : completed ? "CSV report ready" : "Report generation in progress"}</h4>
      {submitted && <p>{labels[submitted.action]} · {formatDate(submitted.startDate)} – {formatDate(submitted.endDate)} (GMT+8)</p>}
      <p>{cancelled ? "No CSV was generated." : job.status === "failed" ? job.error || "Please try again." : completed ? `${Number(job.rowCount || 0).toLocaleString()} records exported${job.rowCount === 0 ? "; no matching records, so the CSV contains headers only" : ""}.` : job.status === "queued" ? "Waiting for the export worker…" : `${Number(job.processedRows || 0).toLocaleString()}${job.estimatedRows == null ? "" : ` of approximately ${Number(job.estimatedRows).toLocaleString()}`} records written.`}</p>
      {(pending(job) || completed) && <div className="rws-report-progress" role="progressbar" aria-label="RWS CSV export progress" aria-valuemin={percent == null ? undefined : 0} aria-valuemax={percent == null ? undefined : 100} aria-valuenow={percent ?? undefined} aria-valuetext={percent == null ? "Generating report; total not yet available" : `${percent}%`}><span style={{ width: percent == null ? "30%" : `${percent}%` }} className={percent == null ? "rws-report-indeterminate" : ""} /></div>}
      {completed && <p>{expired ? "This file has expired. Select Download CSV to generate it again." : `Download available until ${formatDateTime(job.expiresAt)}.`}</p>}
    </div>}
  </>;
}
