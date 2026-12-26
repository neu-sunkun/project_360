import { useMemo, useState } from "react";
import { formatDirectoryTime, selectGroups } from "./groupDirectory";

export default function NestedGroups({ state, navigate, retry }) {
  const [search, setSearch] = useState("");
  const [descending, setDescending] = useState(false);
  const [page, setPage] = useState(1);
  const [size, setSize] = useState(50);
  const groups = state.data?.groups || [];
  const filtered = useMemo(() => selectGroups(groups, search, "all", descending), [groups, search, descending]);
  const pages = Math.max(1, Math.ceil(filtered.length / size));
  const currentPage = Math.min(page, pages);
  const start = (currentPage - 1) * size;
  const rows = filtered.slice(start, start + size);

  return <section className="admin-panel" aria-labelledby="admin-nested-title">
    <div className="admin-panel-heading"><div><h2 id="admin-nested-title">Nested groups</h2><p>Groups directly contained in this group. Select a name to explore its users and nested groups.</p></div><button type="button" className="admin-button admin-button--primary" disabled={state.loading} aria-busy={state.loading} onClick={retry}>{state.loading && <span className="admin-spinner" aria-hidden="true" />}{state.loading ? "Loading groups…" : "Refresh membership"}</button></div>
    <div className="admin-filters"><label className="admin-search">Search nested groups<input type="search" value={search} placeholder="Group name or Object ID" disabled={!state.data} onChange={event => { setSearch(event.target.value); setPage(1); }} /></label><button type="button" className="admin-button" disabled={!search || !state.data} onClick={() => { setSearch(""); setPage(1); }}>Reset search</button></div>
    {state.loading && <div className="admin-empty" role="status">Retrieving group membership. Please wait…</div>}
    {state.error && <div className="admin-error" role="alert"><p>{state.error}</p><button type="button" className="admin-button" onClick={retry}>Retry</button></div>}
    {state.data && <>
      <div className="admin-result-summary"><span>{filtered.length.toLocaleString("en-SG")} of {state.data.groupCount.toLocaleString("en-SG")} nested groups</span><span>Retrieved {formatDirectoryTime(state.data.fetchedAt)}{state.data.cached ? " · cached membership" : " · live retrieval"}</span></div>
      <div className="admin-table-scroll admin-members-table"><table><thead><tr><th aria-sort={descending ? "descending" : "ascending"}><button type="button" className="admin-sort" onClick={() => { setDescending(value => !value); setPage(1); }}>Group name <span aria-hidden="true">{descending ? "↓" : "↑"}</span></button></th><th>Group Object ID</th></tr></thead><tbody>{rows.map(group => <tr key={group.id}><td className="admin-group-name"><a className="admin-group-link" href={`/admin/access/groups/${group.id}`} onClick={event => { if (event.button === 0 && !event.ctrlKey && !event.metaKey && !event.shiftKey && !event.altKey) { event.preventDefault(); navigate(`/admin/access/groups/${group.id}`); } }}>{group.displayName}</a></td><td className="admin-object-id">{group.id}</td></tr>)}</tbody></table></div>
      {!rows.length && <div className="admin-empty">{groups.length ? "No nested groups match your search." : "This group has no directly nested groups."}</div>}
      <div className="admin-pagination"><span>{filtered.length ? `Showing ${start + 1}–${Math.min(start + size, filtered.length)} of ${filtered.length.toLocaleString("en-SG")}` : "Showing 0 groups"}</span><div><label>Rows per page<select aria-label="Rows per page" value={size} onChange={event => { setSize(Number(event.target.value)); setPage(1); }}>{[25, 50, 100].map(value => <option key={value} value={value}>{value}</option>)}</select></label><button type="button" className="admin-button" disabled={currentPage === 1} onClick={() => setPage(currentPage - 1)}>Previous</button><span>Page {currentPage} of {pages}</span><button type="button" className="admin-button" disabled={currentPage >= pages} onClick={() => setPage(currentPage + 1)}>Next</button></div></div>
    </>}
  </section>;
}
