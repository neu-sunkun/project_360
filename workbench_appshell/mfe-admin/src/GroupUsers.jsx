import { useEffect, useMemo, useState } from "react";
import { directoryError, formatDirectoryTime, loadGroupUsers, selectUsers } from "./groupDirectory";
import NestedGroups from "./NestedGroups";

export default function GroupUsers({ apiClient, roles = [], groupId, navigate }) {
  const supervisor = roles.some(role => role.toLowerCase() === "superadmin");
  const [revision, setRevision] = useState(0);
  const [state, setState] = useState({ loading: true, data: null, error: null });
  const [search, setSearch] = useState("");
  const [descending, setDescending] = useState(false);
  const [page, setPage] = useState(1);
  const [size, setSize] = useState(50);
  const [tab, setTab] = useState("users");

  useEffect(() => {
    if (!supervisor) return undefined;
    const controller = new AbortController();
    let current = true;
    setState({ loading: true, data: null, error: null });
    loadGroupUsers(apiClient, groupId, controller.signal).then(data => {
      if (current) setState({ loading: false, data, error: null });
    }).catch(error => {
      if (current && !controller.signal.aborted) setState({ loading: false, data: null, error: directoryError(error) });
    });
    return () => { current = false; controller.abort(); };
  }, [apiClient, supervisor, groupId, revision]);

  const users = state.data?.items || [];
  const filtered = useMemo(() => selectUsers(users, search, descending), [users, search, descending]);
  const pages = Math.max(1, Math.ceil(filtered.length / size));
  const currentPage = Math.min(page, pages);
  const start = (currentPage - 1) * size;
  const rows = filtered.slice(start, start + size);

  if (!supervisor) return <section className="admin-panel" role="alert"><h1>Group users</h1><p>This page is available to superadmins only.</p></section>;

  return <>
    <a className="admin-back" href="/admin/access" onClick={event => { if (event.button === 0 && !event.ctrlKey && !event.metaKey && !event.shiftKey && !event.altKey) { event.preventDefault(); navigate("/admin/access"); } }}>← Access Rights</a>
    <header className="admin-heading">
      <div><p className="admin-eyebrow">Administration / Access Rights</p><h1>{state.data?.group.displayName || "Group users"}</h1><p className="admin-subtitle">Users directly assigned to this Entra group.</p></div>
      <span className={`admin-source ${state.data ? "admin-source--connected" : ""}`} role="status"><span aria-hidden="true">●</span> {state.loading ? "Loading group users…" : state.data ? "Entra directory connected" : "Directory unavailable"}</span>
    </header>
    <div className="admin-notice">Read-only membership view. Nested-group users, devices and applications are not included. No memberships or access assignments are changed.</div>
    <section className="admin-group-summary" aria-label="Selected group">
      <div><span>Group Object ID</span><strong className="admin-object-id">{groupId}</strong></div>
      <div><span>Direct users</span><strong>{state.data ? state.data.total.toLocaleString("en-SG") : "—"}</strong></div>
      <div><span>Nested groups</span><strong>{state.data ? state.data.groupCount.toLocaleString("en-SG") : "—"}</strong></div>
    </section>
    <div className="admin-tabs" role="tablist" aria-label="Group membership">
      <button id="admin-users-tab" type="button" role="tab" aria-selected={tab === "users"} aria-controls="admin-users-panel" onClick={() => setTab("users")}>Users{state.data ? ` (${state.data.total.toLocaleString("en-SG")})` : ""}</button>
      <button id="admin-groups-tab" type="button" role="tab" aria-selected={tab === "groups"} aria-controls="admin-groups-panel" onClick={() => setTab("groups")}>Nested groups{state.data ? ` (${state.data.groupCount.toLocaleString("en-SG")})` : ""}</button>
    </div>
    {tab === "groups" ? <section id="admin-groups-panel" role="tabpanel" aria-labelledby="admin-groups-tab"><NestedGroups state={state} navigate={navigate} retry={() => setRevision(value => value + 1)} /></section> : <section id="admin-users-panel" role="tabpanel" aria-labelledby="admin-users-tab">
    {state.data?.limitedProfileCount > 0 && <div className="admin-notice admin-notice--warning" role="note">{state.data.limitedProfileCount.toLocaleString("en-SG")} user profiles have no readable name, sign-in name or email. Their Object IDs are still listed. This can happen when Graph user-read permission is missing; ask your administrator to verify Application User.ReadBasic.All and admin consent.</div>}
    <section className="admin-panel" aria-labelledby="admin-users-title">
      <div className="admin-panel-heading"><div><h2 id="admin-users-title">Users in this group</h2><p>Search by name, sign-in name, email or Object ID.</p></div>
        <button type="button" className="admin-button admin-button--primary" disabled={state.loading} aria-busy={state.loading} onClick={() => setRevision(value => value + 1)}>{state.loading && <span className="admin-spinner" aria-hidden="true" />}{state.loading ? "Loading users…" : "Refresh users"}</button>
      </div>
      <div className="admin-filters"><label className="admin-search">Search users<input type="search" value={search} placeholder="Name, sign-in name, email or Object ID" disabled={!state.data} onChange={event => { setSearch(event.target.value); setPage(1); }} /></label><button type="button" className="admin-button" disabled={!search || !state.data} onClick={() => { setSearch(""); setPage(1); }}>Reset search</button></div>
      {state.loading && <div className="admin-empty" role="status">Retrieving users from Microsoft Graph. Please wait…</div>}
      {state.error && <div className="admin-error" role="alert"><p>{state.error}</p><button type="button" className="admin-button" onClick={() => setRevision(value => value + 1)}>Retry</button></div>}
      {state.data && <>
        <div className="admin-result-summary"><span>{filtered.length.toLocaleString("en-SG")} of {state.data.total.toLocaleString("en-SG")} users</span><span>Retrieved {formatDirectoryTime(state.data.fetchedAt)}{state.data.cached ? " · cached membership" : " · live retrieval"}</span></div>
        <div className="admin-table-scroll admin-members-table"><table><thead><tr><th aria-sort={descending ? "descending" : "ascending"}><button type="button" className="admin-sort" onClick={() => { setDescending(value => !value); setPage(1); }}>User name <span aria-hidden="true">{descending ? "↓" : "↑"}</span></button></th><th>Sign-in name</th><th>Email</th><th>User Object ID</th></tr></thead><tbody>{rows.map(user => <tr key={user.id}><td className="admin-group-name">{user.displayName || "Name not provided"}</td><td className="admin-user-contact">{user.userPrincipalName || "Not provided"}</td><td className="admin-user-contact">{user.mail || "Not provided"}</td><td className="admin-object-id">{user.id}</td></tr>)}</tbody></table></div>
        {!rows.length && <div className="admin-empty">{users.length ? "No users match your search. Reset the search to view all users." : "This group has no direct user members. Nested groups and non-user members are not shown."}</div>}
        <div className="admin-pagination"><span>{filtered.length ? `Showing ${start + 1}–${Math.min(start + size, filtered.length)} of ${filtered.length.toLocaleString("en-SG")}` : "Showing 0 users"}</span><div><label>Rows per page<select aria-label="Rows per page" value={size} onChange={event => { setSize(Number(event.target.value)); setPage(1); }}>{[25, 50, 100].map(value => <option key={value} value={value}>{value}</option>)}</select></label><button type="button" className="admin-button" disabled={currentPage === 1} onClick={() => setPage(currentPage - 1)}>Previous</button><span>Page {currentPage} of {pages}</span><button type="button" className="admin-button" disabled={currentPage >= pages} onClick={() => setPage(currentPage + 1)}>Next</button></div></div>
      </>}
    </section>
    </section>}
  </>;
}
