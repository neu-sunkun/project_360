import { useCallback, useEffect, useMemo, useRef, useState } from "react";

const PAGE_SIZE_OPTIONS = [10, 25, 50, 100];

const card = { background: "#fff", border: "1px solid #d9e0e8", borderRadius: 8, padding: 16 };
const label = { display: "block", fontSize: 11, fontWeight: 700, textTransform: "uppercase", color: "var(--wb-navy, #1a3a5c)", marginBottom: 4 };
const input = { width: "100%", border: "1px solid #c8d3df", borderRadius: 6, padding: "6px 8px", fontSize: 13, boxSizing: "border-box" };
const button = { border: "1px solid #c8d3df", background: "#fff", borderRadius: 6, padding: "7px 12px", cursor: "pointer", color: "var(--wb-navy, #1a3a5c)", fontSize: 13 };
const primary = { ...button, background: "var(--wb-navy, #1a3a5c)", color: "#fff", borderColor: "var(--wb-navy, #1a3a5c)" };

/** Builds the flat filter.<key>[_suffix]=value query params the service expects. */
export function buildFilterParams(columns, filters) {
  const params = {};
  for (const column of columns) {
    if (!column.filterable) continue;
    if (column.type === "number") {
      if (filters[`${column.key}_min`]) params[`filter.${column.key}_min`] = filters[`${column.key}_min`];
      if (filters[`${column.key}_max`]) params[`filter.${column.key}_max`] = filters[`${column.key}_max`];
    } else if (column.type === "date") {
      if (filters[`${column.key}_from`]) params[`filter.${column.key}_from`] = filters[`${column.key}_from`];
      if (filters[`${column.key}_to`]) params[`filter.${column.key}_to`] = filters[`${column.key}_to`];
    } else if (filters[column.key]) {
      params[`filter.${column.key}`] = filters[column.key];
    }
  }
  return params;
}

function FilterField({ column, value, onChange }) {
  if (column.type === "enum") {
    return (
      <select multiple style={{ ...input, height: 72 }} value={value ? value.split(",") : []}
        onChange={(e) => onChange(Array.from(e.target.selectedOptions, (o) => o.value).join(","))}>
        {column.options.map((opt) => <option key={opt} value={opt}>{opt}</option>)}
      </select>
    );
  }
  if (column.type === "number") {
    return (
      <div style={{ display: "flex", gap: 6 }}>
        <input style={input} type="number" placeholder="Min" value={value?.min || ""} onChange={(e) => onChange({ ...value, min: e.target.value })} />
        <input style={input} type="number" placeholder="Max" value={value?.max || ""} onChange={(e) => onChange({ ...value, max: e.target.value })} />
      </div>
    );
  }
  if (column.type === "date") {
    return (
      <div style={{ display: "flex", gap: 6 }}>
        <input style={input} type="date" value={value?.from || ""} onChange={(e) => onChange({ ...value, from: e.target.value })} />
        <input style={input} type="date" value={value?.to || ""} onChange={(e) => onChange({ ...value, to: e.target.value })} />
      </div>
    );
  }
  return <input style={input} type="text" placeholder={`Search ${column.label.toLowerCase()}…`} value={value || ""} onChange={(e) => onChange(e.target.value)} />;
}

export default function ReportingModule({ apiClient, roles = [] }) {
  const [reports, setReports] = useState([]);
  const [reportKey, setReportKey] = useState(null);
  const [meta, setMeta] = useState(null); // { columns, defaultSort }
  const [fieldValues, setFieldValues] = useState({}); // raw per-field UI state (min/max, from/to, text, enum csv)
  const [sort, setSort] = useState(null);
  const [page, setPage] = useState(1);
  const [pageSize, setPageSize] = useState(25);
  const [rows, setRows] = useState([]);
  const [total, setTotal] = useState(0);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState(null);
  const [exportBusy, setExportBusy] = useState(false);
  const requestSeq = useRef(0);

  // Catalogue, once.
  useEffect(() => {
    apiClient.get("/reporting/reports")
      .then((res) => {
        setReports(res.data.reports);
        if (res.data.reports.length) setReportKey(res.data.reports[0].key);
      })
      .catch(() => setError("Could not load the report catalogue."));
  }, [apiClient]);

  // Selected report's column metadata; reset filters/sort/page for the new report.
  useEffect(() => {
    if (!reportKey) return;
    setMeta(null);
    apiClient.get(`/reporting/reports/${encodeURIComponent(reportKey)}`)
      .then((res) => {
        setMeta(res.data);
        setSort(res.data.defaultSort || null);
        setFieldValues({});
        setPage(1);
      })
      .catch(() => setError("Could not load that report's definition."));
  }, [apiClient, reportKey]);

  const filterParams = useMemo(() => {
    if (!meta) return {};
    const flat = {};
    for (const [key, value] of Object.entries(fieldValues)) {
      if (value && typeof value === "object") {
        if (value.min !== undefined) { flat[`${key}_min`] = value.min; flat[`${key}_max`] = value.max; }
        else { flat[`${key}_from`] = value.from; flat[`${key}_to`] = value.to; }
      } else {
        flat[key] = value;
      }
    }
    return buildFilterParams(meta.columns, flat);
  }, [meta, fieldValues]);

  // Data page: report + filters + sort + page/pageSize.
  useEffect(() => {
    if (!reportKey || !meta) return;
    const seq = ++requestSeq.current;
    setLoading(true);
    setError(null);
    const params = { ...filterParams, page, pageSize, ...(sort ? { sortBy: sort.field, sortDir: sort.dir } : {}) };
    apiClient.get(`/reporting/reports/${encodeURIComponent(reportKey)}/data`, { params })
      .then((res) => {
        if (seq !== requestSeq.current) return; // a newer request has already superseded this one
        setRows(res.data.rows);
        setTotal(res.data.total);
      })
      .catch(() => { if (seq === requestSeq.current) setError("Could not load report data."); })
      .finally(() => { if (seq === requestSeq.current) setLoading(false); });
  }, [apiClient, reportKey, filterParams, sort, page, pageSize, meta]);

  const toggleSort = useCallback((column) => {
    if (!column.sortable) return;
    setSort((prev) => (prev?.field === column.key ? { field: column.key, dir: prev.dir === "asc" ? "desc" : "asc" } : { field: column.key, dir: "asc" }));
    setPage(1);
  }, []);

  const setField = useCallback((key, value) => { setFieldValues((prev) => ({ ...prev, [key]: value })); setPage(1); }, []);

  const handleExport = useCallback(async () => {
    if (!reportKey || exportBusy) return;
    setExportBusy(true);
    setError(null);
    try {
      const params = { ...filterParams, ...(sort ? { sortBy: sort.field, sortDir: sort.dir } : {}) };
      const response = await apiClient.get(`/reporting/reports/${encodeURIComponent(reportKey)}/export`, { params, responseType: "blob" });
      const url = URL.createObjectURL(response.data);
      const link = document.createElement("a");
      link.href = url;
      link.download = `${reportKey}-${new Date().toISOString().slice(0, 10)}.csv`;
      document.body.appendChild(link);
      link.click();
      link.remove();
      URL.revokeObjectURL(url);
    } catch {
      setError("Could not export the CSV. Please try again.");
    } finally {
      setExportBusy(false);
    }
  }, [apiClient, reportKey, filterParams, sort, exportBusy]);

  const totalPages = Math.max(1, Math.ceil(total / pageSize));

  return (
    <div style={{ display: "flex", flexDirection: "column", gap: 16 }}>
      <div style={{ display: "flex", alignItems: "center", justifyContent: "space-between", flexWrap: "wrap", gap: 12 }}>
        <div>
          <p style={{ margin: 0, color: "var(--wb-teal, #0f766e)", fontSize: 12, fontWeight: 700, textTransform: "uppercase" }}>Reporting</p>
          <select style={{ ...input, width: "auto", minWidth: 260, fontSize: 15, fontWeight: 600, marginTop: 2 }}
            value={reportKey || ""} onChange={(e) => setReportKey(e.target.value)}>
            {reports.map((r) => <option key={r.key} value={r.key}>{r.label}</option>)}
          </select>
          {meta?.description && <p style={{ margin: "6px 0 0", color: "#5b6b7c", fontSize: 12.5 }}>{meta.description}</p>}
        </div>
        <button type="button" style={{ ...primary, opacity: exportBusy || !rows.length ? 0.6 : 1, cursor: exportBusy ? "wait" : "pointer" }}
          disabled={exportBusy || total === 0} onClick={handleExport}>
          {exportBusy ? "Exporting…" : `Export CSV (${total} row${total === 1 ? "" : "s"})`}
        </button>
      </div>

      {error && <div style={{ ...card, borderColor: "#e8bbb7", color: "var(--wb-red, #b91c1c)", fontSize: 13 }}>{error}</div>}

      {meta && (
        <div style={{ ...card, display: "grid", gridTemplateColumns: "repeat(auto-fill, minmax(200px, 1fr))", gap: 12 }}>
          {meta.columns.filter((c) => c.filterable).map((column) => (
            <div key={column.key}>
              <label style={label}>{column.label}</label>
              <FilterField column={column} value={fieldValues[column.key]} onChange={(v) => setField(column.key, v)} />
            </div>
          ))}
        </div>
      )}

      <div style={{ ...card, padding: 0, overflowX: "auto" }}>
        <table style={{ width: "100%", borderCollapse: "collapse", fontSize: 13 }}>
          <thead>
            <tr>
              {meta?.columns.map((column) => (
                <th key={column.key}
                  onClick={() => toggleSort(column)}
                  style={{
                    textAlign: "left", padding: "9px 12px", borderBottom: "2px solid #d9e0e8",
                    cursor: column.sortable ? "pointer" : "default", whiteSpace: "nowrap",
                    color: "var(--wb-navy, #1a3a5c)", userSelect: "none",
                  }}>
                  {column.label}
                  {sort?.field === column.key && (sort.dir === "asc" ? " ▲" : " ▼")}
                </th>
              ))}
            </tr>
          </thead>
          <tbody>
            {rows.map((row, i) => (
              <tr key={i} style={{ borderBottom: "1px solid #eef1f5" }}>
                {meta.columns.map((column) => (
                  <td key={column.key} style={{ padding: "8px 12px", whiteSpace: "nowrap" }}>
                    {column.type === "number" && typeof row[column.key] === "number" ? row[column.key].toLocaleString() : String(row[column.key] ?? "")}
                  </td>
                ))}
              </tr>
            ))}
            {!loading && rows.length === 0 && (
              <tr><td colSpan={meta?.columns.length || 1} style={{ padding: 24, textAlign: "center", color: "#5b6b7c" }}>No rows match the current filters.</td></tr>
            )}
          </tbody>
        </table>
      </div>

      <div style={{ display: "flex", alignItems: "center", justifyContent: "space-between", flexWrap: "wrap", gap: 10 }}>
        <span style={{ fontSize: 12.5, color: "#5b6b7c" }}>
          {loading ? "Loading…" : total === 0 ? "0 rows" : `${(page - 1) * pageSize + 1}–${Math.min(page * pageSize, total)} of ${total}`}
        </span>
        <div style={{ display: "flex", alignItems: "center", gap: 8 }}>
          <select style={{ ...input, width: "auto" }} value={pageSize} onChange={(e) => { setPageSize(Number(e.target.value)); setPage(1); }}>
            {PAGE_SIZE_OPTIONS.map((n) => <option key={n} value={n}>{n} / page</option>)}
          </select>
          <button type="button" style={button} disabled={page <= 1} onClick={() => setPage((p) => p - 1)}>Prev</button>
          <span style={{ fontSize: 12.5, color: "#5b6b7c" }}>Page {page} of {totalPages}</span>
          <button type="button" style={button} disabled={page >= totalPages} onClick={() => setPage((p) => p + 1)}>Next</button>
        </div>
      </div>
    </div>
  );
}
