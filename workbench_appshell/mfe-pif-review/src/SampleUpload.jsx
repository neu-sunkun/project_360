import { useEffect, useRef, useState } from "react";
import { errorMessage, INTAKE_PATH, isCancelled, uploadOutcome } from "./view";
import { pollIntakeStatus } from "./intakePolling";

const panel = { border: "1px solid #d9e0e8", borderRadius: 8, padding: 16, background: "#fff" };
const muted = { color: "#5b6b7d", fontSize: 12 };

function pollResult(name, inboundEmailId, polled) {
  if (polled.state === "READY") return {
    name, inboundEmailId, ok: true, retryableStatus: false,
    text: `${name}: order draft is ready for review. Ownership status is shown in the review.`,
  };
  if (polled.state === "FAILED") return {
    name, inboundEmailId, ok: false, retryableStatus: true,
    text: `${name}: extraction failed (${polled.status?.extractionErrorCode || "EXTRACTION_FAILED"}). Retry status or refresh orders to check for an empty review draft.`,
  };
  if (polled.state === "REJECTED") return { ...uploadOutcome(name, polled.status), inboundEmailId, retryableStatus: false };
  if (polled.state === "ERROR") {
    const failure = errorMessage(polled.error);
    return {
      name, inboundEmailId, ok: false, retryableStatus: false,
      text: `${name}: intake status failed${failure.code ? `, ${failure.code}` : ""}: ${failure.message}`,
    };
  }
  return {
    name, inboundEmailId, ok: false, retryableStatus: true,
    text: `${name}: extraction is still processing after the polling timeout. Retry status or refresh orders to check for a draft.`,
  };
}

/**
 * Dev testing: sample order emails (.eml or Outlook .msg) go through pif-service's normal intake checks, one file at
 * a time. In EKS dev, the uploader may edit the resulting review draft, but this does not confirm dealer ownership.
 */
export default function SampleUpload({ apiClient, onUploaded, onOrderReady }) {
  const [results, setResults] = useState([]);
  const [busy, setBusy] = useState(false);
  const mounted = useRef(true);
  const generation = useRef(0);
  const activeRun = useRef(null);

  useEffect(() => () => {
    mounted.current = false;
    generation.current += 1;
    activeRun.current?.controller.abort();
    activeRun.current = null;
  }, []);

  function beginRun(clearResults) {
    activeRun.current?.controller.abort();
    const run = { generation: generation.current + 1, controller: new AbortController() };
    generation.current = run.generation;
    activeRun.current = run;
    if (clearResults) setResults([]);
    setBusy(true);
    return run;
  }

  function isCurrent(run) {
    return mounted.current && activeRun.current === run && generation.current === run.generation && !run.controller.signal.aborted;
  }

  function isLive(run) {
    return mounted.current && generation.current === run.generation && !run.controller.signal.aborted;
  }

  function replaceResult(index, result, run) {
    setResults(current => isLive(run) ? current.map((item, itemIndex) => itemIndex === index ? result : item) : current);
  }

  function finishRun(run) {
    if (!isCurrent(run)) return;
    activeRun.current = null;
    setBusy(false);
  }

  async function upload(event) {
    const files = Array.from(event.target.files || []);
    event.target.value = "";
    if (!files.length) return;
    const run = beginRun(true);
    try {
      for (const [index, file] of files.entries()) {
        if (!isCurrent(run)) return;
        try {
          const response = await apiClient.post(INTAKE_PATH, file, {
            headers: { "Content-Type": "application/octet-stream" }, signal: run.controller.signal,
          });
          if (!isCurrent(run)) return;
          const id = response.data?.inboundEmailId;
          const line = { ...uploadOutcome(file.name, response.data), inboundEmailId: id, retryableStatus: false };
          setResults(current => isLive(run) ? [...current, line] : current);
          if (response.data?.outcome === "ACCEPTED" && id != null) {
            const polled = await pollIntakeStatus(apiClient, id, { signal: run.controller.signal });
            if (!isCurrent(run)) return;
            const result = pollResult(file.name, id, polled);
            replaceResult(index, result, run);
            if (polled.state === "READY") {
              if (!isCurrent(run)) return;
              onOrderReady?.(polled.status);
            }
          } else if (response.data?.outcome === "ACCEPTED") {
            replaceResult(index, { ...line, ok: false, text: `${file.name}: accepted but no intake status id was returned; use Refresh to check orders.` }, run);
          }
        } catch (error) {
          if (!isCurrent(run)) return;
          if (isCancelled(error)) return;
          const failure = errorMessage(error);
          setResults(current => isLive(run) ? [...current, {
            name: file.name, ok: false, retryableStatus: false,
            text: `${file.name}: ${failure.code ? failure.code + ": " : ""}${failure.message}`,
          }] : current);
        }
      }
      if (isCurrent(run)) onUploaded?.();
    } finally {
      finishRun(run);
    }
  }

  async function retryStatus(index, inboundEmailId) {
    if (inboundEmailId == null) return;
    const run = beginRun(false);
    setResults(current => isLive(run) ? current.map((item, itemIndex) => itemIndex === index ?
      { ...item, retryableStatus: false, text: `${item.name}: checking intake status again…` } : item) : current);
    try {
      const polled = await pollIntakeStatus(apiClient, inboundEmailId, { signal: run.controller.signal });
      if (!isCurrent(run)) return;
      const prior = results[index];
      const result = pollResult(prior?.name || `Email ${inboundEmailId}`, inboundEmailId, polled);
      replaceResult(index, result, run);
      if (polled.state === "READY") {
        if (!isCurrent(run)) return;
        onOrderReady?.(polled.status);
      }
    } catch (error) {
      if (!isCurrent(run) || isCancelled(error)) return;
      const failure = errorMessage(error);
      replaceResult(index, { ...(results[index] || {}), ok: false, retryableStatus: false,
        text: `Intake status retry failed${failure.code ? `, ${failure.code}` : ""}: ${failure.message}` }, run);
    } finally {
      finishRun(run);
    }
  }

  return <section style={panel} aria-label="Sample email upload">
    <label htmlFor="pif-sample-upload" style={{ display: "block", fontWeight: 700, fontSize: 13, marginBottom: 6 }}>
      Upload sample emails (.eml or .msg)
    </label>
    <input id="pif-sample-upload" type="file" multiple accept=".eml,.msg" disabled={busy} onChange={upload} />
    <p style={muted}>Each email goes through the normal sender checks. In dev, the authorized uploader may edit the review draft; dealer ownership remains server-controlled.</p>
    {busy && <p style={muted}>Uploading…</p>}
    {results.length > 0 && <ul style={{ margin: "8px 0 0", paddingLeft: 20, fontSize: 13 }}>
      {results.map((result, index) => <li key={`${result.name}-${index}`} style={{ color: result.ok ? "#2e7d32" : "#8a1f1f" }}>
        {result.text}{result.retryableStatus && <button type="button" disabled={busy} style={{ marginLeft: 8 }} onClick={() => retryStatus(index, result.inboundEmailId)}>Retry status</button>}
      </li>)}
    </ul>}
  </section>;
}
