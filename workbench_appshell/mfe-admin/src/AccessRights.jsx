import { useEffect, useState } from "react";
import RbacForm from "./RbacForm";
import EntraDirectory from "./EntraDirectory";
import ModuleAccess from "./ModuleAccess";
import RequestTypeAccess from "./RequestTypeAccess";
import { apiError, assignmentPeriod, formatTime, label, privilegedRoles, tabs } from "./rbac";

const number = value => Number(value || 0).toLocaleString("en-SG");
const Badge = ({ children, tone = "neutral" }) => <span className={`rbac-badge rbac-badge--${tone}`}>{children}</span>;
function useResource(apiClient, path, params, revision) {
  const [state, setState] = useState({ loading: true, data: null, error: "" });
  const key = JSON.stringify(params);
  useEffect(() => {
    if (!path) return undefined;
    const controller = new AbortController();
    setState(old => ({ ...old, loading: true, error: "" }));
    const timer = setTimeout(() => apiClient.get(path, { params: JSON.parse(key), signal: controller.signal })
      .then(({ data }) => { if (!controller.signal.aborted) setState({ loading: false, data, error: "" }); })
      .catch(error => { if (!controller.signal.aborted) setState({ loading: false, data: null, error: apiError(error) }); }), 200);
    return () => { clearTimeout(timer); controller.abort(); };
  }, [apiClient, path, key, revision]);
  return state;
}
function Overview({ data, go }) {
  const m = data.metrics;
  const cards = [
    ["Directory users", m.users, `${number(m.enabled_users)} enabled · ${number(m.disabled_users)} disabled`, "users", "01"],
    ["Groups", m.groups, `${number(m.local_groups)} local · ${number(Number(m.groups) - Number(m.local_groups))} from Entra`, "groups", "02"],
    ["Active roles", m.roles, "Application-owned role catalogue", "roles", "03"],
    ["Direct memberships", m.memberships, "Entra and local group relationships", "memberships", "04"],
    ["Current role grants", m.grants, "Within their assignment period, including inactive roles", "assignments", "05"],
    ["Individual denials", m.denials, `${number(m.suspended_users)} users locally suspended`, "assignments", "06"],
  ];
  const highest = Math.max(1, ...data.roleDistribution.map(r => Number(r.assignments)));
  return <>
    <div className="rbac-metrics">{cards.map(([title, value, hint, tab, icon]) => <button key={title} type="button" onClick={() => go(tab)} className="rbac-metric"><span className="rbac-metric-top">{title}<span aria-hidden="true">{icon}</span></span><strong>{number(value)}</strong><span className="rbac-metric-foot">{hint}<span aria-hidden="true">↗</span></span></button>)}</div>
    <div className="rbac-overview-grid">
      <section className="admin-panel"><div className="rbac-section-title"><div><p className="admin-eyebrow">Access landscape</p><h2>Recorded grants by role</h2></div><button type="button" className="rbac-link" onClick={() => go("roles")}>Manage roles →</button></div>
        <p className="rbac-muted">Assignment records, including grants with an expiry. A user can hold more than one role.</p>
        <div className="rbac-bars">{data.roleDistribution.map(role => <div key={role.code}><div><span>{role.display_name}</span><strong>{number(role.assignments)}</strong></div><div className="rbac-bar-track"><span style={{ width: `${Number(role.assignments) / highest * 100}%` }} /></div></div>)}</div>
      </section>
      <section className="rbac-sync-card"><p className="admin-eyebrow">Directory health</p><div className="rbac-sync-title"><h2>Microsoft Entra</h2><Badge tone={data.sync.is_fresh ? "good" : "warning"}>{data.sync.is_fresh ? "Within freshness window" : "Refresh overdue"}</Badge></div><p>Local policy stays in your control. Directory refreshes preserve local groups and individual overrides.</p><dl><div><dt>Last successful import</dt><dd>{formatTime(data.sync.last_successful_sync_at)}</dd></div><div><dt>Latest attempt</dt><dd>{data.sync.last_run_status}</dd></div><div><dt>Directory version</dt><dd>{data.sync.directory_version}</dd></div><div><dt>Freshness access check</dt><dd>{data.sync.enforce_directory_freshness === false ? "Disabled for local testing" : "Enabled"}</dd></div><div><dt>Timezone</dt><dd>Singapore · GMT+8</dd></div></dl><div className="rbac-sync-note">Check the last successful import and latest attempt above to monitor directory refreshes.</div></section>
      <section className="admin-panel rbac-recent"><div className="rbac-section-title"><div><p className="admin-eyebrow">Accountability</p><h2>Recent changes</h2></div><button type="button" className="rbac-link" onClick={() => go("audit")}>View audit trail →</button></div>
        {data.recentChanges.length ? <ul className="rbac-timeline">{data.recentChanges.map(event => <li key={event.id}><span className="rbac-event-dot" aria-hidden="true" /><div><strong>{event.operation.toLowerCase()} · {event.table_name.replaceAll("_", " ")}</strong><p>{event.change_reason || "Recorded database change"}</p></div><time>{formatTime(event.occurred_at)}</time></li>)}</ul> : <p className="rbac-muted">No access changes have been recorded.</p>}
      </section>
    </div>
  </>;
}
function Records({ type, items, root, open, context, live, openRequestTypes }) {
  const titles = {
    users: ["User", "Directory status", "Effective roles", "Local access", "Actions"],
    groups: ["Group", "Source", "Members", "Role assignments", "Status", "Actions"],
    roles: ["Role", "Description", "Assignments", "Role Status", "Actions"],
    memberships: ["Group", "User", "Source", "Added", "Actions"],
    assignments: ["Role / target", "Type", "Role Status", "Assignment Period", "Effect", "Audit Note", "Actions"],
    audit: ["When (SGT)", "Operation", "Resource", "Actor", "Audit Note / details"],
  };
  return <div className="admin-table-scroll"><table className="rbac-records"><thead><tr>{titles[type].map(title => <th key={title}>{title}</th>)}</tr></thead><tbody>{items.map(row => {
    const edit = () => open({ type, row });
    const remove = () => open({ type, row, remove: true });
    const protectedRole = privilegedRoles.has(row.code || row.role_code) && !root;
    return <tr key={row.id || row.group_id + row.user_id}>
      {type === "users" && <><td><strong>{label(row)}</strong><small>{row.user_principal_name || row.entra_object_id}</small></td><td><Badge tone={row.account_enabled && !row.directory_deleted_at ? "good" : "neutral"}>{row.directory_deleted_at ? "Deleted" : row.account_enabled ? "Enabled" : "Disabled"}</Badge></td><td><div className="rbac-tags">{row.effective_roles?.length ? row.effective_roles.map(role => <Badge key={role}>{role}</Badge>) : <span className="rbac-muted">No effective roles</span>}</div></td><td><Badge tone={row.is_suspended ? "danger" : "good"}>{row.is_suspended ? "Suspended" : "Not suspended"}</Badge></td><td><div className="rbac-actions"><button className="rbac-link" onClick={() => context("assignments", "user", row)}>Assignments</button><button className="rbac-link" onClick={() => context("memberships", "user", row)}>Groups</button><button className="rbac-link" onClick={edit}>{row.is_suspended ? "Restore" : "Suspend"}</button></div></td></>}
      {type === "groups" && <><td><strong>{row.display_name}</strong><small>{row.description || row.entra_object_id || "Locally managed group"}</small></td><td><Badge tone={row.source === "LOCAL" ? "accent" : "neutral"}>{row.source}</Badge></td><td>{number(row.member_count)}</td><td>{number(row.role_count)}</td><td><Badge tone={row.is_active && !row.directory_deleted_at ? "good" : "neutral"}>{row.directory_deleted_at ? "Deleted" : row.is_active ? "Active" : "Inactive"}</Badge></td><td><div className="rbac-actions"><button className="rbac-link" onClick={() => context("memberships", "group", row)}>Members</button><button className="rbac-link" onClick={() => context("assignments", "group", row)}>Roles</button>{row.source === "LOCAL" ? <button className="rbac-link" onClick={edit}>Edit</button> : live && <button className="rbac-link" onClick={() => live(row.entra_object_id)}>Live view ↗</button>}</div></td></>}
      {type === "roles" && <><td><strong>{row.display_name}</strong><small>{row.code}{privilegedRoles.has(row.code) ? " · protected" : ""}</small></td><td>{row.description || "—"}</td><td>{number(row.assignment_count)}</td><td><Badge tone={row.is_active ? "good" : "neutral"}>{row.is_active ? "Active" : "Inactive"}</Badge></td><td><div className="rbac-actions"><button className="rbac-link" disabled={protectedRole} title={protectedRole ? "Superadmin only" : "Edit role"} onClick={edit}>Edit role</button><button type="button" className="rbac-link" onClick={() => openRequestTypes(row)}>Request types</button></div></td></>}
      {type === "memberships" && <><td><strong>{row.group_name}</strong></td><td><strong>{row.user_name || row.user_principal_name || row.user_id}</strong><small>{row.user_principal_name}</small></td><td><Badge tone={row.source === "LOCAL" ? "accent" : "neutral"}>{row.source}</Badge></td><td>{formatTime(row.created_at)}</td><td>{row.source === "LOCAL" ? <button className="rbac-link rbac-link-danger" onClick={remove}>Remove</button> : <span className="rbac-muted">Managed in Entra</span>}</td></>}
      {type === "assignments" && <>
        <td><strong>{row.role_name}</strong><small>{row.target_name}</small></td>
        <td><Badge>{row.target_type}</Badge></td>
        <td>{row.role_is_active === true ? <Badge tone="good">Active</Badge>
          : row.role_is_active === false ? <><Badge>Inactive</Badge><small>Role does not apply</small></>
            : <span className="rbac-muted">Unavailable</span>}</td>
        <td>{assignmentPeriod(row)}<small>{row.expires_at ? `Until ${formatTime(row.expires_at)}` : "No expiry"}</small></td>
        <td><Badge tone={row.effect === "DENY" ? "danger" : "good"}>{row.effect}</Badge></td>
        <td className="rbac-reason">{row.reason}</td>
        <td><div className="rbac-actions"><button className="rbac-link" disabled={protectedRole} onClick={edit}>Edit</button><button className="rbac-link rbac-link-danger" disabled={protectedRole} onClick={remove}>Remove</button></div></td>
      </>}
      {type === "audit" && <><td className="rbac-nowrap">{formatTime(row.occurred_at)}</td><td><Badge>{row.operation}</Badge></td><td>{row.table_name}</td><td>{row.actor_kind}<small>{row.actor_object_id || "Database actor"}</small></td><td>{row.change_reason || "—"}<details><summary>View recorded change</summary><pre>{JSON.stringify({ before: row.before_data, after: row.after_data }, null, 2)}</pre></details></td></>}
    </tr>;
  })}</tbody></table></div>;
}
export default function AccessRights({ apiClient, roles = [], navigate }) {
  const [tab, setTab] = useState("overview");
  const [revision, setRevision] = useState(0);
  const [search, setSearch] = useState("");
  const [page, setPage] = useState(1);
  const [size, setSize] = useState(25);
  const [filter, setFilter] = useState(null);
  const [dialog, setDialog] = useState(null);
  const [requestTypeRole, setRequestTypeRole] = useState(null);
  const [notice, setNotice] = useState("");
  const dashboard = useResource(apiClient, "/rbac/dashboard", {}, revision);
  const params = { search, page, size, groupId: filter?.kind === "group" ? filter.id : undefined, userId: filter?.kind === "user" ? filter.id : undefined };
  const records = useResource(apiClient, !["overview", "directory", "module-access"].includes(tab) ? `/rbac/${tab}` : null, params, revision);
  const data = dashboard.data;
  const root = Boolean(data?.capabilities.managePrivileged);
  const supervisor = roles.some(role => role.toLowerCase() === "superadmin");
  function go(next, nextFilter = null) { setTab(next); setFilter(nextFilter); setSearch(""); setPage(1); setNotice(""); }
  function context(next, kind, row) { go(next, { kind, id: row.id, name: label(row), source: row.source }); }
  const descriptions = { users: "Inspect directory status and effective roles. Suspend or restore local access.", groups: "Create local groups and inspect Entra groups without changing the source directory.", roles: "Define application roles. Deactivating a role stops it from applying and keeps its assignments.", memberships: "Maintain local memberships. Entra memberships are refreshed from the directory.", assignments: "Assignment Period shows the assignment dates. Inactive roles do not apply. Individual denials override inherited grants.", audit: "Read-only history of access changes, with verified actor attribution." };
  function create() { setDialog({ type: tab, preset: filter ? { [filter.kind === "user" ? "userId" : "groupId"]: filter.id, [filter.kind === "user" ? "userLabel" : "groupLabel"]: filter.name } : {} }); }
  return <>
    <header className="rbac-heading"><div><p className="admin-eyebrow">Administration / Identity & access</p><h1>Access Rights</h1><p className="admin-subtitle">A clear view of who has access—and the controls to manage it.</p></div><div className="rbac-heading-actions"><button className="admin-button" disabled={dashboard.loading} onClick={() => setRevision(n => n + 1)}>↻ Refresh</button></div></header>
    <nav className="admin-tabs rbac-tabs" role="tablist" aria-label="Access Rights maintenance" onKeyDown={event => {
      if (!["ArrowLeft", "ArrowRight", "Home", "End"].includes(event.key)) return;
      const buttons = [...event.currentTarget.querySelectorAll('[role="tab"]')];
      const current = buttons.indexOf(event.target);
      const index = event.key === "Home" ? 0 : event.key === "End" ? buttons.length - 1 : (current + (event.key === "ArrowRight" ? 1 : -1) + buttons.length) % buttons.length;
      event.preventDefault(); buttons[index].focus(); buttons[index].click();
    }}>{[...tabs, ...(supervisor ? ["Directory"] : [])].map(title => { const key = title.toLowerCase().replaceAll(" ", "-"); return <button key={key} id={`rbac-tab-${key}`} role="tab" aria-selected={tab === key} aria-controls="rbac-tabpanel" tabIndex={tab === key ? 0 : -1} onClick={() => go(key)}>{title}</button>; })}</nav>
    {notice && <div className="rbac-success" role="status">✓ {notice}<button className="rbac-link" onClick={() => setNotice("")}>Dismiss</button></div>}
    {dashboard.error ? <div className="admin-error" role="alert"><h2>Access administration is unavailable</h2><p>{dashboard.error}</p><button className="admin-button" onClick={() => setRevision(n => n + 1)}>Retry</button></div> : dashboard.loading && !data ? <div className="rbac-loading" role="status"><span className="rbac-loading-line" />Loading access overview…</div> : data && <>
      {!data.sync.is_fresh && <div className="admin-notice admin-notice--warning" role="status">{data.sync.enforce_directory_freshness === false ? "Directory refresh is overdue. Access remains enabled for local testing." : "Directory refresh is overdue. Ask your administrator to check the Entra synchronization service."}</div>}
      <section id="rbac-tabpanel" role="tabpanel" aria-labelledby={`rbac-tab-${tab}`}>
        {tab === "overview" ? <Overview data={data} go={go} /> : tab === "directory" ? <EntraDirectory apiClient={apiClient} roles={roles} navigate={navigate} /> : tab === "module-access" ? <ModuleAccess apiClient={apiClient} revision={revision} onSaved={message => { setNotice(message); setRevision(n => n + 1); }} /> : <section className="admin-panel">
          <div className="admin-panel-heading"><div><p className="admin-eyebrow">Maintain access</p><h2>{tabs.find(title => title.toLowerCase() === tab)}</h2><p>{descriptions[tab]}</p></div>{["roles", "groups", "memberships", "assignments"].includes(tab) && <button className="admin-button admin-button--primary" onClick={create} disabled={tab === "memberships" && filter?.kind === "group" && filter.source !== "LOCAL"}>＋ {tab === "memberships" ? "Add local member" : tab === "assignments" ? "Assign Role" : `Create ${tab.slice(0, -1)}`}</button>}</div>
          {filter && <div className="rbac-context"><span>Showing {filter.kind}: <strong>{filter.name}</strong></span><button className="rbac-link" onClick={() => { setFilter(null); setPage(1); }}>Clear filter ×</button></div>}
          <div className="admin-filters"><label className="admin-search">Search {tab}<input type="search" maxLength={100} placeholder={`Search ${tab}…`} value={search} onChange={e => { setSearch(e.target.value); setPage(1); }} /></label><span className="rbac-result-count">{records.loading ? "Loading…" : records.error ? "Unavailable" : `${number(records.data?.total)} records`}</span></div>
          {records.error ? <div className="admin-error" role="alert">{records.error}<button className="admin-button" onClick={() => setRevision(n => n + 1)}>Retry</button></div> : records.loading ? <div className="admin-empty" role="status">Loading {tab}…</div> : records.data && <>
            {records.data.items.length ? <Records type={tab} items={records.data.items} root={root} open={setDialog} context={context} live={supervisor ? id => navigate(`/admin/access/groups/${id}`) : null} openRequestTypes={setRequestTypeRole} /> : <div className="admin-empty"><strong>No {tab} found</strong><p>{search || filter ? "Try another search or clear the current filter." : tab === "assignments" ? "Use Assign Role above to get started." : "New records will appear here."}</p></div>}
            <div className="admin-pagination"><span>{records.data.total ? `${number((page - 1) * size + 1)}–${number(Math.min(page * size, records.data.total))} of ${number(records.data.total)}` : "0 records"}</span><div><label>Rows<select value={size} onChange={e => { setSize(Number(e.target.value)); setPage(1); }}>{[25, 50, 100].map(n => <option key={n}>{n}</option>)}</select></label><button className="admin-button" disabled={page <= 1} onClick={() => setPage(p => p - 1)}>Previous</button><span>Page {page}</span><button className="admin-button" disabled={page * size >= records.data.total} onClick={() => setPage(p => p + 1)}>Next</button></div></div>
          </>}
        </section>}
      </section>
      <footer className="rbac-page-footer"><span>Postgres access catalogue · Singapore time</span><span>{root ? "Superadmin maintenance" : "Admin maintenance"}{data.capabilities.bootstrap ? " · supervisor bootstrap" : ""}</span></footer>
    </>}
    {dialog && <RbacForm apiClient={apiClient} dialog={dialog} root={root} onClose={() => setDialog(null)} onSaved={message => { setDialog(null); setNotice(message); setRevision(n => n + 1); }} />}
    {requestTypeRole && <RequestTypeAccess apiClient={apiClient} role={requestTypeRole} onClose={() => setRequestTypeRole(null)} onSaved={message => { setRequestTypeRole(null); setNotice(message); }} />}
  </>;
}
