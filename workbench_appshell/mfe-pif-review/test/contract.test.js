import test from "node:test";
import assert from "node:assert/strict";
import { readFileSync, readdirSync } from "node:fs";
import { join, dirname, resolve } from "node:path";
import { fileURLToPath } from "node:url";
import { contractVersion, createMfeLifecycle, createScopedApiClient, isAllowedApiPath, validateMountProps } from "../src/contracts.js";
import { INTAKE_PATH } from "../src/view.js";

const root = fileURLToPath(new URL("../", import.meta.url));
const definition = JSON.parse(readFileSync(join(root, "mfe.config.json"), "utf8"));
function client(call = async () => ({ data: {} })) {
  return Object.fromEntries(["get", "post", "put", "patch", "delete"].map(method => [method, call]));
}
const props = () => ({ apiClient: client(), roles: ["sup"], pathname: definition.basePath, navigate() {} });

test("package identity and shell contract are defined locally", () => {
  const pkg = JSON.parse(readFileSync(join(root, "package.json"), "utf8"));
  assert.equal(pkg.name, definition.name);
  assert.equal(definition.contractVersion, contractVersion);
  assert.ok(definition.moduleKey && definition.basePath.startsWith("/"));
  assert.ok(definition.apiPrefixes.length);
});

test("mount validates capabilities, route ownership and copies roles", () => {
  const supplied = props();
  const normalized = validateMountProps(supplied, definition);
  assert.notEqual(normalized.roles, supplied.roles);
  assert.ok(Object.isFrozen(normalized.roles));
  assert.throws(() => validateMountProps({ ...supplied, roles: ["sup", 1] }, definition));
  assert.throws(() => validateMountProps({ ...supplied, pathname: definition.basePath + "-other" }, definition));
  assert.throws(() => validateMountProps({ ...supplied, navigate: undefined }, definition));
  assert.equal(validateMountProps({ ...supplied, pathname: undefined }, definition).pathname, definition.basePath);
});

test("API boundary allows declared routes but rejects absolute and escaping URLs", () => {
  const prefix = definition.apiPrefixes[0];
  assert.ok(isAllowedApiPath(prefix, definition.apiPrefixes));
  assert.ok(isAllowedApiPath(prefix + "/record?size=50", definition.apiPrefixes));
  for (const path of ["https://example.test" + prefix, "//example.test" + prefix,
    prefix + "-other", prefix + "/../auth", prefix + "/%2e%2e/auth", prefix + "/%252e%252e/auth", "/unrelated"]) {
    assert.equal(isAllowedApiPath(path, definition.apiPrefixes), false, path);
  }
});

test("sample email intake reaches the host client within the declared API scope", async () => {
  const calls = [];
  const scoped = createScopedApiClient(client(async (...args) => {
    calls.push(args);
    return { data: { outcome: "ACCEPTED" } };
  }), definition.apiPrefixes);
  const body = new Uint8Array([1, 2, 3]);
  try {
    assert.deepEqual(await scoped.apiClient.post(INTAKE_PATH, body, {
      headers: { "Content-Type": "application/octet-stream" },
    }), { data: { outcome: "ACCEPTED" } });
    assert.equal(calls[0][0], INTAKE_PATH);
    assert.equal(calls[0][1], body);
    assert.equal(calls[0][2].headers["Content-Type"], "application/octet-stream");
    assert.ok(calls[0][2].signal instanceof AbortSignal);
    for (const path of ["/pif-test/extractions", "/pif-test/intake-other/emails", "/pif-test/intake/emails-other"]) {
      await assert.rejects(scoped.apiClient.post(path, body), /outside this module's declared contract/);
    }
    assert.equal(calls.length, 1);
  } finally {
    scoped.dispose();
  }
});

test("HTTP data, options, response and original client are preserved", async () => {
  const calls = [];
  const original = client(async (...args) => { calls.push(args); return { data: { ok: true } }; });
  const scoped = createScopedApiClient(original, definition.apiPrefixes);
  const prefix = definition.apiPrefixes[0];
  const data = { criterion: "fixture" };
  assert.deepEqual(await scoped.apiClient.post(prefix, data, { responseType: "blob", params: { size: 50 } }), { data: { ok: true } });
  assert.equal(calls[0][1], data);
  assert.equal(calls[0][2].responseType, "blob");
  assert.deepEqual(calls[0][2].params, { size: 50 });
  assert.ok(calls[0][2].signal instanceof AbortSignal);
  assert.ok(Object.isFrozen(scoped.apiClient));
  assert.ok(!Object.isFrozen(original));
  await assert.rejects(scoped.apiClient.get("/unrelated"));
  scoped.dispose();
  await assert.rejects(scoped.apiClient.get(prefix), error => error.code === "ERR_CANCELED");
});

test("caller cancellation and module disposal abort outstanding requests", async () => {
  const signals = [];
  const scoped = createScopedApiClient(client(async (_url, config) => {
    signals.push(config.signal);
    return new Promise((resolve, reject) => config.signal.addEventListener("abort", () => reject(new Error("cancelled")), { once: true }));
  }), definition.apiPrefixes);
  const controller = new AbortController();
  const first = scoped.apiClient.get(definition.apiPrefixes[0], { signal: controller.signal });
  const checkFirst = assert.rejects(first);
  controller.abort();
  await checkFirst;
  assert.ok(signals[0].aborted);
  const second = scoped.apiClient.get(definition.apiPrefixes[0]);
  const checkSecond = assert.rejects(second);
  scoped.dispose();
  await checkSecond;
  assert.ok(signals[1].aborted);
});

test("already-cancelled requests never reach the injected client", async () => {
  let calls = 0;
  const scoped = createScopedApiClient(client(async () => { calls++; }), definition.apiPrefixes);
  const controller = new AbortController();
  controller.abort();
  await assert.rejects(scoped.apiClient.get(definition.apiPrefixes[0], { signal: controller.signal }),
    error => error.code === "ERR_CANCELED");
  assert.equal(calls, 0);
  scoped.dispose();
});

test("mount/remount/unmount clean up only the selected instance", async () => {
  let creates = 0, destroys = 0;
  const renders = [];
  const lifecycle = createMfeLifecycle({
    definition, render: value => value,
    createRoot: () => { creates++; return { render: value => renders.push(value), unmount: () => { destroys++; } }; },
  });
  const first = { nodeType: 1 }, second = { nodeType: 1 };
  const navigations = [];
  lifecycle.mount(first, { ...props(), navigate: target => navigations.push(target) });
  renders[0].navigate("/clients/360");
  assert.deepEqual(navigations, ["/clients/360"]);
  lifecycle.mount(second, props());
  assert.equal(creates, 2);
  lifecycle.mount(first, props());
  assert.equal(destroys, 1);
  renders[0].navigate("/clients/master-search");
  assert.deepEqual(navigations, ["/clients/360"], "Replaced module must not navigate");
  await assert.rejects(renders[0].apiClient.get(definition.apiPrefixes[0]));
  await renders[1].apiClient.get(definition.apiPrefixes[0]);
  lifecycle.unmount(first);
  lifecycle.unmount(first);
  assert.equal(destroys, 2);
  lifecycle.unmount(second);
  assert.equal(destroys, 3);
});

test("synchronous render failures do not leak a root or API client", () => {
  let destroys = 0;
  const lifecycle = createMfeLifecycle({ definition, render() { throw new Error("fixture"); },
    createRoot: () => ({ render() {}, unmount() { destroys++; } }) });
  const container = { nodeType: 1 };
  assert.throws(() => lifecycle.mount(container, props()), /fixture/);
  lifecycle.unmount(container);
  assert.equal(destroys, 1);
});

test("frontend source does not import outside its own package or shell React context", () => {
  const src = join(root, "src");
  function inspect(directory) {
    for (const item of readdirSync(directory, { withFileTypes: true })) {
      const file = join(directory, item.name);
      if (item.isDirectory()) inspect(file);
      else if (/\.(js|jsx)$/.test(file)) {
        const source = readFileSync(file, "utf8");
        for (const match of source.matchAll(/(?:from\s*|import\s*\(|require\s*\()\s*["']([^"']+)["']/g)) {
          if (match[1].startsWith(".")) assert.ok(resolve(dirname(file), match[1]).startsWith(root), file + ": " + match[1]);
          else assert.ok(["dompurify", "react", "react-dom/client"].includes(match[1]), file + ": undeclared runtime dependency " + match[1]);
        }
      }
    }
  }
  inspect(src);
});
