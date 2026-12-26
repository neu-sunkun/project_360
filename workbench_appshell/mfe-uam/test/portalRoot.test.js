import test from "node:test";
import assert from "node:assert/strict";
import { createPortalRoot, HOST_TOKEN_PATH } from "../src/portalRoot.js";

function fakeDocument() {
  return {
    createElement(tagName) {
      const listeners = new Map();
      return {
        tagName, attributes: {}, style: {}, textContent: "", hostToken: undefined, parent: null,
        setAttribute(name, value) { this.attributes[name] = String(value); },
        addEventListener(type, listener) { listeners.set(type, [...(listeners.get(type) || []), listener]); },
        dispatch(type, detail) { for (const listener of listeners.get(type) || []) listener({ type, detail }); },
        remove() { this.parent?.children.splice(this.parent.children.indexOf(this), 1); this.parent = null; },
      };
    },
  };
}

function fakeContainer() {
  return { children: [], append(child) { child.parent = this; this.children.push(child); } };
}

function tokenClient(...responses) {
  const calls = [];
  return {
    calls,
    post: async path => {
      calls.push(path);
      const next = responses.shift();
      if (next instanceof Error) throw next;
      return { data: next };
    },
  };
}

const settle = () => new Promise(resolve => setImmediate(resolve));
const token = (value, apiBase = "http://uam.test/uam/v1") => ({ token: value, expiresIn: 60, apiBase });

test("mounts an embedded portal configured from the first host token", async () => {
  const container = fakeContainer();
  const apiClient = tokenClient(token("t1"));
  createPortalRoot(container, { document: fakeDocument(), tagName: "uam-customer-portal" }).render({ apiClient });
  await settle();
  const [element] = container.children;
  assert.equal(element.tagName, "uam-customer-portal");
  assert.deepEqual(element.attributes, { "auth-mode": "embedded", locale: "en-SG", "api-base": "http://uam.test/uam/v1" });
  element.dispatch("uam:host-token-requested", { reasonCode: "INITIAL" });
  await settle();
  assert.equal(element.hostToken, "t1");
  assert.deepEqual(apiClient.calls, [HOST_TOKEN_PATH]);
});

test("every later request gets a fresh one-time token", async () => {
  const container = fakeContainer();
  const apiClient = tokenClient(token("t1"), token("t2"), token("t3"));
  createPortalRoot(container, { document: fakeDocument() }).render({ apiClient });
  await settle();
  const [element] = container.children;
  element.dispatch("uam:host-token-requested", { reasonCode: "INITIAL" });
  await settle();
  element.dispatch("uam:host-token-requested", { reasonCode: "ACCESS_TOKEN_EXPIRED" });
  await settle();
  assert.equal(element.hostToken, "t2");
  element.dispatch("uam:host-token-requested", { reasonCode: "MANUAL_RETRY" });
  await settle();
  assert.equal(element.hostToken, "t3");
  assert.deepEqual(apiClient.calls, [HOST_TOKEN_PATH, HOST_TOKEN_PATH, HOST_TOKEN_PATH]);
});

test("unmount removes the portal and stops answering it", async () => {
  const container = fakeContainer();
  const apiClient = tokenClient(token("t1"), token("t2"));
  const root = createPortalRoot(container, { document: fakeDocument() });
  root.render({ apiClient });
  await settle();
  const [element] = container.children;
  root.unmount();
  assert.equal(container.children.length, 0);
  element.dispatch("uam:host-token-requested", { reasonCode: "INITIAL" });
  await settle();
  assert.equal(element.hostToken, undefined);
});

test("a token that arrives after unmount never creates the portal", async () => {
  const container = fakeContainer();
  let release;
  const apiClient = { post: () => new Promise(resolve => { release = resolve; }) };
  const root = createPortalRoot(container, { document: fakeDocument() });
  root.render({ apiClient });
  root.unmount();
  release({ data: token("t1") });
  await settle();
  assert.equal(container.children.length, 0);
});

test("a refused token shows an access message instead of the portal", async () => {
  const container = fakeContainer();
  const refused = Object.assign(new Error("Forbidden"), { response: { status: 403 } });
  createPortalRoot(container, { document: fakeDocument() }).render({ apiClient: tokenClient(refused) });
  await settle();
  const [notice] = container.children;
  assert.equal(notice.tagName, "p");
  assert.equal(notice.attributes.role, "alert");
  assert.match(notice.textContent, /do not have access/);
});

test("an unavailable or malformed token response shows a neutral message", async () => {
  for (const response of [Object.assign(new Error("Unavailable"), { response: { status: 503 } }), { token: 1 }]) {
    const container = fakeContainer();
    createPortalRoot(container, { document: fakeDocument() }).render({ apiClient: tokenClient(response) });
    await settle();
    assert.match(container.children[0].textContent, /unavailable/);
  }
});
