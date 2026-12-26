import test from "node:test";
import assert from "node:assert/strict";
import { apiError, assignmentPeriod, canSetWorkflowTaskRole, expiryPayload, formatTime, localExpiry, rbacFormPayload, tabs } from "../src/rbac.js";

test("rolePayloadIncludesWorkflowTaskRole", () => {
  const form = { code: "pif_ops", workflowTaskRole: true, auditNote: " Update role " };
  assert.equal(rbacFormPayload("roles", form).workflowTaskRole, true);
  assert.equal(rbacFormPayload("roles", { ...form, workflowTaskRole: false }, { code: "pif_ops" }).workflowTaskRole, false);
});

test("adminRolesHideWorkflowTaskRole", () => {
  for (const code of ["admin", "superadmin"]) {
    const form = { code, workflowTaskRole: true, auditNote: "Update role" };
    assert.equal(canSetWorkflowTaskRole("roles", code), false);
    assert.equal(Object.hasOwn(rbacFormPayload("roles", form, { code }), "workflowTaskRole"), false);
    assert.equal(Object.hasOwn(rbacFormPayload("roles", form), "workflowTaskRole"), false);
  }
  assert.equal(canSetWorkflowTaskRole("groups", "pif_ops"), false);
  assert.equal(Object.hasOwn(rbacFormPayload("groups", { code: "pif_ops", workflowTaskRole: true, auditNote: "Update group" }), "workflowTaskRole"), false);
});

test("RBAC dates and expiry inputs consistently use Singapore time", () => {
  assert.match(formatTime("2026-10-20T07:03:00Z"), /15:03.*SGT/);
  assert.equal(localExpiry("2026-10-20T07:03:00Z"), "2026-10-20T15:03");
  assert.equal(expiryPayload("2026-10-20T15:03"), "2026-10-20T15:03:00+08:00");
  assert.equal(expiryPayload(""), null);
});
test("assignment validity and uncertain writes are communicated accurately", () => {
  const row = { valid_from: "2026-10-20T00:00:00Z", expires_at: "2026-10-22T00:00:00Z" };
  assert.equal(assignmentPeriod({ ...row, role_is_active: false }, Date.parse("2026-10-21T00:00:00Z")), "Current");
  assert.equal(assignmentPeriod(row, Date.parse("2026-10-23T00:00:00Z")), "Expired");
  assert.equal(assignmentPeriod(row, Date.parse("2026-10-19T00:00:00Z")), "Scheduled");
  assert.match(apiError(new Error("sensitive transport details")), /could not be confirmed/);
  assert.doesNotMatch(apiError(new Error("sensitive transport details")), /sensitive/);
  assert.deepEqual(tabs, ["Overview", "Users", "Groups", "Roles", "Memberships", "Assignments", "Module Access", "Audit"]);
});
