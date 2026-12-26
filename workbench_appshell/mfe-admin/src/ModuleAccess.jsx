import { useEffect, useRef, useState } from "react";
import { apiError, formatTime } from "./rbac";

export function roleSummary(roles) {
  return roles.includes("*") ? "All signed-in users" : roles.length ? roles.join(", ") : "No roles — module unavailable";
}

function EditModuleAccess({ apiClient, item, catalogue, onClose, onSaved }) {
  const [mode, setMode] = useState(!item.customized ? "defaults" : item.roles.includes("*") ? "everyone" : item.roles.length ? "selected" : "none");
  const [selected, setSelected] = useState(item.roles.filter(role => role !== "*"));
  const [auditNote, setAuditNote] = useState("");
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);
  const submitting = useRef(false);
  const dialog = useRef(null);
  useEffect(() => {
    const prior = dialog.current?.getRootNode()?.activeElement || document.activeElement;
    dialog.current.showModal();
    return () => { dialog.current?.close(); prior?.focus?.(); };
  }, []);
  async function save(event) {
    event.preventDefault();
    if (submitting.current) return;
    if (!auditNote.trim()) { setError("Enter an Audit Note before saving."); return; }
    if (mode === "selected" && !selected.length) { setError("Select at least one role, or choose No access."); return; }
    submitting.current = true; setBusy(true); setError("");
    try {
      await apiClient.patch(`/rbac/module-access/${encodeURIComponent(item.key)}`, {
        version: item.version, auditNote: auditNote.trim(), reset: mode === "defaults",
        roles: mode === "everyone" ? ["*"] : mode === "none" ? [] : selected,
      });
      onSaved(`Module access updated for ${item.label}.`);
    } catch (failure) { setError(apiError(failure)); }
    finally { submitting.current = false; setBusy(false); }
  }
  return <dialog ref={dialog} className="rbac-dialog" aria-labelledby="module-access-title" onCancel={event => { event.preventDefault(); if (!busy) onClose(); }}>
    <form onSubmit={save}>
      <header><div><p className="admin-eyebrow">Module access</p><h2 id="module-access-title">{item.label}</h2></div><button type="button" className="rbac-close" aria-label="Close form" disabled={busy} onClick={onClose}>×</button></header>
      <div className="rbac-dialog-body">
        <p className="rbac-muted">Choose who can open this module in Workbench. The module's own permissions still apply to its operations.</p>
        <div className="admin-notice">Current access: <strong>{roleSummary(item.roles)}</strong></div>
        <label>Access rule<select value={mode} disabled={busy} onChange={event => setMode(event.target.value)}>
          <option value="defaults">Use configured defaults</option><option value="selected">Selected roles</option>
          <option value="everyone">All signed-in users</option><option value="none">No access</option>
        </select></label>
        {mode === "defaults" && <p>Configured defaults: <strong>{roleSummary(item.defaultRoles)}</strong></p>}
        {mode === "selected" && <fieldset className="module-role-options" disabled={busy}><legend>Allowed roles</legend>
          {catalogue.map(role => <label key={role.code} className="rbac-check"><input type="checkbox" checked={selected.includes(role.code)} disabled={!role.is_active && !selected.includes(role.code)} onChange={event => setSelected(old => event.target.checked ? [...old, role.code] : old.filter(code => code !== role.code))} /><span>{role.display_name}<small>{role.code}{!role.is_active ? " · inactive" : ""}</small></span></label>)}
          {!catalogue.length && <p className="rbac-muted">No roles are available. Maintain the role catalogue first.</p>}
        </fieldset>}
        {mode === "none" && <p className="admin-notice admin-notice--warning">This module will be unavailable to every role until its access rule is changed.</p>}
        <label>Audit Note<textarea required maxLength={500} value={auditNote} disabled={busy} onChange={event => setAuditNote(event.target.value)} placeholder="Explain this module access change" /></label>
        {error && <div className="admin-error" role="alert">{error}</div>}
      </div>
      <footer><button type="button" className="admin-button" disabled={busy} onClick={onClose}>Cancel</button><button className="admin-button admin-button--primary" disabled={busy} aria-busy={busy}>{busy ? "Saving…" : "Save changes"}</button></footer>
    </form>
  </dialog>;
}

export default function ModuleAccess({ apiClient, revision, onSaved }) {
  const [state, setState] = useState({ loading: true });
  const [search, setSearch] = useState("");
  const [group, setGroup] = useState("");
  const [editing, setEditing] = useState(null);
  const [attempt, setAttempt] = useState(0);
  useEffect(() => {
    const abort = new AbortController();
    setState({ loading: true });
    apiClient.get("/rbac/module-access", { signal: abort.signal }).then(({ data }) => {
      if (!abort.signal.aborted) setState({ data });
    }).catch(error => { if (!abort.signal.aborted) setState({ error: apiError(error) }); });
    return () => abort.abort();
  }, [apiClient, revision, attempt]);
  const data = state.data;
  const items = data?.items.filter(item => (!group || item.group === group) &&
    [item.label, item.key, item.path, item.group, ...item.roles].join(" ").toLowerCase().includes(search.toLowerCase())) || [];
  return <section className="admin-panel">
    <div className="admin-panel-heading"><div><p className="admin-eyebrow">Maintain access</p><h2>Module Access</h2><p>Maintain the roles that can open each Workbench module. Changes are recorded in the audit trail.</p></div></div>
    {data && !data.canManage && <p className="admin-notice">Only a superadmin can change module access. You can inspect the current rules below.</p>}
    <div className="admin-filters"><label className="admin-search">Search modules<input type="search" maxLength={100} value={search} onChange={event => setSearch(event.target.value)} placeholder="Search by module, path or role…" /></label>
      <label>Module group<select value={group} onChange={event => setGroup(event.target.value)}><option value="">All groups</option>{[...new Set(data?.items.map(item => item.group).filter(Boolean))].sort().map(name => <option key={name}>{name}</option>)}</select></label>
    </div>
    {state.loading ? <div className="admin-empty" role="status">Loading module access…</div> : state.error ? <div className="admin-error" role="alert">{state.error}<button className="admin-button" onClick={() => setAttempt(n => n + 1)}>Retry</button></div> : <>
      <p className="rbac-muted">{items.length} modules</p>
      <div className="admin-table-scroll"><table className="rbac-records"><thead><tr><th>Module</th><th>Group</th><th>Allowed roles</th><th>Rule</th><th>Last change (SGT)</th><th>Actions</th></tr></thead><tbody>
        {items.map(item => <tr key={item.key}><td><strong>{item.label}</strong><small>{item.path}</small></td><td>{item.group}</td><td><div className="rbac-tags">{item.roles.includes("*") ? <span className="rbac-badge rbac-badge--good">All signed-in users</span> : item.roles.length ? item.roles.map(code => <span key={code} className="rbac-badge">{data.roles.find(role => role.code === code)?.display_name || code}</span>) : <span className="rbac-badge rbac-badge--warning">No access</span>}</div></td>
          <td>{item.protected ? "Protected" : item.customized ? "Custom" : "Configured default"}</td><td>{item.updatedAt ? formatTime(item.updatedAt) : "—"}</td><td>{item.protected ? <span className="rbac-muted">Administrator access retained</span> : <button className="rbac-link" disabled={!data.canManage || !item.editable} onClick={() => setEditing(item)}>Edit access</button>}</td></tr>)}
      </tbody></table></div>
      {!items.length && <div className="admin-empty">No modules match the selected filters.</div>}
    </>}
    {editing && <EditModuleAccess apiClient={apiClient} item={editing} catalogue={data.roles} onClose={() => setEditing(null)} onSaved={message => { setEditing(null); setAttempt(n => n + 1); onSaved(message); }} />}
  </section>;
}
