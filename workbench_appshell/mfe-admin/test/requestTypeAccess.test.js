import assert from "node:assert/strict";
import { mkdtemp, rm, rmdir, writeFile } from "node:fs/promises";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { after, before, test } from "node:test";
import { pathToFileURL } from "node:url";
import { JSDOM } from "jsdom";
import { build } from "vite";

const dom = new JSDOM("<!doctype html><div id='mount'></div>", { url: "https://workbench.example.invalid/admin/access" });
const container = dom.window.document.querySelector("#mount");
const role = { id: "role-id", code: "reviewer", display_name: "Reviewer", is_active: true };
const grantPath = "/rbac/request-type-access";
const cataloguePath = "/services/workflow-platform-cases/api/v1/request-types";
const defaultTypes = [
  { code: "PIF_ORDER", name: "PIF order" },
  { code: "SECOND", name: "Second type" },
  { code: "THIRD", name: "Third type" },
];
let remote;
let bundleDir;

before(async () => {
  for (const name of ["window", "document", "navigator", "HTMLElement", "Element", "Node"]) {
    Object.defineProperty(globalThis, name, { configurable: true, value: dom.window[name] });
  }
  dom.window.HTMLDialogElement.prototype.showModal = function () { this.open = true; };
  dom.window.HTMLDialogElement.prototype.close = function () { this.open = false; };
  const [{ output }] = await build({ logLevel: "silent", build: { write: false } });
  const { code } = output.find(item => item.isEntry);
  bundleDir = await mkdtemp(join(tmpdir(), "request-type-access-"));
  const bundle = join(bundleDir, "admin.mjs");
  await writeFile(bundle, code);
  remote = await import(pathToFileURL(bundle).href);
});

after(async () => {
  dom.window.close();
  if (bundleDir) {
    await rm(join(bundleDir, "admin.mjs"), { force: true });
    await rmdir(bundleDir);
  }
});

async function until(read) {
  const deadline = Date.now() + 5000;
  let result;
  while (!(result = read()) && Date.now() < deadline) await new Promise(resolve => setTimeout(resolve, 10));
  assert.ok(result, "Expected UI state did not appear");
  return result;
}

const dialog = () => container.querySelector("dialog[open]");
const button = name => [...container.querySelectorAll("button")].find(element => element.textContent.trim() === name);
const saveButton = () => [...(dialog()?.querySelectorAll("button[type='submit']") || [])][0];
const row = code => dialog()?.querySelector(`.rta-row[data-code="${code}"]`);
const radio = (code, value) => row(code)?.querySelector(`input[type="radio"][value="${value}"]`);
const checkedRadioValue = code => row(code)?.querySelector('input[type="radio"]:checked')?.value;
const rowCheckbox = code => row(code)?.querySelector('input[type="checkbox"]');
const groupToggle = key => dialog()?.querySelector(`[data-group-toggle="${key}"]`);
const groupList = key => dialog()?.querySelector(`#rta-group-list-${key}`);
const filterPill = key => dialog()?.querySelector(`.rta-filter-pill[data-filter="${key}"]`);
const alert = () => dialog()?.querySelector('[role="alert"]')?.textContent;

function clickRadio(code, value) {
  const input = radio(code, value);
  assert.ok(input, `Missing radio ${code}=${value}`);
  input.click();
}

function setValue(element, value) {
  const prototype = Object.getPrototypeOf(element);
  Object.getOwnPropertyDescriptor(prototype, "value").set.call(element, value);
  element.dispatchEvent(new dom.window.Event(element.tagName === "SELECT" ? "change" : "input", { bubbles: true }));
}

async function open(t, { canManage = true, listFails = false, conflict = false, grants = { PIF_ORDER: "READ" }, types = defaultTypes } = {}) {
  const patches = [];
  const apiClient = {
    async get(url) {
      if (url === "/rbac/dashboard") return { data: { metrics: {}, roleDistribution: [], recentChanges: [], sync: { is_fresh: true }, capabilities: { managePrivileged: true } } };
      if (url === "/rbac/roles") return { data: { items: [role], total: 1 } };
      if (url === grantPath) return { data: { canManage, roles: [{ ...role, grants, version: "original" }] } };
      assert.equal(url, cataloguePath);
      if (listFails) throw { response: { status: 403, data: { code: "MODULE_ACCESS_DENIED" } } };
      return { data: types };
    },
    async patch(url, body) {
      patches.push({ url, body });
      if (conflict) throw { response: { status: 409 } };
      return { data: { saved: true } };
    },
    post() { assert.fail("Unexpected POST"); },
    put() { assert.fail("Unexpected PUT"); },
    delete() { assert.fail("Unexpected DELETE"); },
  };
  remote.mount(container, { apiClient, roles: ["superadmin"], pathname: "/admin/access", navigate() {} });
  t.after(() => remote.unmount(container));
  (await until(() => button("Roles"))).click();
  (await until(() => button("Request types"))).click();
  await until(dialog);
  return patches;
}

test("loads request types grouped by current level with matching filter pill counts", async t => {
  await open(t);
  await until(() => row("PIF_ORDER"));
  assert.equal(groupToggle("granted")?.textContent, "Granted (1)");
  assert.equal(groupToggle("not-granted")?.textContent, "Not Granted (2)");
  assert.equal(filterPill("granted")?.textContent.trim(), "Granted 1");
  assert.equal(filterPill("none")?.textContent.trim(), "Not Granted 2");
  assert.match(row("PIF_ORDER").querySelector("fieldset legend").textContent, /Permission for PIF order \(PIF_ORDER\)/);
  assert.deepEqual([...row("PIF_ORDER").querySelectorAll(".rta-seg-text")].map(s => s.textContent), ["None", "Read", "Read & Write"]);
  assert.equal(checkedRadioValue("PIF_ORDER"), "READ");
  assert.equal(checkedRadioValue("SECOND"), "");
  assert.equal(saveButton().disabled, true);
});

test("moves rows between Granted and Not Granted on None <-> Read/Write while keeping Read <-> Write in Granted", async t => {
  await open(t);
  await until(() => row("PIF_ORDER"));

  // Read -> Write stays in Granted
  clickRadio("PIF_ORDER", "WRITE");
  await until(() => checkedRadioValue("PIF_ORDER") === "WRITE");
  assert.ok(groupList("granted").contains(row("PIF_ORDER")));
  assert.equal(groupToggle("granted")?.textContent, "Granted (1)");
  assert.equal(groupToggle("not-granted")?.textContent, "Not Granted (2)");

  // None -> Read moves SECOND into Granted
  clickRadio("SECOND", "READ");
  await until(() => groupList("granted").contains(row("SECOND")));
  assert.equal(groupToggle("granted")?.textContent, "Granted (2)");
  assert.equal(groupToggle("not-granted")?.textContent, "Not Granted (1)");
  assert.equal(filterPill("granted")?.textContent.trim(), "Granted 2");
  assert.equal(filterPill("none")?.textContent.trim(), "Not Granted 1");

  // Read -> None moves SECOND back to Not Granted
  clickRadio("SECOND", "");
  await until(() => groupList("not-granted").contains(row("SECOND")));
  assert.equal(groupToggle("granted")?.textContent, "Granted (1)");
  assert.equal(groupToggle("not-granted")?.textContent, "Not Granted (2)");
});

test("Save stays disabled when net change is zero after revert, Undo, or Reset all", async t => {
  await open(t);
  await until(() => row("PIF_ORDER"));
  assert.equal(saveButton().disabled, true);

  // Change and revert via per-row button
  clickRadio("PIF_ORDER", "WRITE");
  await until(() => !saveButton().disabled);
  row("PIF_ORDER").querySelector(".rta-revert-btn").click();
  await until(() => saveButton().disabled);

  // Change via bulk then Undo
  rowCheckbox("SECOND").click();
  (await until(() => button("Read"))).click();
  await until(() => !saveButton().disabled);
  (await until(() => button("Undo"))).click();
  await until(() => saveButton().disabled);

  // Change then Reset all
  clickRadio("THIRD", "READ");
  await until(() => !saveButton().disabled);
  button("Reset all").click();
  await until(() => saveButton().disabled);
});

test("bulk select-all skips collapsed groups, clears selection, and Undo restores levels with selection empty", async t => {
  await open(t);
  await until(() => row("PIF_ORDER"));

  // Collapse Granted (1 row), select all visible (only 2 rows in Not Granted)
  groupToggle("granted").click();
  await until(() => groupToggle("granted").getAttribute("aria-expanded") === "false");
  dialog().querySelector('.rta-master-check-label input[type="checkbox"]').click();
  await until(() => dialog().textContent.includes("2 selected"));

  button("Read & Write").click();
  await until(() => dialog().querySelector(".rta-undo-strip"));

  // Selection cleared and sub-bar returned to idle
  assert.equal(dialog().querySelectorAll('.rta-row input[type="checkbox"]:checked').length, 0);
  assert.equal(dialog().querySelector('.rta-master-check-label input[type="checkbox"]').checked, false);
  // Granted stayed collapsed with updated count + edited badge; PIF_ORDER stayed READ
  assert.equal(groupToggle("granted").getAttribute("aria-expanded"), "false");
  assert.match(groupToggle("granted").textContent, /Granted \(3\)/);
  assert.match(groupToggle("granted").textContent, /· 2 edited/);

  button("Undo").click();
  await until(() => checkedRadioValue("SECOND") === "");
  assert.equal(dialog().querySelectorAll('.rta-row input[type="checkbox"]:checked').length, 0);
  assert.match(groupToggle("granted").textContent, /Granted \(1\)/);
  groupToggle("granted").click();
  await until(() => checkedRadioValue("PIF_ORDER") === "READ");
});

test("requires Audit Note and saves changed grants with version and trimmed Audit Note", async t => {
  const patches = await open(t);
  await until(() => row("PIF_ORDER"));
  clickRadio("PIF_ORDER", "WRITE");

  // Missing Audit Note blocks save
  saveButton().click();
  assert.match(await until(alert), /Enter an Audit Note before saving/);
  assert.equal(patches.length, 0);

  const textarea = dialog().querySelector("textarea");
  assert.equal(textarea.required, true);
  setValue(textarea, "  Request coverage  ");
  saveButton().click();
  await until(() => container.textContent.includes("Request type access updated for Reviewer."));
  assert.deepEqual(patches, [{ url: grantPath + "/reviewer", body: { grants: { PIF_ORDER: "WRITE" }, version: "original", auditNote: "Request coverage" } }]);
});

test("shows a version conflict and preserves the draft without a stale retry", async t => {
  const patches = await open(t, { conflict: true });
  await until(() => row("PIF_ORDER"));
  clickRadio("PIF_ORDER", "WRITE");
  setValue(dialog().querySelector("textarea"), "Concurrent change");
  saveButton().click();
  assert.match(await until(alert), /Request type access changed.*reopen/i);
  assert.equal(checkedRadioValue("PIF_ORDER"), "WRITE");
  assert.equal(dialog().querySelector("textarea").value, "Concurrent change");
  assert.equal(saveButton().disabled, true);
  assert.equal(patches.length, 1);
});

test("allows an admin to review assignments read-only and hides edit controls", async t => {
  const patches = await open(t, { canManage: false });
  await until(() => row("PIF_ORDER"));
  assert.equal(checkedRadioValue("PIF_ORDER"), "READ");
  assert.equal(radio("PIF_ORDER", "WRITE").disabled, true);
  assert.equal(rowCheckbox("PIF_ORDER"), null);
  assert.equal(filterPill("modified"), null);
  assert.equal(saveButton(), undefined);
  assert.equal(dialog().querySelector("textarea"), null);
  const readonlyNotices = dialog().textContent.match(/Only a superadmin can change request type access\./g) || [];
  assert.equal(readonlyNotices.length, 1);
  assert.equal(button("Close") !== undefined, true);
  assert.deepEqual(patches, []);
});

test("shows a neutral read-only list without false unknown/empty labels when catalogue fails to load", async t => {
  const patches = await open(t, { listFails: true });
  assert.match(await until(alert), /Could not load request types/);
  assert.match(dialog().textContent, /PIF_ORDER/);
  assert.doesNotMatch(dialog().textContent, /Removed from catalogue|Not in catalogue|No request types are available/);
  assert.equal(filterPill("unknown"), null);
  assert.equal(radio("PIF_ORDER", "WRITE").disabled, true);
  assert.equal(saveButton().disabled, true);
  assert.deepEqual(patches, []);
});

test("shows no empty-catalogue message when catalogue fails to load with zero saved grants", async t => {
  const patches = await open(t, { listFails: true, grants: {} });
  assert.match(await until(alert), /Could not load request types/);
  assert.doesNotMatch(dialog().textContent, /No request types are available|Removed from catalogue/);
  assert.equal(saveButton().disabled, true);
  assert.deepEqual(patches, []);
});

test("pressing Enter in search input does not submit the form or call PATCH", async t => {
  const patches = await open(t);
  await until(() => row("PIF_ORDER"));
  clickRadio("PIF_ORDER", "WRITE");
  setValue(dialog().querySelector("textarea"), "Valid note");
  const searchBox = dialog().querySelector('input[type="search"]');
  const enterEvent = new dom.window.KeyboardEvent("keydown", { key: "Enter", bubbles: true, cancelable: true });
  searchBox.dispatchEvent(enterEvent);
  assert.equal(enterEvent.defaultPrevented, true);
  await new Promise(resolve => setTimeout(resolve, 30));
  assert.equal(patches.length, 0);
  assert.ok(dialog());
});

test("drops selections hidden by search/filter and skips Undo strip on no-op bulk actions", async t => {
  await open(t);
  await until(() => row("SECOND"));

  rowCheckbox("SECOND").click();
  rowCheckbox("THIRD").click();
  await until(() => dialog().textContent.includes("2 selected"));

  // Filtering via search to SECOND drops THIRD from selection immediately
  const searchBox = dialog().querySelector('input[type="search"]');
  setValue(searchBox, "SECOND");
  await until(() => dialog().textContent.includes("1 selected"));

  // Bulk Read applies only to SECOND; THIRD stays None and is not resurrected on clear
  button("Read").click();
  await until(() => dialog().querySelector(".rta-undo-strip"));
  setValue(searchBox, "");
  await until(() => row("THIRD"));
  assert.equal(checkedRadioValue("SECOND"), "READ");
  assert.equal(checkedRadioValue("THIRD"), "");
  assert.equal(dialog().querySelectorAll('.rta-row input[type="checkbox"]:checked').length, 0);

  // No-op bulk action (setting THIRD to None when already None) shows no Undo strip
  rowCheckbox("THIRD").click();
  await until(() => dialog().textContent.includes("1 selected"));
  button("None").click();
  await until(() => dialog().querySelectorAll('.rta-row input[type="checkbox"]:checked').length === 0);
  assert.equal(dialog().querySelector(".rta-undo-strip"), null);
});

test("Reset all moves focus to the Undo button in the strip", async t => {
  await open(t);
  await until(() => row("PIF_ORDER"));
  clickRadio("PIF_ORDER", "WRITE");
  await until(() => button("Reset all"));
  button("Reset all").click();
  const undoBtn = await until(() => dialog().querySelector(".rta-undo-btn"));
  assert.equal(dom.window.document.activeElement, undoBtn);
});

test("pins unknown granted codes first with limited levels and removes them with an empty grants object", async t => {
  const patches = await open(t, { grants: { RETIRED: "WRITE" } });
  await until(() => row("RETIRED"));
  const toggles = [...dialog().querySelectorAll("[data-group-toggle]")];
  assert.equal(toggles[0].dataset.groupToggle, "unknown");
  assert.match(toggles[0].textContent, /Removed from catalogue \(1\)/);
  assert.equal(checkedRadioValue("RETIRED"), "WRITE");
  assert.equal(radio("RETIRED", "READ").disabled, true);
  assert.equal(radio("RETIRED", "").disabled, false);

  clickRadio("RETIRED", "");
  setValue(dialog().querySelector("textarea"), "Remove retired type");
  saveButton().click();
  await until(() => !dialog());
  assert.deepEqual(patches[0]?.body.grants, {});
});
