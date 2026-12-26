import { useEffect, useMemo, useState } from "react";
import { directoryError, formatDirectoryTime, groupKind, loadGroupDirectory, selectGroups } from "./groupDirectory";

const kinds = { microsoft365: "Microsoft 365", security: "Security", distribution: "Distribution", other: "Other" };

function Indicator({ value }) {
  return <span className={`admin-indicator ${value === true ? "admin-indicator--yes" : "admin-indicator--neutral"}`}>{value === true ? "Yes" : value === false ? "No" : "Not provided"}</span>;
}

export default function AccessRights({ apiClient, roles = [], navigate }) {
  const supervisor = roles.some(role => role.toLowerCase() === "superadmin");
  const [revision, setRevision] = useState(0);
  const [state, setState] = useState({ loading: true, data: null, error: null });
  const [search, setSearch] = useState("");
  const [kind, setKind] = useState("all");
  const [descending, setDescending] = useState(false);
  const [page, setPage] = useState(1);
  const [size, setSize] = useState(50);

  useEffect(() => {
    if (!supervisor) return undefined;
    const controller = new AbortController();
    let current = true;
    setState({ loading: true, data: null, error: null });
    loadGroupDirectory(apiClient, controller.signal).then(data => {
      if (current) setState({ loading: false, data, error: null });
    }).catch(error => {
      if (current && !controller.signal.aborted) setState({ loading: false, data: null, error: directoryError(error) });
    });
    return () => { current = false; controller.abort(); };
  }, [apiClient, supervisor, revision]);

  const items = state.data?.items || [];
  const filtered = useMemo(() => selectGroups(items, search, kind, descending), [items, search, kind, descending]);
  const pages = Math.max(1, Math.ceil(filtered.length / size));
  const currentPage = Math.min(page, pages);
  const start = (currentPage - 1) * size;
  const rows = filtered.slice(start, start + size);

  if (!supervisor) return <section className="admin-panel" role="alert"><h1>Access Rights</h1><p>This page is available to superadmins only.</p></section>;

  return <>
    <header className="admin-heading">
      <div><p className="admin-eyebrow">Administration</p><h1>Access Rights</h1><p className="admin-subtitle">Explore the Entra groups available for future module access configuration.</p></div>
      <span className={`admin-source ${state.data ? "admin-source--connected" : ""}`} role="status"><span aria-hidden="true">●</span> {state.loading ? "Connecting to Entra…" : state.data ? "Entra directory connected" : "Directory unavailable"}</span>
    </header>
    <div className="admin-notice">Read-only directory view. Group memberships and module access assignments are not changed on this page.</div>
    <section className="admin-stats" aria-label="Directory summary">
      <div><span>Total Entra groups</span><strong>{state.data ? state.data.total.toLocaleString("en-SG") : "—"}</strong></div>
      <div><span>Security-enabled groups</span><strong>{state.data ? items.filter(group => group.securityEnabled === true).length.toLocaleString("en-SG") : "—"}</strong></div>
      <div><span>Microsoft 365 groups</span><strong>{state.data ? items.filter(group => groupKind(group) === "microsoft365").length.toLocaleString("en-SG") : "—"}</strong></div>
    </section>
    <section className="admin-panel" aria-labelledby="admin-directory-title">
      <div className="admin-panel-heading"><div><h2 id="admin-directory-title">Entra group directory</h2><p>Search by group name or Object ID. Filters apply to the complete retrieved directory.</p></div>
        <button type="button" className="admin-button admin-button--primary" onClick={() => setRevision(value => value + 1)} disabled={state.loading} aria-busy={state.loading}>{state.loading && <span className="admin-spinner" aria-hidden="true" />}{state.loading ? "Loading groups…" : "Refresh groups"}</button>
      </div>
      <div className="admin-filters">
        <label className="admin-search">Search groups<input type="search" value={search} placeholder="Group name or Object ID" disabled={!state.data} onChange={event => { setSearch(event.target.value); setPage(1); }} /></label>
        <label>Group type<select aria-label="Group type" value={kind} disabled={!state.data} onChange={event => { setKind(event.target.value); setPage(1); }}><option value="all">All groups</option>{Object.entries(kinds).map(([value, label]) => <option key={value} value={value}>{label}</option>)}</select></label>
        <button type="button" className="admin-button" disabled={!state.data || (!search && kind === "all")} onClick={() => { setSearch(""); setKind("all"); setPage(1); }}>Reset filters</button>
      </div>
      {state.loading && <div className="admin-empty" role="status">Retrieving the Entra group directory. Please wait…</div>}
      {state.error && <div className="admin-error" role="alert"><p>{state.error}</p><button type="button" className="admin-button" onClick={() => setRevision(value => value + 1)}>Retry</button></div>}
      {state.data && <>
        <div className="admin-result-summary"><span>{filtered.length.toLocaleString("en-SG")} of {state.data.total.toLocaleString("en-SG")} groups</span><span>Retrieved {formatDirectoryTime(state.data.fetchedAt)}{state.data.cached ? " · cached directory" : " · live retrieval"}</span></div>
        <div className="admin-table-scroll"><table><thead><tr>
          <th aria-sort={descending ? "descending" : "ascending"}><button type="button" className="admin-sort" onClick={() => { setDescending(value => !value); setPage(1); }}>Group name <span aria-hidden="true">{descending ? "↓" : "↑"}</span></button></th>
          <th>Group Object ID</th><th>Group type</th><th>Security enabled</th><th>Mail enabled</th>
        </tr></thead><tbody>{rows.map(group => <tr key={group.id}><td className="admin-group-name"><a className="admin-group-link" href={`/admin/access/groups/${group.id}`} title="View users in this group" onClick={event => { if (event.button === 0 && !event.ctrlKey && !event.metaKey && !event.shiftKey && !event.altKey) { event.preventDefault(); navigate(`/admin/access/groups/${group.id}`); } }}>{group.displayName}</a></td><td className="admin-object-id">{group.id}</td><td>{kinds[groupKind(group)]}</td><td><Indicator value={group.securityEnabled} /></td><td><Indicator value={group.mailEnabled} /></td></tr>)}</tbody></table></div>
        {!rows.length && <div className="admin-empty">{items.length ? "No groups match your filters. Reset the filters to view all groups." : "Microsoft Graph returned no groups for this tenant."}</div>}
        <div className="admin-pagination"><span>{filtered.length ? `Showing ${start + 1}–${Math.min(start + size, filtered.length)} of ${filtered.length.toLocaleString("en-SG")}` : "Showing 0 groups"}</span>
          <div><label>Rows per page<select aria-label="Rows per page" value={size} onChange={event => { setSize(Number(event.target.value)); setPage(1); }}>{[25, 50, 100].map(value => <option key={value} value={value}>{value}</option>)}</select></label>
            <button type="button" className="admin-button" disabled={currentPage === 1} onClick={() => setPage(currentPage - 1)}>Previous</button><span>Page {currentPage} of {pages}</span><button type="button" className="admin-button" disabled={currentPage >= pages} onClick={() => setPage(currentPage + 1)}>Next</button>
          </div>
        </div>
      </>}
    </section>
  </>;
}
