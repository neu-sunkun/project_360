export const privilegedRoles = new Set(["admin", "superadmin"]);
export const tabs = ["Overview", "Users", "Groups", "Roles", "Memberships", "Assignments", "Module Access", "Audit"];
export function formatTime(value) {
  if (!value) return "Not recorded";
  const date = new Date(value);
  return Number.isNaN(date.getTime()) ? "Unavailable" : new Intl.DateTimeFormat("en-SG", {
    timeZone: "Asia/Singapore", day: "2-digit", month: "short", year: "numeric", hour: "2-digit", minute: "2-digit", hour12: false,
  }).format(date) + " SGT";
}
export function localExpiry(value) {
  if (!value) return "";
  const parts = new Intl.DateTimeFormat("en-CA", { timeZone: "Asia/Singapore", year: "numeric", month: "2-digit", day: "2-digit", hour: "2-digit", minute: "2-digit", hourCycle: "h23" }).formatToParts(new Date(value));
  const field = name => parts.find(p => p.type === name)?.value;
  return `${field("year")}-${field("month")}-${field("day")}T${field("hour")}:${field("minute")}`;
}
export function expiryPayload(value) { return value ? value + ":00+08:00" : null; }
export function canSetWorkflowTaskRole(type, code) {
  return type === "roles" && !privilegedRoles.has(code.trim().toLowerCase());
}
export function rbacFormPayload(type, form, row) {
  const { workflowTaskRole, ...fields } = form;
  const body = { ...fields, auditNote: form.auditNote.trim(), expiresAt: expiryPayload(form.expiresAt), version: row?.updated_at };
  if (canSetWorkflowTaskRole(type, row?.code ?? form.code)) body.workflowTaskRole = workflowTaskRole;
  return body;
}
export function apiError(error) {
  const status = error?.response?.status;
  if (status === 401) return "Your session has expired. Sign in again.";
  if (status === 403) return error.response.data?.error || "You do not have permission for this operation.";
  if (status === 400 || status === 409) return error.response.data?.error || "Refresh the record and check your changes.";
  if (status === 404) return "This record is no longer available. Refresh the list.";
  if (status === 503) return "RBAC data is unavailable. Check the database connection and retry.";
  return "The result could not be confirmed. Refresh the list before trying again.";
}
export function label(item) { return item.display_name || item.user_principal_name || item.code || item.entra_object_id || item.id; }
export function assignmentPeriod(row, now = Date.now()) {
  if (row.expires_at && new Date(row.expires_at).getTime() <= now) return "Expired";
  if (new Date(row.valid_from).getTime() > now) return "Scheduled";
  return "Current";
}
