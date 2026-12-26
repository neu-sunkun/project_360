import React, { useEffect, useMemo, useRef, useState } from "react";
import { formatDate as formatCalendarDate, formatDateTime as formatDate } from "./utils/dateTime";
import EamScanning from "./EamScanning";
import { eamStyles } from "./eamStyles";

// The entry renders this inside the MFE root. It is scoped and removed on
// unmount, so visiting Master Search cannot restyle other modules' rows.
export const masterSearchStyles = `
    ${eamStyles}
    .mfe-mastersearch tr[role='link']:hover{background:#dff2ed!important;box-shadow:inset 4px 0 0 #0f766e!important}
    .mfe-mastersearch tr[role='link']:hover td{color:#173f5f!important}
    .mfe-mastersearch tr[role='link']:focus{outline:2px solid #0f766e;outline-offset:-2px;background:#dff2ed}
    @keyframes master-search-export-spin{to{transform:rotate(360deg)}}
    .mfe-mastersearch .master-search-export-spinner{display:inline-block;width:13px;height:13px;border:2px solid rgba(255,255,255,.4);border-top-color:#fff;border-radius:50%;animation:master-search-export-spin .75s linear infinite}
    @keyframes master-search-progress-slide{from{transform:translateX(-100%)}to{transform:translateX(400%)}}
    .mfe-mastersearch .master-search-progress-indeterminate{width:25%;height:100%;border-radius:999px;background:var(--wb-teal,#0f766e);animation:master-search-progress-slide 1.6s ease-in-out infinite}
    @media(prefers-reduced-motion:reduce){.mfe-mastersearch .master-search-export-spinner,.mfe-mastersearch .master-search-progress-indeterminate{animation:none}}
  `;

const defaultColumns = ["clientName", "idNumber", "accountName", "accountNumber", "accountStatus", "accountCategory"];
const activeExportStorageKey = "master-search-active-export";
const tabKeys = ["search", "favourites", "history"];
const button = { border: "1px solid #c8d3df", background: "#fff", borderRadius: 6, padding: "7px 10px", cursor: "pointer", color: "var(--wb-navy, #1a3a5c)" };
const primary = { ...button, background: "var(--wb-navy, #1a3a5c)", color: "#fff" };

export default function MasterSearch({ apiClient, navigate = () => {}, pathname = "/clients/master-search" }) {
  const [workspaceTab, setWorkspaceTab] = useState("master");
  const [columns, setColumns] = useState([]);
  const [criteria, setCriteria] = useState([{ column: "accountNumber", matchType: "PATTERN", value: "" }]);
  const [resultColumns, setResultColumns] = useState(defaultColumns);
  const [results, setResults] = useState(null);
  const [lastSearchDefinition, setLastSearchDefinition] = useState(null);
  const [exportJob, setExportJob] = useState(null);
  const [exportBusy, setExportBusy] = useState(false);
  const [showExportProgressForResults, setShowExportProgressForResults] = useState(false);
  const [cancelBusy, setCancelBusy] = useState(false);
  const [downloadBusy, setDownloadBusy] = useState(false);
  const [exportError, setExportError] = useState("");
  const [linkedExportJob, setLinkedExportJob] = useState(null);
  const [linkedExportError, setLinkedExportError] = useState("");
  const linkedExportId = /^\/clients\/master-search\/exports\/([0-9a-f-]{36})\/?$/i.exec(pathname)?.[1] || null;
  const activeExportId = useRef(null);
  const downloadStarted = useRef(null);
  const [error, setError] = useState("");
  const [sortColumn, setSortColumn] = useState("clientName");
  const [loading, setLoading] = useState(false);
  const [source, setSource] = useState(null);
  const [activeTab, setActiveTab] = useState("search");
  const [favourites, setFavourites] = useState([]);
  const [confirmFavouriteId, setConfirmFavouriteId] = useState(null);
  const [deletingFavouriteId, setDeletingFavouriteId] = useState(null);
  const [favouriteDeleteError, setFavouriteDeleteError] = useState("");
  const [history, setHistory] = useState([]);
  const [confirmClearHistory, setConfirmClearHistory] = useState(false);
  const [clearHistoryBusy, setClearHistoryBusy] = useState(false);
  const [clearHistoryError, setClearHistoryError] = useState("");
  const clearHistoryTrigger = useRef(null);
  const historyRevision = useRef(0);
  const [favouriteName, setFavouriteName] = useState("");
  const [libraryLoading, setLibraryLoading] = useState(true);
  const [libraryError, setLibraryError] = useState("");
  const [notice, setNotice] = useState("");

  useEffect(() => { if (linkedExportId) setWorkspaceTab("master"); }, [linkedExportId]);

  useEffect(() => {
    Promise.all([
      apiClient.get("/master-search/columns"),
      apiClient.get("/master-search/source-status"),
    ]).then(([catalogue, status]) => {
      setColumns(catalogue.data);
      setSource(status.data);
    }).catch(() => {
      setError("Search catalogue could not be loaded.");
      setSource({ enabled: true, connected: false });
    });
  }, [apiClient]);

  useEffect(() => {
    if (activeTab !== "history") {
      setConfirmClearHistory(false);
      setClearHistoryError("");
    }
    if (activeTab !== "favourites") {
      setConfirmFavouriteId(null);
      setFavouriteDeleteError("");
    }
  }, [activeTab]);

  useEffect(() => {
    Promise.all([
      apiClient.get("/master-search/favourites"),
      apiClient.get("/master-search/history"),
    ]).then(([saved, recent]) => {
      setFavourites(saved.data);
      setHistory(recent.data);
      setLibraryError("");
    }).catch(() => setLibraryError("Saved searches could not be loaded. Check the search storage service."))
      .finally(() => setLibraryLoading(false));
  }, [apiClient]);

  useEffect(() => {
    if (!linkedExportId) {
      setLinkedExportJob(null);
      setLinkedExportError("");
      return;
    }
    let active = true;
    setLinkedExportJob(null);
    setLinkedExportError("");
    apiClient.get(`/exports/${encodeURIComponent(linkedExportId)}`).then(response => {
      if (!active) return;
      if (response.data.reportType !== "master-search") {
        setLinkedExportError("This link is not a Master Search export.");
      } else {
        setLinkedExportJob(response.data);
      }
    }).catch(requestError => {
      if (active) setLinkedExportError(requestError.response?.status === 404
        ? "This export is unavailable or has expired. New completed CSV files are kept for one hour."
        : "Could not load this export. Please try again later.");
    });
    return () => { active = false; };
  }, [apiClient, linkedExportId]);

  useEffect(() => {
    let active = true;
    const jobId = readActiveExportId();
    if (jobId) {
      activeExportId.current = jobId;
      apiClient.get(`/exports/${encodeURIComponent(jobId)}`).then(response => {
        if (active && response.data.reportType === "master-search") setExportJob(response.data);
      }).catch(() => {
        if (active) {
          activeExportId.current = null;
          forgetActiveExportId();
        }
      });
    }
    return () => { active = false; };
  }, [apiClient]);

  useEffect(() => {
    if (!exportJob || !["queued", "running"].includes(exportJob.status)) return;
    let active = true;
    let inFlight = false;
    const timer = setInterval(async () => {
      if (inFlight) return;
      inFlight = true;
      try {
        const response = await apiClient.get(`/exports/${encodeURIComponent(exportJob.id)}`);
        if (active && activeExportId.current === exportJob.id) {
          setExportJob(response.data);
          setExportError("");
        }
      } catch (requestError) {
        if (active) setExportError(requestError.response?.data?.error || "Could not check export status. Retrying…");
      } finally {
        inFlight = false;
      }
    }, 3000);
    return () => { active = false; clearInterval(timer); };
  }, [apiClient, exportJob?.id, exportJob?.status]);

  useEffect(() => {
    if (!exportJob || exportJob.id !== activeExportId.current) return;
    if (exportJob.status === "failed") {
      activeExportId.current = null;
      forgetActiveExportId();
      setExportError(exportJob.error || "CSV generation failed. Please try again.");
    } else if (exportJob.status === "completed" && downloadStarted.current !== exportJob.id && exportJob.id !== linkedExportId) {
      downloadStarted.current = exportJob.id;
      downloadExport(exportJob);
    }
  }, [exportJob, linkedExportId]);

  const labels = useMemo(() => Object.fromEntries(columns.map(column => [column.key, column.label])), [columns]);
  // Keep result columns in catalogue order rather than click order.
  const orderedResultColumns = useMemo(
    () => columns.filter(column => resultColumns.includes(column.key)).map(column => column.key),
    [columns, resultColumns]
  );
  const update = (index, key, value) => setCriteria(current => current.map(
    (item, position) => position === index ? { ...item, [key]: value } : item
  ));
  const toggle = key => setResultColumns(current => current.includes(key)
    ? current.filter(value => value !== key)
    : [...current, key].slice(0, 20));

  const currentDefinition = () => ({
    criteria: criteria.map(item => ({ ...item, value: item.value.trim() })),
    combinator: "AND",
    resultColumns: orderedResultColumns,
    sortColumn,
    sortDirection: "asc",
  });

  const clearResults = () => {
    setResults(null);
    setLastSearchDefinition(null);
    setShowExportProgressForResults(false);
  };

  const applyDefinition = definition => {
    setCriteria(definition.criteria.map(item => ({ ...item })));
    setResultColumns([...definition.resultColumns]);
    setSortColumn(definition.sortColumn);
    clearResults();
    setError("");
    setNotice("Search loaded. Review it, then run or save it as a favourite.");
    setActiveTab("search");
  };

  const runSearch = async definition => {
    if (loading) return;
    if (definition.criteria.some(item => !item.value)) return setError("Enter a value for each search criterion.");
    if (!definition.resultColumns.length) return setError("Select at least one returned column.");
    setLoading(true);
    setError("");
    setNotice("");
    clearResults();
    setActiveTab("search");
    try {
      const result = await apiClient.post("/master-search", { ...definition, page: 0, size: 50 });
      setResults(result.data);
      setLastSearchDefinition(definition);
      if (!result.data.historySaved) {
        setNotice("Results loaded, but this search could not be added to your history.");
      } else {
        const revision = historyRevision.current;
        apiClient.get("/master-search/history").then(recent => {
          if (historyRevision.current === revision) setHistory(recent.data);
        }).catch(() => {});
      }
    } catch (requestError) {
      setError(requestError.response?.data?.error || "Search failed.");
    } finally {
      setLoading(false);
    }
  };

  const search = () => runSearch(currentDefinition());

  const startExport = async () => {
    if (!lastSearchDefinition || exportBusy || downloadBusy || ["queued", "running"].includes(exportJob?.status)) return;
    setShowExportProgressForResults(true);
    setExportBusy(true);
    setExportError("");
    try {
      const response = await apiClient.post("/exports", {
        reportType: "master-search",
        parameters: lastSearchDefinition,
      });
      activeExportId.current = response.data.id;
      downloadStarted.current = null;
      rememberActiveExportId(response.data.id);
      setExportJob(response.data);
    } catch (requestError) {
      setExportError(requestError.response?.data?.error || "Could not start the export.");
    } finally {
      setExportBusy(false);
    }
  };

  const cancelExport = async () => {
    if (!exportJob || !["queued", "running"].includes(exportJob.status) || cancelBusy) return;
    setCancelBusy(true);
    setExportError("");
    try {
      const response = await apiClient.post(`/exports/${encodeURIComponent(exportJob.id)}/cancel`);
      activeExportId.current = null;
      forgetActiveExportId();
      setExportJob(response.data);
    } catch (requestError) {
      setExportError(requestError.response?.data?.error || "Could not cancel the export. Please try again.");
    } finally {
      setCancelBusy(false);
    }
  };

  const downloadExport = async job => {
    if (!job || job.status !== "completed") return;
    setDownloadBusy(true);
    setExportError("");
    try {
      const response = await apiClient.get(`/exports/${encodeURIComponent(job.id)}/download`, { responseType: "blob" });
      const url = URL.createObjectURL(response.data);
      const link = document.createElement("a");
      link.href = url;
      link.download = `master-search-${job.id}.csv`;
      document.body.appendChild(link);
      link.click();
      link.remove();
      setTimeout(() => URL.revokeObjectURL(url), 60000);
      activeExportId.current = null;
      forgetActiveExportId();
    } catch {
      setExportError("Could not download the CSV. Please try again.");
    } finally {
      setDownloadBusy(false);
    }
  };

  const exportRunning = exportBusy || downloadBusy || ["queued", "running"].includes(exportJob?.status);
  const retryDownload = exportJob?.status === "completed" && Boolean(exportError);
  const previousExportRunning = !showExportProgressForResults && exportRunning;
  const showBackgroundExport = !showExportProgressForResults && (exportRunning || retryDownload);
  const exportButton = (
    <button type="button" style={{ ...primary, display: "inline-flex", alignItems: "center", justifyContent: "center", gap: 8, opacity: exportRunning ? .75 : 1, cursor: exportRunning ? "wait" : "pointer" }}
      onClick={() => retryDownload ? downloadExport(exportJob) : startExport()}
      disabled={exportRunning || (!retryDownload && (!lastSearchDefinition || !results?.items.length))}
      aria-busy={exportRunning}>
      {exportRunning && <span className="master-search-export-spinner" aria-hidden="true"/>}
      {downloadBusy ? previousExportRunning ? "Downloading previous CSV…" : "Downloading CSV…"
        : exportBusy ? previousExportRunning ? "Starting previous export…" : "Starting export…"
          : exportJob?.status === "queued" ? previousExportRunning ? "Previous CSV queued…" : "CSV queued…"
            : exportJob?.status === "running" ? previousExportRunning ? "Generating previous CSV…" : "Generating CSV…"
              : retryDownload ? showExportProgressForResults ? "Retry CSV download" : "Retry previous CSV download"
                : "Export all matches (CSV)"}
    </button>
  );
  const cancelButton = ["queued", "running"].includes(exportJob?.status) && (
    <button type="button" style={{ ...button, display: "inline-flex", alignItems: "center", gap: 8, color: "var(--wb-red, #b91c1c)", borderColor: "#e8bbb7", opacity: cancelBusy ? .7 : 1, cursor: cancelBusy ? "wait" : "pointer" }}
      onClick={cancelExport} disabled={cancelBusy} aria-busy={cancelBusy}>
      {cancelBusy && <span className="master-search-export-spinner" aria-hidden="true" style={{ borderColor: "#e8bbb7", borderTopColor: "var(--wb-red, #b91c1c)" }}/>}
      {cancelBusy ? "Cancelling…" : "Cancel export"}
    </button>
  );

  const saveFavourite = async () => {
    const name = favouriteName.trim();
    const definition = currentDefinition();
    if (!name) return setError("Give this favourite a name before saving it.");
    if (definition.criteria.some(item => !item.value)) return setError("Enter a value for each search criterion before saving.");
    if (!definition.resultColumns.length) return setError("Select at least one returned column before saving.");
    setError("");
    setNotice("");
    try {
      const saved = await apiClient.post("/master-search/favourites", { name, definition });
      setFavourites(current => [...current, saved.data].sort((a, b) => a.name.localeCompare(b.name)));
      setFavouriteName("");
      setNotice(`Saved “${saved.data.name}” to your favourites.`);
    } catch (requestError) {
      setError(requestError.response?.data?.error || "Could not save this favourite.");
    }
  };

  const deleteFavourite = async favourite => {
    if (confirmFavouriteId !== favourite.id || deletingFavouriteId) return;
    setDeletingFavouriteId(favourite.id);
    setFavouriteDeleteError("");
    try {
      await apiClient.delete(`/master-search/favourites/${encodeURIComponent(favourite.id)}`);
      setFavourites(current => current.filter(item => item.id !== favourite.id));
      setConfirmFavouriteId(null);
      setNotice(`Removed “${favourite.name}” from your favourites.`);
    } catch (requestError) {
      setFavouriteDeleteError(requestError.response?.data?.error || "Could not remove this favourite. Please try again.");
    } finally {
      setDeletingFavouriteId(null);
    }
  };

  const clearHistory = async () => {
    if (!confirmClearHistory || clearHistoryBusy || !history.length) return;
    setClearHistoryBusy(true);
    setClearHistoryError("");
    try {
      await apiClient.delete("/master-search/history");
      historyRevision.current += 1;
      setHistory([]);
      setConfirmClearHistory(false);
      setNotice("Recent search history cleared.");
      document.getElementById("master-search-tab-history")?.focus();
    } catch (requestError) {
      setClearHistoryError(requestError.response?.data?.error || "Could not clear recent searches. Please try again.");
    } finally {
      setClearHistoryBusy(false);
    }
  };

  const runSaved = definition => {
    setCriteria(definition.criteria.map(item => ({ ...item })));
    setResultColumns([...definition.resultColumns]);
    setSortColumn(definition.sortColumn);
    runSearch(definition);
  };

  return (
    <section>
      <div style={{ display: "flex", justifyContent: "space-between", gap: 14, flexWrap: "wrap", marginBottom: 18 }}>
        <div>
          <p style={{ margin: 0, color: "var(--wb-teal, #0f766e)", fontSize: 12, fontWeight: 700, textTransform: "uppercase" }}>Clients</p>
          <h2 style={{ color: "var(--wb-navy, #1a3a5c)", margin: "5px 0" }}>Master Search</h2>
          <p style={{ color: "#607080", margin: 0 }}>Create precise account and client searches. Click a result row to open Client 360.</p>
        </div>
        <SourceState source={source}/>
      </div>

      <div role="tablist" aria-label="Search tools" className="ms-tools">
        {[["master", "Master Search"], ["eam", "EAM Scanning"]].map(([key, label], index) => <button key={key}
          type="button" role="tab" id={`ms-tool-tab-${key}`} aria-selected={workspaceTab === key}
          aria-controls={`ms-tool-panel-${key}`} tabIndex={workspaceTab === key ? 0 : -1}
          onClick={() => setWorkspaceTab(key)} onKeyDown={event => {
            const next = ["ArrowLeft", "ArrowRight"].includes(event.key) ? 1 - index
              : event.key === "Home" ? 0 : event.key === "End" ? 1 : -1;
            if (next >= 0) {
              event.preventDefault();
              const target = ["master", "eam"][next];
              setWorkspaceTab(target);
              document.getElementById(`ms-tool-tab-${target}`)?.focus();
            }
          }}>{label}</button>)}
      </div>
      <div role="tabpanel" id="ms-tool-panel-eam" aria-labelledby="ms-tool-tab-eam" hidden={workspaceTab !== "eam"}>
        <EamScanning apiClient={apiClient} navigate={navigate} active={workspaceTab === "eam"}/>
      </div>
      <div role="tabpanel" id="ms-tool-panel-master" aria-labelledby="ms-tool-tab-master" hidden={workspaceTab !== "master"}>
      {linkedExportId && <div role="status" style={{ ...card, marginBottom: 16, background: "#f0f8f7", borderColor: "#b8dcd5" }}>
        <div style={{ display: "flex", justifyContent: "space-between", alignItems: "center", gap: 12, flexWrap: "wrap" }}>
          <div>
            <h3 style={{ margin: "0 0 5px", color: "var(--wb-navy, #1a3a5c)" }}>Master Search CSV export</h3>
            {linkedExportError ? <p style={{ margin: 0, color: "#a32b34" }}>{linkedExportError}</p>
              : linkedExportJob ? <p style={{ margin: 0, fontSize: 13, color: "#536b80" }}>
                {linkedExportJob.status === "completed"
                  ? `${Number(linkedExportJob.rowCount || 0).toLocaleString()} rows ready to download. Available until ${formatDate(linkedExportJob.expiresAt)}.`
                  : `Export status: ${linkedExportJob.status}.`}
              </p> : <p style={{ margin: 0, fontSize: 13 }}>Loading export…</p>}
            {linkedExportJob?.id === linkedExportId && exportError && <p role="alert" style={{ margin: "6px 0 0", color: "#a32b34", fontSize: 12 }}>{exportError}</p>}
          </div>
          {linkedExportJob?.status === "completed" && <button type="button" style={primary}
            disabled={downloadBusy} onClick={() => downloadExport(linkedExportJob)}>
            {downloadBusy ? "Downloading…" : "Download CSV"}
          </button>}
        </div>
      </div>}

      <div style={{ border: "1px solid var(--wb-n200, #dbe4ee)", borderRadius: 10, background: "#f7f9fb", overflow: "hidden" }}>
        <div role="tablist" aria-label="Master Search workspace" style={{ display: "flex", gap: 4, padding: "0 18px", borderBottom: "1px solid var(--wb-n200, #dbe4ee)", background: "#fff", overflowX: "auto" }}>
          {[["search", "Search", null], ["favourites", "Favourites", favourites.length], ["history", "History", history.length]].map(([key, title, count]) => (
            <button key={key} type="button" role="tab" id={`master-search-tab-${key}`} aria-selected={activeTab === key} aria-controls={`master-search-panel-${key}`} tabIndex={activeTab === key ? 0 : -1}
              onClick={() => { setActiveTab(key); setError(""); setNotice(""); }}
              onKeyDown={event => {
                const index = tabKeys.indexOf(key);
                const next = event.key === "ArrowRight" ? (index + 1) % tabKeys.length
                  : event.key === "ArrowLeft" ? (index + tabKeys.length - 1) % tabKeys.length
                    : event.key === "Home" ? 0 : event.key === "End" ? tabKeys.length - 1 : -1;
                if (next >= 0) {
                  event.preventDefault();
                  setActiveTab(tabKeys[next]);
                  document.getElementById(`master-search-tab-${tabKeys[next]}`)?.focus();
                }
              }} style={tabStyle(activeTab === key)}>
              {title}{count !== null && <span style={{ marginLeft: 7, fontSize: 11, color: activeTab === key ? "var(--wb-teal, #0f766e)" : "#607080" }}>{count}</span>}
            </button>
          ))}
        </div>

        {activeTab === "search" && (
          <div role="tabpanel" id="master-search-panel-search" aria-labelledby="master-search-tab-search" style={{ padding: 18 }}>
            <div style={card}>
              <h3 style={{ marginTop: 0 }}>Search criteria <Info text="Combine one or more conditions. Every condition must match before a record is returned."/></h3>
              {criteria.map((item, index) => (
                <div key={index} style={{ display: "flex", gap: 8, flexWrap: "wrap", marginBottom: 8 }}>
                  <select title="Choose the field to search" value={item.column} onChange={event => update(index, "column", event.target.value)} style={control}>
                    {columns.map(column => <option key={column.key} value={column.key}>{column.label}</option>)}
                  </select>
                  <select title="Exact requires the complete value. Pattern supports * for many characters and ? for one character." value={item.matchType} onChange={event => update(index, "matchType", event.target.value)} style={control}>
                    <option value="EXACT">Exact match</option>
                    <option value="PATTERN">Pattern match</option>
                  </select>
                  <input title={item.matchType === "PATTERN" ? "Pattern matching is case-insensitive. Use * for many characters and ? for one character." : "Enter the complete field value."} value={item.value} onChange={event => update(index, "value", event.target.value)} placeholder={item.matchType === "PATTERN" ? "Use * for many characters, ? for one" : "Enter the complete value"} style={{ ...control, flex: "1 1 220px" }}/>
                  {criteria.length > 1 && <button title="Remove this criterion" style={button} onClick={() => setCriteria(current => current.filter((_, position) => position !== index))}>Remove</button>}
                </div>
              ))}
              <button title="Add another condition to the search" style={button} onClick={() => setCriteria(current => [...current, { column: columns[0]?.key || "accountNumber", matchType: "EXACT", value: "" }])}>Add criterion</button>
              <p style={hint}><strong>Exact match:</strong> complete value only. <strong>Pattern match:</strong> case-insensitive; <code>*</code> matches any number of characters and <code>?</code> matches one.</p>
            </div>

            <div style={{ ...card, marginTop: 16 }}>
              <details>
                <summary style={{ cursor: "pointer", color: "var(--wb-navy, #1a3a5c)", fontSize: 17, fontWeight: 700 }}>
                  Returned columns <Info text="Account ID is always retained privately to preserve the Client 360 link. It is shown only if selected."/>
                  <span style={{ marginLeft: 10, color: "#607080", fontSize: 12, fontWeight: 400 }}>({resultColumns.length} selected)</span>
                </summary>
                <div style={{ display: "flex", gap: 12, flexWrap: "wrap", maxHeight: 145, overflowY: "auto", marginTop: 14 }}>
                  {columns.map(column => (
                    <label key={column.key} title={`Include ${column.label} in the results`} style={{ fontSize: 13 }}>
                      <input type="checkbox" checked={resultColumns.includes(column.key)} onChange={() => toggle(column.key)}/> {column.label}
                    </label>
                  ))}
                </div>
              </details>
              <div style={{ marginTop: 14, display: "flex", gap: 10, alignItems: "center", flexWrap: "wrap" }}>
                <label title="Controls the result ordering">Sort by <select value={sortColumn} onChange={event => setSortColumn(event.target.value)} style={control}>{columns.map(column => <option key={column.key}>{column.key}</option>)}</select></label>
                <button type="button" style={{ ...primary, display: "inline-flex", alignItems: "center", gap: 8, opacity: loading ? .75 : 1, cursor: loading ? "wait" : "pointer" }}
                  onClick={search} disabled={loading || !columns.length} aria-busy={loading}>
                  {loading && <span className="master-search-export-spinner" aria-hidden="true"/>}
                  {loading ? "Searching…" : "Run search"}
                </button>
                {loading && <span role="status" style={{ color: "#607080", fontSize: 13 }}>Searching the local gold copy for matching accounts…</span>}
              </div>
            </div>

            <div style={{ ...card, marginTop: 16 }}>
              <h3 style={{ margin: "0 0 5px" }}>Save as favourite</h3>
              <p style={{ margin: "0 0 12px", color: "#607080", fontSize: 13 }}>Keep these criteria, returned columns, and sort choice for quick reuse. Only you can see your favourites.</p>
              <div style={{ display: "flex", gap: 10, flexWrap: "wrap" }}>
                <input aria-label="Favourite name" value={favouriteName} maxLength={80} onChange={event => setFavouriteName(event.target.value)} onKeyDown={event => event.key === "Enter" && saveFavourite()} placeholder="Name this search" style={{ ...control, flex: "1 1 250px" }}/>
                <button type="button" style={button} onClick={saveFavourite}>Save favourite</button>
              </div>
            </div>
          </div>
        )}

        {activeTab === "favourites" && (
          <div role="tabpanel" id="master-search-panel-favourites" aria-labelledby="master-search-tab-favourites" style={{ padding: 18 }}>
            <h3 style={{ margin: "0 0 5px" }}>Your favourite searches</h3>
            <p style={{ margin: "0 0 16px", color: "#607080", fontSize: 13 }}>Scroll within the list to browse your favourites. Load a saved setup to adjust it, or run it immediately.</p>
            {libraryLoading ? <p>Loading favourites…</p> : favourites.length ? (
              <div role="region" aria-label="Favourite searches list" tabIndex={0} style={scrollListStyle}>
                <div style={{ display: "grid", gap: 10 }}>
                  {favourites.map(favourite => (
                    <SavedSearch key={favourite.id} title={favourite.name} definition={favourite.definition} labels={labels} meta={`Saved ${formatDate(favourite.createdAt)}`} onLoad={() => applyDefinition(favourite.definition)} onRun={() => runSaved(favourite.definition)}
                      onDelete={() => { setFavouriteDeleteError(""); setConfirmFavouriteId(current => current === favourite.id ? null : favourite.id); }}
                      onConfirmDelete={() => deleteFavourite(favourite)}
                      onCancelDelete={() => { setConfirmFavouriteId(null); setFavouriteDeleteError(""); }}
                      confirmingDelete={confirmFavouriteId === favourite.id} deleting={!!deletingFavouriteId}
                      deleteError={confirmFavouriteId === favourite.id ? favouriteDeleteError : ""} confirmationId={`master-search-favourite-confirm-${favourite.id}`} loading={loading}/>
                  ))}
                </div>
              </div>
            ) : <EmptyState text="No favourites yet. Set up a search in the Search tab and save it here."/>}
          </div>
        )}

        {activeTab === "history" && (
          <div role="tabpanel" id="master-search-panel-history" aria-labelledby="master-search-tab-history" style={{ padding: 18 }}>
            <div style={{ display: "flex", alignItems: "center", justifyContent: "space-between", gap: 12, flexWrap: "wrap", marginBottom: 5 }}>
              <h3 style={{ margin: 0 }}>Recent searches</h3>
              {!!history.length && <button ref={clearHistoryTrigger} type="button" style={{ ...button, color: "var(--wb-red, #b91c1c)", borderColor: "#e8bbb7" }}
                onClick={() => { setClearHistoryError(""); setConfirmClearHistory(current => !current); }}
                disabled={clearHistoryBusy || loading}
                aria-expanded={confirmClearHistory} aria-controls="master-search-clear-history-confirmation">
                Clear history
              </button>}
            </div>
            <p style={{ margin: "0 0 16px", color: "#607080", fontSize: 13 }}>Your last 50 successful searches. Scroll within the list to browse older entries; load one to change it or run it again.</p>
            {confirmClearHistory && (
              <div id="master-search-clear-history-confirmation" role="group" aria-labelledby="master-search-clear-history-title" aria-describedby="master-search-clear-history-description"
                onKeyDown={event => {
                  if (event.key === "Escape" && !clearHistoryBusy) {
                    event.preventDefault();
                    setConfirmClearHistory(false);
                    setClearHistoryError("");
                    clearHistoryTrigger.current?.focus();
                  }
                }}
                style={{ border: "1px solid #e8bbb7", borderLeft: "4px solid var(--wb-red, #b91c1c)", borderRadius: 8, background: "#fff8f7", padding: "14px 16px", marginBottom: 16, display: "flex", alignItems: "center", justifyContent: "space-between", gap: 16, flexWrap: "wrap" }}>
                <div style={{ flex: "1 1 280px" }}>
                  <strong id="master-search-clear-history-title" style={{ color: "var(--wb-navy, #1a3a5c)" }}>Clear recent searches?</strong>
                  <p id="master-search-clear-history-description" style={{ margin: "5px 0 0", color: "#4d6170", fontSize: 13 }}>This removes all {history.length} searches in your history and cannot be undone. Your favourites will not be affected.</p>
                  {clearHistoryError && <p role="alert" style={{ margin: "8px 0 0", color: "var(--wb-red, #b91c1c)", fontSize: 13 }}>{clearHistoryError}</p>}
                </div>
                <div style={{ display: "flex", gap: 8, flexWrap: "wrap" }}>
                  <button type="button" autoFocus style={button} disabled={clearHistoryBusy}
                    onClick={() => { setConfirmClearHistory(false); setClearHistoryError(""); clearHistoryTrigger.current?.focus(); }}>Keep searches</button>
                  <button type="button" style={{ ...primary, background: "var(--wb-red, #b91c1c)", borderColor: "var(--wb-red, #b91c1c)", opacity: clearHistoryBusy ? .7 : 1 }}
                    onClick={clearHistory} disabled={clearHistoryBusy} aria-busy={clearHistoryBusy}>
                    {clearHistoryBusy ? "Clearing…" : "Yes, clear history"}
                  </button>
                </div>
              </div>
            )}
            {libraryLoading ? <p>Loading history…</p> : history.length ? (
              <div role="region" aria-label="Recent searches list" tabIndex={0} style={scrollListStyle}>
                <div style={{ display: "grid", gap: 10 }}>
                  {history.map(entry => (
                    <SavedSearch key={entry.id} title={formatDate(entry.searchedAt)} definition={entry.definition} labels={labels} meta={`${entry.resultCount} rows returned`} onLoad={() => applyDefinition(entry.definition)} onRun={() => runSaved(entry.definition)} loading={loading}/>
                  ))}
                </div>
              </div>
            ) : <EmptyState text="No searches yet. Run a search to see it here."/>}
          </div>
        )}
      </div>

      <div aria-live="polite">
        {error && <p style={{ color: "var(--wb-red, #b91c1c)" }}>{error}</p>}
        {libraryError && <p style={{ color: "var(--wb-red, #b91c1c)" }}>{libraryError}</p>}
        {notice && <p style={{ color: "var(--wb-teal, #0f766e)" }}>{notice}</p>}
        {showBackgroundExport && (
          <div style={{ ...card, marginTop: 12, display: "flex", alignItems: "center", justifyContent: "space-between", gap: 12, flexWrap: "wrap", color: "#607080", fontSize: 13 }}>
            <span role="status">{retryDownload ? "A previous CSV is ready, but its download failed."
              : downloadBusy ? "A CSV from a previous search is downloading…"
                : "A CSV from a previous search is still being generated. It will download when ready."}</span>
            <div style={{ display: "flex", gap: 8, flexWrap: "wrap" }}>{cancelButton}{retryDownload && exportButton}</div>
          </div>
        )}
      </div>
      {results && (
        <div style={{ ...card, marginTop: 16, overflow: "hidden" }}>
          <div style={{ display: "flex", justifyContent: "space-between", alignItems: "center", gap: 12, flexWrap: "wrap", marginBottom: 10 }}>
            <div>
              <h3 style={{ margin: 0 }}>
                Results <Info text={results.totalCount == null
                  ? "Only the top 50 records are retrieved for this preview. The total match count is currently unavailable."
                  : `Only the top 50 records are retrieved for this preview. This search contains ${results.totalCount.toLocaleString()} matching records in total.`}/>
              </h3>
              <p style={{ margin: "5px 0 2px", color: "var(--wb-navy, #1a3a5c)", fontSize: 13, fontWeight: 600 }}>
                Showing {results.items.length.toLocaleString()} of {results.totalCount == null ? "an unavailable total" : `${results.totalCount.toLocaleString()} matching records`}
              </p>
              <small style={{ color: "#607080" }}>Export all matching rows using the criteria and columns from the last run, not just the displayed page.</small>
            </div>
            <div style={{ display: "flex", gap: 8, alignItems: "center", flexWrap: "wrap" }}>
              {exportButton}
              {showExportProgressForResults && cancelButton}
            </div>
          </div>
          {showExportProgressForResults && (exportBusy || exportJob || exportError) && <ExportProgress job={exportJob} starting={exportBusy} downloading={downloadBusy} error={exportError}/>}
          <div style={{ overflowX: "auto", maxWidth: "100%" }}>
            <table style={{ width: "max-content", minWidth: "100%", borderCollapse: "collapse", fontSize: 13 }}>
              <thead><tr>{results.columns.map(column => <th key={column} style={th}>{labels[column] || column}</th>)}</tr></thead>
              <tbody>
                {results.items.map((row, index) => (
                  <tr key={`${row.__accountId}-${index}`} title="Open Client 360 profile" role="link" tabIndex="0"
                    onClick={() => row.__accountId && navigate(`/clients/360/account/${encodeURIComponent(row.__accountId)}`)}
                    onKeyDown={event => {
                      if (["Enter", " "].includes(event.key)) {
                        event.preventDefault();
                        row.__accountId && navigate(`/clients/360/account/${encodeURIComponent(row.__accountId)}`);
                      }
                    }}
                    style={{ cursor: row.__accountId ? "pointer" : "default" }}>
                    {results.columns.map(column => <td key={column} style={td}>{["accountOpenDate", "idExpiryDate", "dateOfBirth"].includes(column) ? formatCalendarDate(row[column]) : row[column] == null || row[column] === "" ? "—" : String(row[column])}</td>)}
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
          {!results.items.length && <p>No matching accounts were found.</p>}
        </div>
      )}
      </div>
    </section>
  );
}

function ExportProgress({ job, starting, downloading, error }) {
  const processed = Number(job?.processedRows || 0);
  const estimated = job?.estimatedRows == null ? null : Number(job.estimatedRows);
  const completed = job?.status === "completed";
  const cancelled = job?.status === "failed" && job?.error === "Cancelled by user";
  const stopped = job?.status === "failed" || (!job && Boolean(error));
  const percent = completed ? 100 : job?.status === "running" && estimated > 0
    ? Math.min(99, Math.floor(processed / estimated * 100)) : stopped ? 0 : null;
  const elapsed = Date.now() - new Date(job?.progressStartedAt || 0).getTime();
  const canEstimateTime = job?.status === "running" && estimated > processed &&
    processed >= Math.max(5000, estimated * .05) && elapsed >= 15000;
  const secondsRemaining = canEstimateTime ? Math.ceil(elapsed / 1000 * (estimated - processed) / processed) : null;
  const remaining = secondsRemaining == null ? "Estimating time remaining…"
    : secondsRemaining < 60 ? "About a minute remaining"
      : `About ${Math.ceil(secondsRemaining / 60)} minutes remaining`;
  const title = cancelled ? "Export cancelled" : error ? "Export needs attention" : downloading ? "Preparing download"
    : completed ? "CSV ready" : job?.status === "running" ? "Generating CSV"
      : job?.status === "queued" ? "Queued for export" : starting ? "Starting export" : "CSV export";
  const detail = cancelled ? "CSV generation was cancelled. No file was downloaded."
    : error || (stopped ? job?.error || "Export failed. Please try again." : downloading ? "The file is ready; your download is starting…"
    : completed ? `${Number(job.rowCount || 0).toLocaleString()} rows generated. Download started automatically.`
      : job?.status === "running" ? estimated == null
        ? `${processed.toLocaleString()} rows written · total unavailable`
        : `${processed.toLocaleString()} of about ${estimated.toLocaleString()} rows written · ${remaining}`
        : job?.status === "queued" ? "Waiting for the export worker…" : "Submitting your export…");
  const progressColor = error ? "var(--wb-red, #b91c1c)" : "var(--wb-teal, #0f766e)";

  return (
    <div style={{ border: "1px solid var(--wb-n200, #dbe4ee)", borderRadius: 8, background: "#f7f9fb", padding: "11px 14px", marginBottom: 12 }}>
      <div style={{ display: "flex", justifyContent: "space-between", gap: 12, color: "var(--wb-navy, #1a3a5c)", fontSize: 13, fontWeight: 700 }}>
        <span>{title}</span><span>{stopped ? "Stopped" : percent == null ? "Working…" : `${percent}%`}</span>
      </div>
      <div role="progressbar" aria-label="CSV export progress" aria-valuemin={percent == null ? undefined : 0}
        aria-valuemax={percent == null ? undefined : 100} aria-valuenow={percent == null ? undefined : percent}
        aria-valuetext={detail}
        style={{ height: 7, background: "var(--wb-n200, #dbe4ee)", borderRadius: 999, overflow: "hidden", marginTop: 9 }}>
        {percent == null
          ? <div className="master-search-progress-indeterminate" style={{ background: progressColor }}/>
          : <div style={{ width: `${percent}%`, height: "100%", borderRadius: 999, background: progressColor, transition: "width .35s ease" }}/>
        }
      </div>
      <p role={error ? "alert" : "status"} style={{ margin: "8px 0 0", color: error ? progressColor : "#607080", fontSize: 12 }}>{detail}</p>
    </div>
  );
}

function readActiveExportId() {
  try { return window.sessionStorage.getItem(activeExportStorageKey); } catch { return null; }
}

function rememberActiveExportId(jobId) {
  try { window.sessionStorage.setItem(activeExportStorageKey, jobId); } catch { /* Polling still works until navigation. */ }
}

function forgetActiveExportId() {
  try { window.sessionStorage.removeItem(activeExportStorageKey); } catch { /* Storage may be disabled. */ }
}

function Info({ text }) {
  return <span title={text} aria-label={text} tabIndex={0} style={{ display: "inline-grid", placeItems: "center", width: 16, height: 16, marginLeft: 5, borderRadius: "50%", background: "var(--wb-n200, #dbe4ee)", color: "var(--wb-navy, #1a3a5c)", fontSize: 11, cursor: "help" }}>i</span>;
}

function SourceState({ source }) {
  const state = source?.connected
    ? ["#17734a", "#f2fbf6", "#b9dfd4", `PostgreSQL connected · ${source.database || "database ready"}`]
    : source?.enabled
      ? ["#b42318", "#fff5f4", "#f0d0cd", "PostgreSQL configured · connection unavailable"]
      : ["#607080", "#f6f7f8", "#dbe4ee", source ? "PostgreSQL configuration missing" : "Checking PostgreSQL connection…"];
  return <div title="Live status of the Master Search data source" style={{ display: "inline-flex", alignItems: "center", alignSelf: "flex-start", gap: 8, height: 32, boxSizing: "border-box", border: `1px solid ${state[2]}`, borderRadius: 999, padding: "0 11px", background: state[1], color: state[0], fontSize: 11, fontWeight: 650, whiteSpace: "nowrap" }}><span style={{ width: 8, height: 8, borderRadius: "50%", background: state[0] }}/>{state[3]}</div>;
}

function SavedSearch({ title, definition, labels, meta, onLoad, onRun, onDelete, onConfirmDelete, onCancelDelete, confirmingDelete, deleting, deleteError, confirmationId, loading }) {
  const removeTrigger = useRef(null);
  return (
    <div style={card}>
      <div style={{ display: "flex", justifyContent: "space-between", alignItems: "center", gap: 14, flexWrap: "wrap" }}>
        <div style={{ minWidth: 0, flex: "1 1 320px" }}>
          <strong style={{ color: "var(--wb-navy, #1a3a5c)" }}>{title}</strong>
          <p style={{ margin: "5px 0", color: "#4d6170", fontSize: 13, overflowWrap: "anywhere" }}>
            {definition.criteria.map(item => `${labels[item.column] || item.column} ${item.matchType === "EXACT" ? "is" : "matches"} ${item.value}`).join(` ${definition.combinator || "AND"} `)}
          </p>
          <small style={{ color: "#607080" }}>{meta} · {definition.resultColumns.length} returned columns · sorted by {labels[definition.sortColumn] || definition.sortColumn}</small>
        </div>
        <div style={{ display: "flex", gap: 8, alignItems: "center" }}>
          <button type="button" style={button} onClick={onLoad}>Load</button>
          <button type="button" style={primary} onClick={onRun} disabled={loading}>Run</button>
          {onDelete && <button ref={removeTrigger} type="button" title="Remove favourite" aria-label={`Remove ${title} from favourites`} aria-expanded={!!confirmingDelete} aria-controls={confirmationId}
            style={{ ...button, color: "var(--wb-red, #b91c1c)" }} onClick={onDelete} disabled={deleting}>Remove</button>}
        </div>
      </div>
      {confirmingDelete && (
        <div id={confirmationId} role="group" aria-label={`Confirm removal of ${title}`}
          onKeyDown={event => {
            if (event.key === "Escape" && !deleting) {
              event.preventDefault();
              onCancelDelete();
              removeTrigger.current?.focus();
            }
          }}
          style={{ border: "1px solid #e8bbb7", borderLeft: "4px solid var(--wb-red, #b91c1c)", borderRadius: 8, background: "#fff8f7", padding: "14px 16px", marginTop: 14, display: "flex", alignItems: "center", justifyContent: "space-between", gap: 16, flexWrap: "wrap" }}>
          <div style={{ flex: "1 1 280px" }}>
            <strong style={{ color: "var(--wb-navy, #1a3a5c)" }}>Remove “{title}”?</strong>
            <p style={{ margin: "5px 0 0", color: "#4d6170", fontSize: 13 }}>Only this favourite will be removed. Your other favourites and recent searches will stay.</p>
            {deleteError && <p role="alert" style={{ margin: "8px 0 0", color: "var(--wb-red, #b91c1c)", fontSize: 13 }}>{deleteError}</p>}
          </div>
          <div style={{ display: "flex", gap: 8, flexWrap: "wrap" }}>
            <button type="button" autoFocus style={button} disabled={deleting} onClick={() => { onCancelDelete(); removeTrigger.current?.focus(); }}>Keep favourite</button>
            <button type="button" style={{ ...primary, background: "var(--wb-red, #b91c1c)", borderColor: "var(--wb-red, #b91c1c)", opacity: deleting ? .7 : 1 }}
              onClick={onConfirmDelete} disabled={deleting} aria-busy={deleting}>{deleting ? "Removing…" : "Yes, remove favourite"}</button>
          </div>
        </div>
      )}
    </div>
  );
}

function EmptyState({ text }) {
  return <div style={{ border: "1px dashed var(--wb-n300, #c8d3df)", borderRadius: 8, background: "#fff", padding: "26px 18px", textAlign: "center", color: "#607080", fontSize: 13 }}>{text}</div>;
}

function tabStyle(active) {
  return {
    border: 0,
    borderBottom: active ? "3px solid var(--wb-teal, #0f766e)" : "3px solid transparent",
    background: "transparent",
    color: active ? "var(--wb-navy, #1a3a5c)" : "#607080",
    fontWeight: active ? 700 : 500,
    padding: "15px 12px 12px",
    cursor: "pointer",
    whiteSpace: "nowrap",
  };
}

const card = { border: "1px solid var(--wb-n200, #dbe4ee)", borderRadius: 10, padding: 18, background: "#fff" };
const scrollListStyle = { maxHeight: "min(60vh, 560px)", overflowY: "auto", overscrollBehaviorY: "contain", paddingRight: 8 };
const control = { padding: 8, border: "1px solid #c8d3df", borderRadius: 6 };
const hint = { margin: "14px 0 0", padding: "10px 12px", borderLeft: "3px solid var(--wb-teal, #0f766e)", background: "#f3f8f8", color: "#4d6170", fontSize: 12, lineHeight: 1.55 };
const th = { textAlign: "left", padding: "9px 8px", borderBottom: "1px solid #dbe4ee", color: "#607080" };
const td = { padding: "10px 8px", borderBottom: "1px solid #eef2f6" };
