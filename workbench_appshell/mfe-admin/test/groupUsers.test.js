import test from "node:test";
import assert from "node:assert/strict";
import { groupIdFromPath, loadGroupUsers, selectUsers } from "../src/groupDirectory.js";

const groupId = "11111111-1111-4111-8111-111111111111";
const userId = "22222222-2222-4222-8222-222222222222";
const childId = "33333333-3333-4333-8333-333333333333";
const user = { id: userId, displayName: "Fixture User", mail: "fixture@example.test", userPrincipalName: "fixture@example.test" };
const data = () => ({ source: "microsoft-graph", membership: "direct", tenantId: groupId,
  group: { id: groupId, displayName: "Fixture group" }, items: [user], total: 1,
  groups: [{ id: childId, displayName: "Nested fixture" }], groupCount: 1,
  limitedProfileCount: 0, fetchedAt: "2026-10-13T00:00:00Z", cacheExpiresAt: "2026-10-13T00:05:00Z", cached: false });

test("group detail routes use UUIDs, not group names or arbitrary query paths", () => {
  assert.equal(groupIdFromPath(`/admin/access/groups/${groupId}`), groupId);
  assert.equal(groupIdFromPath(`/admin/access/groups/${groupId}/`), groupId);
  for (const path of ["/admin/access", "/admin/access/groups/invalid", "/admin/access/groups/../users", `/admin/access/groups/${groupId}/other`]) assert.equal(groupIdFromPath(path), null);
});

test("group users use the injected client, selected group and cancellation", async () => {
  const signal = new AbortController().signal;
  const directory = await loadGroupUsers({ get: async (path, options) => {
    assert.equal(path, `/entra/groups/${groupId}/users`); assert.equal(options.signal, signal); return { data: data() };
  } }, groupId, signal);
  assert.equal(directory.total, 1); assert.equal(directory.groupCount, 1);
  assert.notEqual(directory.items[0], user);
});

test("invalid IDs never reach the API and malformed/cross-group/partial responses are rejected", async () => {
  await assert.rejects(loadGroupUsers({ get: () => assert.fail("No request permitted") }, "invalid"), error => error.code === "GRAPH_GROUP_ID_INVALID");
  for (const response of [null, { ...data(), group: { id: childId } }, { ...data(), group: { id: 1 } },
    { ...data(), total: 2 }, { ...data(), membership: "transitive" }, { ...data(), groupCount: 0 },
    { ...data(), items: [user, user], total: 2 }, { ...data(), groups: [{ id: "bad" }] },
    { ...data(), items: [{ ...user, mail: 1 }] }, { ...data(), limitedProfileCount: 5 }]) {
    await assert.rejects(loadGroupUsers({ get: async () => ({ data: response }) }, groupId), error => error.code === "GROUP_USERS_INVALID");
  }
});

test("limited profile access preserves real IDs and counts instead of hiding users", async () => {
  const response = { ...data(), items: [{ id: userId, displayName: null, mail: null, userPrincipalName: null }], limitedProfileCount: 1 };
  const result = await loadGroupUsers({ get: async () => ({ data: response }) }, groupId);
  assert.equal(result.items.length, 1); assert.equal(result.items[0].id, userId); assert.equal(result.limitedProfileCount, 1);
});

test("users can be searched by name, sign-in, mail or ID without mutating the source", () => {
  for (const search of ["fixture user", "FIXTURE@EXAMPLE.TEST", "22222222"]) assert.deepEqual(selectUsers([user], search), [user]);
  assert.deepEqual(selectUsers([user], "no-match"), []);
  assert.deepEqual(selectUsers([{ id: userId, displayName: null, mail: null, userPrincipalName: null }]), [{ id: userId, displayName: null, mail: null, userPrincipalName: null }]);
});
