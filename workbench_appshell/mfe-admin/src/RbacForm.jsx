import { useEffect, useRef, useState } from "react";
import { apiError, canSetWorkflowTaskRole, label, localExpiry, rbacFormPayload } from "./rbac";
import Picker from "./EntityPicker";

export default function RbacForm({ apiClient, dialog, root, onClose, onSaved }) {
  const { type, row, remove, preset = {} } = dialog;
  const initial = { code: row?.code || "", displayName: row?.display_name || "", description: row?.description || "",
    active: row?.is_active ?? true, workflowTaskRole: row?.workflow_task_role ?? false,
    suspended: !row?.is_suspended, effect: row?.effect || "GRANT", auditNote: "",
    targetType: preset.userId ? "USER" : "GROUP", targetIds: preset.userId || preset.groupId ? [preset.userId || preset.groupId] : [], roleId: "", groupIds: preset.groupId ? [preset.groupId] : [], userIds: preset.userId ? [preset.userId] : [], expiresAt: localExpiry(row?.expires_at) };
  const [form, setForm] = useState(initial);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const dialogRef = useRef(null);
  const submitting = useRef(false);
  useEffect(() => {
    const previous = dialogRef.current?.getRootNode()?.activeElement || document.activeElement;
    dialogRef.current?.showModal();
    return () => { dialogRef.current?.close(); previous?.focus?.(); };
  }, []);
  const change = (key, value) => setForm(old => ({ ...old, [key]: value }));
  const reactivatingRole = type === "roles" && row?.is_active === false && form.active;
  const title = remove ? `Remove ${type === "memberships" ? "membership" : "assignment"}` : type === "users" ? `${form.suspended ? "Suspend" : "Restore"} user access` : `${row ? "Edit" : "Create"} ${type === "assignments" ? "role assignment" : type === "memberships" ? "local membership" : type.slice(0, -1)}`;
  async function save(event) {
    event.preventDefault();
    if (submitting.current) return;
    if (!form.auditNote.trim()) {
      setError("Enter an Audit Note before saving.");
      dialogRef.current?.querySelector('[name="auditNote"]')?.focus();
      return;
    }
    if (!remove && !row && (type === "assignments" && (!form.roleId || !form.targetIds.length) || type === "memberships" && (!form.groupIds.length || !form.userIds.length))) {
      setError(type === "assignments" ? "Choose a role and at least one group or user." : "Choose at least one local group and one user.");
      dialogRef.current?.querySelector('.rbac-picker-trigger')?.focus();
      return;
    }
    if (type === "memberships" && !remove && form.groupIds.length * form.userIds.length > 500) {
      setError("Choose at most 500 membership relationships per save."); return;
    }
    submitting.current = true; setBusy(true); setError("");
    const body = rbacFormPayload(type, form, row);
    try {
      if (remove) await apiClient.delete(`/rbac/${type}/${type === "memberships" ? row.group_id : row.id}`, { data: { auditNote: form.auditNote.trim(), version: row.updated_at, userId: row.user_id } });
      else if (row) await apiClient.patch(`/rbac/${type}/${row.id}`, body);
      else await apiClient.post(`/rbac/${type}`, body);
      onSaved(`${title} completed.`);
    } catch (failure) { setError(apiError(failure)); }
    finally { submitting.current = false; setBusy(false); }
  }
  return <dialog ref={dialogRef} className="rbac-dialog" aria-labelledby="rbac-dialog-title" onCancel={e => { e.preventDefault(); if (!busy) onClose(); }}>
    <form onSubmit={save}>
      <header><div><p className="admin-eyebrow">Access maintenance</p><h2 id="rbac-dialog-title">{title}</h2></div><button className="rbac-close" type="button" disabled={busy} aria-label="Close form" onClick={onClose}>×</button></header>
      <div className="rbac-dialog-body">
      {remove ? <p>This removes {row.target_name || row.user_name || row.user_principal_name || "the selected relationship"}. Removing a user override restores any group-derived access. The change is audited.</p> : <>
        {type === "roles" && !row && <label>Role code<input required maxLength={100} pattern="[a-z][a-z0-9_.:-]*" value={form.code} onChange={e => change("code", e.target.value)} placeholder="e.g. operations_lead" /></label>}
        {["roles", "groups"].includes(type) && <>
          <label>Name<input required maxLength={160} value={form.displayName} onChange={e => change("displayName", e.target.value)} /></label>
          <label>Description<textarea maxLength={1000} value={form.description} onChange={e => change("description", e.target.value)} /></label>
          {row && <label className="rbac-check">
            <input type="checkbox" checked={form.active} onChange={e => change("active", e.target.checked)} aria-describedby={reactivatingRole ? "rbac-role-reactivation" : undefined} />Active
          </label>}
          {reactivatingRole && <p id="rbac-role-reactivation" className="admin-notice admin-notice--warning" role="status">
            Reactivating this role makes its current group and individual grants apply again. Current individual denials will also apply again.
          </p>}
          {canSetWorkflowTaskRole(type, row?.code ?? form.code) && <>
            <label className="rbac-check">
              <input type="checkbox" checked={form.workflowTaskRole} onChange={e => change("workflowTaskRole", e.target.checked)} aria-describedby="rbac-workflow-task-role-help" />Workflow task role
            </label>
            <p id="rbac-workflow-task-role-help" className="rbac-muted">Can be required on workflow tasks completed in external applications</p>
          </>}
        </>}
        {type === "users" && <div className="admin-notice">{label(row)}<br />{form.suspended ? "Suspension blocks all local RBAC access. Entra membership remains unchanged." : "Restoring access removes the local suspension. Entra account status and grants still apply."}</div>}
        {type === "memberships" && <><Picker multiple apiClient={apiClient} type="groups" title="Local groups" localOnly value={form.groupIds} selectedLabel={preset.groupLabel} onChange={ids => change("groupIds", ids)} root={root} /><Picker multiple apiClient={apiClient} type="users" title="Users" value={form.userIds} selectedLabel={preset.userLabel} onChange={ids => change("userIds", ids)} root={root} /><p className="rbac-muted">Each selected user will be added to every selected local group. {form.groupIds.length * form.userIds.length} memberships selected.</p></>}
        {type === "assignments" && <>
          {!row ? <><Picker apiClient={apiClient} type="roles" title="Role" value={form.roleId} onChange={id => change("roleId", id)} root={root} />
            <label>Assign to<select value={form.targetType} onChange={e => setForm(old => ({ ...old, targetType: e.target.value, targetIds: [], effect: "GRANT" }))}><option value="GROUP">Groups</option><option value="USER">Individual users</option></select></label>
            <Picker multiple key={form.targetType} apiClient={apiClient} type={form.targetType === "GROUP" ? "groups" : "users"} title={form.targetType === "GROUP" ? "Groups" : "Users"} value={form.targetIds} selectedLabel={form.targetType === "GROUP" ? preset.groupLabel : preset.userLabel} onChange={ids => change("targetIds", ids)} root={root} /></> : <div className="admin-notice">{row.role_code} → {row.target_name} ({row.target_type.toLowerCase()})</div>}
          <label>Effect<select value={form.effect} onChange={e => change("effect", e.target.value)}><option value="GRANT">Grant role</option>{(row ? row.target_type === "USER" : form.targetType === "USER") && <option value="DENY">Deny role for this user</option>}</select></label>
          {form.effect === "DENY" && <p className="rbac-hint">An individual denial wins over all group grants for this role.</p>}
          <label>Expiry in Singapore time (optional)<input type="datetime-local" value={form.expiresAt} onChange={e => change("expiresAt", e.target.value)} /></label>
        </>}
      </>}
      <label>Audit Note<textarea name="auditNote" required maxLength={500} value={form.auditNote} onChange={e => change("auditNote", e.target.value)} placeholder="Explain this access change" /></label>
      {error && <div className="admin-error" role="alert">{error}</div>}
      </div>
      <footer><button className="admin-button" type="button" disabled={busy} onClick={onClose}>Cancel</button><button className={`admin-button ${remove || type === "users" && form.suspended ? "rbac-danger" : "admin-button--primary"}`} disabled={busy} aria-busy={busy}>{busy ? "Saving…" : remove ? "Remove" : reactivatingRole ? "Reactivate role" : "Save changes"}</button></footer>
    </form>
  </dialog>;
}
