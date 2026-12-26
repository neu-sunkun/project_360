import test from "node:test";
import assert from "node:assert/strict";
import { directoryError, formatDirectoryTime, groupKind, loadGroupDirectory, selectGroups } from "../src/groupDirectory.js";

const id = "11111111-1111-4111-8111-111111111111";
const group = { id, displayName: "Workbench Supervisors", securityEnabled: true, mailEnabled: false, groupTypes: [] };
const catalogue = () => ({ source: "microsoft-graph", items: [group], total: 1, tenantId: id,
  fetchedAt: "2026-10-13T00:00:00Z", cacheExpiresAt: "2026-10-13T00:05:00Z", cached: false });

test("directory uses only the injected authenticated Graph endpoint and forwards cancellation", async () => {
  const signal = new AbortController().signal;
  const source = catalogue();
  const data = await loadGroupDirectory({ get: async (url, options) => {
    assert.equal(url, "/entra/groups"); assert.equal(options.signal, signal); return { data: source };
  } }, signal);
  assert.equal(data.total, 1);
  assert.notEqual(data.items, source.items);
  assert.notEqual(data.items[0].groupTypes, source.items[0].groupTypes);
});

test("complete empty directories are valid, not configuration failures", async () => {
  const data = await loadGroupDirectory({ get: async () => ({ data: { ...catalogue(), items: [], total: 0 } }) });
  assert.deepEqual(data.items, []);
});

test("partial, duplicate or malformed directories are rejected before display", async () => {
  for (const data of [null, { ...catalogue(), total: 2 }, { ...catalogue(), source: "unknown" },
    { ...catalogue(), fetchedAt: "invalid" }, { ...catalogue(), cached: "true" },
    { ...catalogue(), items: [group, group], total: 2 },
    { ...catalogue(), items: [{ ...group, id: "invalid" }] },
    { ...catalogue(), items: [{ ...group, securityEnabled: "true" }] },
    { ...catalogue(), items: [{ ...group, groupTypes: [1] }] }]) {
    await assert.rejects(loadGroupDirectory({ get: async () => ({ data }) }), error => error.code === "GROUP_DIRECTORY_INVALID");
  }
});

test("filtering covers names and hidden-in-name Object IDs, sorts without mutating the catalogue", () => {
  const other = { ...group, id: "22222222-2222-4222-8222-222222222222", displayName: "Accounts Team" };
  const input = [group, other];
  assert.deepEqual(selectGroups(input).map(g => g.displayName), ["Accounts Team", "Workbench Supervisors"]);
  assert.deepEqual(selectGroups(input, " SUPERVISOR ").map(g => g.id), [id]);
  assert.deepEqual(selectGroups(input, "22222222").map(g => g.id), [other.id]);
  assert.deepEqual(selectGroups(input, "", "all", true).map(g => g.id), [id, other.id]);
  assert.equal(input[0], group);
});

test("group type filters distinguish Microsoft 365, security, distribution and other groups", () => {
  const unified = { ...group, groupTypes: ["Unified"] };
  const distribution = { ...group, securityEnabled: false, mailEnabled: true };
  const other = { ...group, securityEnabled: null, mailEnabled: null };
  assert.equal(groupKind(unified), "microsoft365");
  assert.equal(groupKind(group), "security");
  assert.equal(groupKind(distribution), "distribution");
  assert.equal(groupKind(other), "other");
  assert.deepEqual(selectGroups([group, unified, distribution, other], "", "security"), [group]);
});

test("errors never expose raw Graph, token or account details", () => {
  const secret = "private-credential-fixture";
  for (const error of [{ response: { status: 403, data: secret } },
    { response: { status: 503, data: { code: "GRAPH_PERMISSION_DENIED", error: secret } } },
    { response: { data: { code: secret, error: secret } } }, new Error(secret)]) {
    assert.equal(directoryError(error).includes(secret), false);
  }
  assert.match(directoryError({ response: { data: { code: "GRAPH_RESULT_LIMIT" } } }), /No partial list/);
  assert.match(directoryError({ response: { data: { code: "GRAPH_NOT_CONFIGURED" } } }), /backend/);
});

test("directory timestamps use Singapore time, not the browser timezone", () => {
  assert.match(formatDirectoryTime("2026-10-13T00:00:00Z"), /8:00.*GMT\+8/);
});
