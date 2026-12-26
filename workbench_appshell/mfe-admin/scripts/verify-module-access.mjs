import assert from "node:assert/strict";
import { createHash } from "node:crypto";
import { readFile } from "node:fs/promises";
import { JSDOM } from "jsdom";

const dom = new JSDOM("<!doctype html><div id='mount'></div>", { url: "https://workbench.example.invalid/admin/access", pretendToBeVisual: true });
for (const name of ["window", "document", "navigator", "HTMLElement", "Element", "Node", "MutationObserver", "getComputedStyle", "requestAnimationFrame", "cancelAnimationFrame"])
  Object.defineProperty(globalThis, name, { configurable: true, value: typeof dom.window[name] === "function" && ["getComputedStyle", "requestAnimationFrame", "cancelAnimationFrame"].includes(name) ? dom.window[name].bind(dom.window) : dom.window[name] });
dom.window.HTMLDialogElement.prototype.showModal = function () { this.open = true; };
dom.window.HTMLDialogElement.prototype.close = function () { this.open = false; };
const manifestUrl = process.env.ADMIN_MFE_MANIFEST_URL;
async function servedFile(url) {
  const response = await fetch(url);
  assert.ok(response.ok, `Served asset returned ${response.status}`);
  return Buffer.from(await response.arrayBuffer());
}
const manifest = JSON.parse(manifestUrl
  ? await servedFile(manifestUrl)
  : await readFile(new URL("../dist/manifest.json", import.meta.url), "utf8"));
const bundle = manifestUrl
  ? await servedFile(new URL(manifest.entry, manifestUrl))
  : await readFile(new URL(`../dist/${manifest.entry}`, import.meta.url));
assert.equal(`sha384-${createHash("sha384").update(bundle).digest("base64")}`, manifest.integrity);
const remote = await import(`data:text/javascript;base64,${bundle.toString("base64")}`);
const container = document.getElementById("mount");
const calls = [];
let root = true, reject = false;
const roles = ["superadmin", "reviewer", "maker"].map(code => ({ code, display_name: code[0].toUpperCase() + code.slice(1), is_active: true }));
const tester = { id: "tester-role", code: "tester", display_name: "Tester", is_active: false, assignment_count: 1 };
const sampleAssignment = {
  id: "tester-assignment", role_name: "Tester", role_code: "tester", role_is_active: false,
  target_name: "Sample Group", target_type: "GROUP", effect: "GRANT", valid_from: "2020-01-01T00:00:00Z",
};
let modules = [
  { key: "access", label: "Access Rights", path: "/admin/access", group: "Administration", roles: ["admin", "superadmin"], defaultRoles: ["admin", "superadmin"], protected: true, version: "protected" },
  { key: "private", label: "Private module", path: "/private", group: "Work", roles: ["superadmin"], defaultRoles: ["superadmin"], protected: false, version: "original", customized: false },
];
const apiClient = {
  get: async (url, config) => {
    calls.push({ method: "get", url, config });
    if (url === "/rbac/dashboard") return { data: { metrics: {}, roleDistribution: [], recentChanges: [], sync: { is_fresh: true }, capabilities: { managePrivileged: root } } };
    if (url === "/rbac/assignments") return { data: { items: [sampleAssignment], total: 1 } };
    if (url === "/rbac/roles") return { data: { items: [tester], total: 1 } };
    assert.equal(url, "/rbac/module-access");
    return { data: { canManage: root, roles, items: modules.map(item => ({ ...item, editable: root && !item.protected })) } };
  },
  patch: async (url, body) => {
    assert.equal(url, "/rbac/module-access/private");
    calls.push({ method: "patch", url, body });
    if (reject) throw { response: { status: 409, data: { error: "Module access changed. Refresh before saving" } } };
    modules = modules.map(item => item.key !== "private" ? item : { ...item, roles: body.reset ? item.defaultRoles : body.roles, customized: !body.reset, version: "next" });
    return { data: { saved: true } };
  },
  post() { assert.fail("Unexpected post"); }, put() { assert.fail("Unexpected put"); }, delete() { assert.fail("Unexpected delete"); },
};
async function until(check, label) {
  const deadline = Date.now() + 5000;
  while (!check() && Date.now() < deadline) await new Promise(resolve => setTimeout(resolve, 10));
  assert.ok(check(), label);
}
const button = name => [...container.querySelectorAll("button")].find(element => element.textContent.trim() === name);
function setValue(element, value) {
  const prototype = element.tagName === "SELECT" ? dom.window.HTMLSelectElement.prototype : dom.window.HTMLTextAreaElement.prototype;
  Object.getOwnPropertyDescriptor(prototype, "value").set.call(element, value);
  element.dispatchEvent(new dom.window.Event(element.tagName === "SELECT" ? "change" : "input", { bubbles: true }));
}
function mount() { remote.mount(container, { apiClient, roles: ["superadmin"], pathname: "/admin/access", navigate() {} }); }
async function openTab() { await until(() => button("Module Access"), "Module Access tab exists"); button("Module Access").click(); await until(() => button("Edit access"), "Module rules loaded"); }
try {
  mount();
  await until(() => container.textContent.includes("Current role grants"), "Dashboard labels grants by period");
  button("Assignments").click();
  await until(() => container.textContent.includes("Sample Group"), "Tester assignment loaded");
  const headings = [...container.querySelectorAll("thead th")].map(cell => cell.textContent);
  const cells = [...container.querySelectorAll("tbody tr td")].map(cell => cell.textContent);
  assert.match(cells[headings.indexOf("Role Status")], /Inactive.*Role does not apply/);
  assert.match(cells[headings.indexOf("Assignment Period")], /Current.*No expiry/);
  button("Roles").click();
  await until(() => button("Edit role"), "Roles view loaded");
  button("Edit role").click();
  await until(() => container.querySelector("dialog[open]"), "Role editor opens");
  const roleDialog = container.querySelector("dialog");
  assert.equal(roleDialog.querySelector("#rbac-role-reactivation"), null);
  roleDialog.querySelector('input[type="checkbox"]').click();
  await until(() => button("Reactivate role"), "Reactivation is an explicit action");
  assert.match(roleDialog.querySelector("#rbac-role-reactivation").textContent, /grants apply again.*denials will also apply again/);
  button("Cancel").click();
  await until(() => !container.querySelector("dialog"), "Cancel closes role editor");
  assert.equal(calls.filter(call => call.method === "patch").length, 0);
  console.log("PASS Access Rights: dashboard label, inactive role with current assignment, and reactivation prompt");

  await openTab();
  assert.equal(container.querySelectorAll("button.rbac-link:not(:disabled)").length > 0, true);
  assert.match(container.textContent, /Administrator access retained/);
  button("Edit access").click();await until(() => container.querySelector("dialog[open]"), "Edit dialog opens");
  let dialog = container.querySelector("dialog");
  assert.equal(dialog.querySelector("textarea").required, true);
  dialog.querySelector("form").dispatchEvent(new dom.window.Event("submit", { bubbles: true, cancelable: true }));
  await until(() => dialog.textContent.includes("Enter an Audit Note"), "Blank notes rejected");
  assert.equal(calls.filter(call => call.method === "patch").length, 0);
  setValue(dialog.querySelector("select"), "selected");
  await until(() => dialog.querySelectorAll("input[type=checkbox]").length === 3, "Role checklist shown");
  for (const input of dialog.querySelectorAll("input[type=checkbox]")) if (input.checked) input.click();
  [...dialog.querySelectorAll("label")].find(label => label.textContent.includes("Reviewer")).querySelector("input").click();
  setValue(dialog.querySelector("textarea"), "  Fixture module change  ");
  dialog.querySelector("form").dispatchEvent(new dom.window.Event("submit", { bubbles: true, cancelable: true }));
  await until(() => !container.querySelector("dialog"), "Successful save closes dialog");
  const saved = calls.find(call => call.method === "patch").body;
  assert.deepEqual(saved, { roles: ["reviewer"], reset: false, auditNote: "Fixture module change", version: "original" });
  await until(() => container.textContent.includes("Reviewer"), "Updated roles appear after reload");
  reject = true;button("Edit access").click();await until(() => container.querySelector("dialog"), "Reopen dialog");
  dialog = container.querySelector("dialog");setValue(dialog.querySelector("textarea"), "Keep entered note after conflict");
  dialog.querySelector("form").dispatchEvent(new dom.window.Event("submit", { bubbles: true, cancelable: true }));
  await until(() => dialog.textContent.includes("Refresh before saving"), "Concurrent edit is visible");
  assert.equal(dialog.querySelector("textarea").value, "Keep entered note after conflict");
  button("Cancel").click();await until(() => !container.querySelector("dialog"), "Cancel closes dialog");
  remote.unmount(container);root = false;reject = false;mount();await openTab();
  assert.equal(button("Edit access").disabled, true, "Server capabilities prevent editing despite supplied superadmin prop");
  assert.match(container.textContent, /Only a superadmin can change module access/);
  assert.equal(calls.some(call => call.url === "/rbac/module access"), false);
  console.log("PASS Module Access built artifact: tab, protected module, role selection, mandatory Audit Note, versioned save, conflicts and server capability controls");
} finally { remote.unmount(container);dom.window.close(); }
