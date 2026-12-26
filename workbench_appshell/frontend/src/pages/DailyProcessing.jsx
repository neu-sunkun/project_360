import { Fragment, useEffect, useState } from "react";
import { ChevronRight, Clock3, Play, RefreshCw } from "lucide-react";
import "./DailyProcessing.css";

const endpoint = "/admin/daily-processing";
const recoverable = new Set(["failed", "interrupted", "warning"]);
const dateTime = new Intl.DateTimeFormat("en-SG", {
  timeZone: "Asia/Singapore", dateStyle: "medium", timeStyle: "short", hourCycle: "h23",
});
const labels = {
  succeeded: "Succeeded", warning: "Succeeded with exceptions", failed: "Failed", interrupted: "Interrupted",
  running: "Running", queued: "Queued", expired: "Request expired", disabled: "Disabled", unknown: "Unknown",
  current: "Up to date", behind: "Behind", pending: "Awaiting refresh",
  unavailable: "Unavailable", untracked: "No marker",
};
function time(value) {
  const parsed = new Date(value || "");
  return Number.isNaN(parsed.getTime()) ? "—" : dateTime.format(parsed);
}
function Status({ value }) {
  return <span className="daily-status" data-status={value}><span aria-hidden="true"/>{labels[value] ?? labels.unknown}</span>;
}

function DiagnosticLog({ log }) {
  if (!log) return <p>Loading diagnostics…</p>;
  if (log.error) return <p role="alert">The log is unavailable for this run.</p>;
  if (!log.entries?.length) return log.lines?.length
    ? <pre>{log.lines.join("\n")}</pre>
    : <p>No diagnostic entries were recorded.</p>;
  return <>
    <ul className="daily-diagnostic-list">
      {log.entries.map(entry => <li key={JSON.stringify([entry.code, entry.stage])}>
        <div className="daily-diagnostic-label">
          {entry.stage && <strong>{entry.stage}</strong>}
          <code>{entry.code}</code>
        </div>
        <p>{entry.description}</p>
        {entry.nextStep && <p className="daily-diagnostic-next">{entry.nextStep}</p>}
      </li>)}
    </ul>
    {log.lines?.length > 0 && <details className="daily-diagnostic-original">
      <summary>Recorded messages</summary>
      <pre>{log.lines.join("\n")}</pre>
    </details>}
  </>;
}

export default function DailyProcessing({ apiClient }) {
  const [data, setData] = useState(null);
  const [refresh, setRefresh] = useState(0);
  const [error, setError] = useState("");
  const [selected, setSelected] = useState("gold");
  const [selectedRun, setSelectedRun] = useState("");
  const [log, setLog] = useState(null);
  const [confirm, setConfirm] = useState(null);
  const [recoveryRun, setRecoveryRun] = useState("");
  const [recovery, setRecovery] = useState(null);
  const [submitting, setSubmitting] = useState(false);
  const [feedback, setFeedback] = useState(null);
  const jobs = data?.jobs || [];
  const activeJob = jobs.find(job => job.id === selected);
  const runs = activeJob?.runs || [];

  useEffect(() => {
    const abort = new AbortController();
    let timer;
    async function load() {
      try {
        const { data: snapshot } = await apiClient.get(endpoint, { signal: abort.signal });
        if (abort.signal.aborted) return;
        setData(snapshot);
        setError("");
      } catch (failure) {
        if (!abort.signal.aborted) setError(failure.response?.status === 403
          ? "Daily Processing is available to administrators." : "Daily Processing could not be refreshed.");
      } finally {
        if (!abort.signal.aborted) timer = setTimeout(load, 12000);
      }
    }
    load();
    return () => { clearTimeout(timer); abort.abort(); };
  }, [apiClient, refresh]);

  useEffect(() => {
    if (!selectedRun) return;
    const abort = new AbortController();
    apiClient.get(`${endpoint}/jobs/${selected}/runs/${encodeURIComponent(selectedRun)}/log`, { signal: abort.signal })
      .then(({ data }) => { if (!abort.signal.aborted) setLog({ lines: data.lines, entries: data.entries }); })
      .catch(() => { if (!abort.signal.aborted) setLog({ error: true }); });
    return () => abort.abort();
  }, [apiClient, selected, selectedRun]);

  const recoveryUrl = recoveryRun && `${endpoint}/jobs/${selected}/runs/${encodeURIComponent(recoveryRun)}/recovery`;
  useEffect(() => {
    if (!recoveryUrl) return;
    const abort = new AbortController();
    apiClient.get(recoveryUrl, { signal: abort.signal })
      .then(({ data: preview }) => { if (!abort.signal.aborted) setRecovery(preview); })
      .catch(failure => {
        if (!abort.signal.aborted) setRecovery({ error: failure.response?.data?.error || "The recovery preview is unavailable." });
      });
    return () => abort.abort();
  }, [apiClient, recoveryUrl]);

  async function submitRecovery() {
    if (!recoveryUrl || recovery?.state !== "ready" || submitting) return;
    setSubmitting(true);
    setFeedback(null);
    try {
      await apiClient.post(recoveryUrl, { version: recovery.version });
      setRecoveryRun("");
      setRecovery(null);
      setFeedback({ text: `${activeJob.label} recovery was requested. Check run history for the outcome.` });
    } catch (failure) {
      setRecovery({ error: failure.response?.data?.error || "Recovery could not be requested. Open a new preview before trying again." });
    } finally {
      setSubmitting(false);
      setRefresh(value => value + 1);
    }
  }

  async function submit() {
    if (!confirm || submitting) return;
    const job = confirm;
    setSubmitting(true);
    setFeedback(null);
    try {
      await apiClient.post(`${endpoint}/jobs/${job.id}/runs`, {});
      setFeedback({ text: `${job.label} was requested. Check run history for the outcome.` });
      viewRuns(job.id);
    } catch (failure) {
      setFeedback({ error: true, text: failure.response?.data?.error || "The run could not be requested. Refresh the job list before trying again." });
    } finally {
      setConfirm(null);
      setSubmitting(false);
      setRefresh(value => value + 1);
    }
  }

  function viewRuns(id) {
    setSelected(id);
    setSelectedRun("");
    setLog(null);
    setRecoveryRun("");
    setRecovery(null);
  }

  return <main className="daily-processing">
    <header className="daily-header">
      <div>
        <p className="daily-eyebrow">Administration</p>
        <h1>Daily Processing</h1>
        <p>Monitor database refresh jobs and data freshness.</p>
      </div>
      <div className="daily-header-actions">
        {data && <span className="daily-environment">{data.environment}</span>}
        <button className="daily-button" type="button" onClick={() => setRefresh(value => value + 1)}>
          <RefreshCw size={14} aria-hidden="true"/> Refresh
        </button>
      </div>
    </header>
    {error && <p className="daily-notice" role="alert">{error}</p>}
    {!data && !error && <p role="status">Loading daily processing…</p>}
    {data && <>
      {!data.available && <p className="daily-notice" role="status">The job monitor is unavailable. Displayed history may be out of date.</p>}
      <section className="daily-panel" aria-labelledby="daily-jobs">
        <header className="daily-panel-heading">
          <div><h2 id="daily-jobs">Scheduled jobs</h2><p>All times shown in Singapore time (GMT+8).</p></div>
          {data.checkedAt && <span className="daily-secondary"><Clock3 size={13} aria-hidden="true"/> Checked {time(data.checkedAt)}</span>}
        </header>
        <div className="daily-scroll">
          <table className="daily-table">
            <thead><tr><th>Job</th><th>Schedule</th><th>Status</th><th>Last run</th><th>Actions</th></tr></thead>
            <tbody>{jobs.map(job => <tr key={job.id} data-selected={selected === job.id}>
              <th scope="row">{job.label}</th>
              <td>{job.schedule}{job.nextRun && <small>Next {time(job.nextRun)}</small>}</td>
              <td><Status value={job.status}/></td>
              <td>{time(job.runs[0]?.startedAt)}</td>
              <td><div className="daily-actions">
                <button className="daily-button" aria-pressed={selected === job.id} type="button" onClick={() => viewRuns(job.id)}>View runs</button>
                {data.canTrigger && <button className="daily-button daily-primary" type="button"
                  disabled={!job.canRun || !!error || submitting || !!confirm || !!recoveryRun} aria-label={`Run ${job.label}`}
                  onClick={() => setConfirm(job)}><Play size={12} aria-hidden="true"/> Run now</button>}
              </div></td>
            </tr>)}</tbody>
          </table>
        </div>
        {confirm && <div className="daily-confirm" role="group" aria-label="Confirm manual run">
          <div><strong>Run {confirm.label} now?</strong>
            <p>{confirm.id === "gold" ? "This runs the Gold refresh chain, including any configured downstream stages." : "This runs the job against the current eligible publication."}</p>
          </div>
          <div className="daily-actions">
            <button className="daily-button" type="button" autoFocus disabled={submitting} onClick={() => setConfirm(null)}>Cancel</button>
            <button className="daily-button daily-primary" type="button" disabled={submitting} onClick={submit}>{submitting ? "Submitting…" : "Confirm run"}</button>
          </div>
        </div>}
        {feedback && <p className={`daily-feedback${feedback.error ? " daily-notice" : ""}`} role={feedback.error ? "alert" : "status"}>{feedback.text}</p>}
      </section>
      <section className="daily-panel" aria-labelledby="daily-history">
        <header className="daily-panel-heading">
          <div><h2 id="daily-history">Run history</h2><p>{activeJob?.label}</p></div>
        </header>
        {!runs.length ? <p className="daily-empty">No run history is available for this job.</p> : <div className="daily-scroll">
          <table className="daily-table">
            <thead><tr><th>Started</th><th>Finished</th><th>Trigger</th><th>Status</th><th>Diagnostics</th></tr></thead>
            <tbody>{runs.map(run => {
              const expanded = selectedRun === run.id;
              const logId = `daily-log-${selected}-${run.id}`;
              const previewing = recoveryRun === run.id;
              const recoveryId = `daily-recovery-${selected}-${run.id}`;
              return <Fragment key={run.id}>
                <tr>
                  <td>{time(run.startedAt)}</td><td>{time(run.finishedAt)}</td><td>{run.origin}</td>
                  <td><Status value={run.status}/></td>
                  <td><div className="daily-actions"><button type="button" className="daily-text-button" aria-expanded={expanded} aria-controls={expanded ? logId : undefined}
                    onClick={() => { setSelectedRun(expanded ? "" : run.id); setLog(null); }}>
                    {expanded ? "Hide log" : "View log"} <ChevronRight size={14} aria-hidden="true"/>
                  </button>
                  {data.canTrigger && recoverable.has(run.status) && <button type="button" className="daily-button"
                    aria-expanded={previewing} aria-controls={previewing ? recoveryId : undefined}
                    disabled={!data.available || !!error || submitting || !!confirm}
                    onClick={() => { setRecovery(null); setRecoveryRun(previewing ? "" : run.id); }}>
                    {previewing ? "Hide preview" : "Recover missed processing"}
                  </button>}
                  </div></td>
                </tr>
                {expanded && <tr className="daily-log-row">
                  <td colSpan={5}>
                    <div id={logId} className="daily-log" aria-live="polite">
                      <strong>{run.status === "failed" ? "Error log" : "Run diagnostics"} · {time(run.startedAt)}</strong>
                      <DiagnosticLog log={log}/>
                    </div>
                  </td>
                </tr>}
                {previewing && <tr className="daily-log-row"><td colSpan={5}>
                  <div id={recoveryId} className="daily-log" role="region" aria-label="Recovery preview">
                    <strong>Recovery preview</strong>
                    {!recovery ? <p role="status">Checking the latest Gold publication…</p> : recovery.error ?
                      <p role="alert">{recovery.error}</p> : <>
                        <dl className="daily-recovery-details">
                          <div><dt>Missed run</dt><dd>{time(recovery.missedAt)}</dd></div>
                          <div><dt>Verified Gold publication</dt><dd>{time(recovery.goldPublication)}</dd></div>
                          {recovery.laterSuccess && <div><dt>Later successful run</dt><dd>{time(recovery.laterSuccess)}</dd></div>}
                        </dl>
                        <p>{recovery.detail}</p>
                      </>}
                    <div className="daily-actions daily-recovery-actions">
                      <button type="button" className="daily-button" disabled={submitting}
                        onClick={() => { setRecoveryRun(""); setRecovery(null); }}>Close preview</button>
                      {recovery?.state === "ready" && <button type="button" className="daily-button daily-primary"
                        disabled={submitting || !!error || !data.available} onClick={submitRecovery}>
                        {submitting ? "Submitting…" : "Confirm recovery"}
                      </button>}
                    </div>
                  </div>
                </td></tr>}
              </Fragment>;
            })}</tbody>
          </table>
        </div>}
      </section>
      <section className="daily-panel" aria-labelledby="daily-freshness">
        <header className="daily-panel-heading">
          <div><h2 id="daily-freshness">Data freshness</h2><p>Scheduled sources are compared against the latest expected Gold publication.</p></div>
        </header>
        <div className="daily-scroll">
          <table className="daily-table">
            <thead><tr><th>System or data source</th><th>Last verified update</th><th>Status</th><th>Evidence</th></tr></thead>
            <tbody>{data.freshness.map(source => <tr key={source.id || source.name}>
              <th scope="row">{source.name}</th><td>{time(source.lastUpdated)}</td>
              <td><Status value={source.status}/></td><td>{source.evidence}</td>
            </tr>)}</tbody>
          </table>
        </div>
      </section>
    </>}
  </main>;
}
