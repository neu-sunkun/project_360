import test from "node:test";
import assert from "node:assert/strict";
import { createHash, webcrypto } from "node:crypto";
import { createRemoteLoader, validateManifest, verifyIntegrity } from "../src/modules/remoteLoader.js";

const bytes = new TextEncoder().encode("export function mount() {} export function unmount() {}");
const integrity = "sha384-" + createHash("sha384").update(bytes).digest("base64");
const manifest = { version: "fixture", entry: "mount.fixture.js", integrity, contractVersion: 1, moduleKey: "fixture", basePath: "/fixture" };
const expected = { moduleKey: "fixture", basePath: "/fixture" };
const url = "https://modules.example.test/manifest.json";

test("contract v1 and legacy manifests retain rollout compatibility", () => {
  assert.equal(validateManifest(manifest, expected), manifest);
  const { contractVersion, moduleKey, basePath, ...legacy } = manifest;
  assert.equal(validateManifest(legacy, expected), legacy);
});

test("identity, route, version, path and integrity mismatches fail locally", () => {
  for (const override of [{ moduleKey: "other" }, { basePath: "/other" }, { contractVersion: 2 },
    { contractVersion: null }, { entry: "../mount.fixture.js" }, { integrity: undefined }, { version: "" }]) {
    assert.throws(() => validateManifest({ ...manifest, ...override }, expected));
  }
});

test("real digest verification rejects tampering", async () => {
  await verifyIntegrity(bytes, integrity, webcrypto);
  await assert.rejects(verifyIntegrity(new TextEncoder().encode("changed"), integrity, webcrypto), /integrity/);
});

function fixture(options = {}) {
  const counts = { manifest: 0, bundle: 0, imports: 0, revoked: 0 };
  const remote = { mount() {}, unmount() {}, contractVersion: 1 };
  const loader = createRemoteLoader({
    cryptoImpl: webcrypto,
    fetchImpl: async target => {
      if (target.endsWith("manifest.json")) { counts.manifest++; return { ok: true, json: async () => ({ ...manifest }) }; }
      counts.bundle++;
      return { ok: true, arrayBuffer: async () => bytes.buffer };
    },
    importModule: async () => { counts.imports++; return remote; },
    createObjectURL: () => "blob:fixture",
    revokeObjectURL: () => { counts.revoked++; },
    ...options,
  });
  return { loader, counts, remote };
}

test("concurrent loads and route remounts reuse one verified bundle", async () => {
  const { loader, counts, remote } = fixture();
  assert.deepEqual(await Promise.all([loader.load(url, expected), loader.load(url, expected)]), [remote, remote]);
  await loader.load(url, expected);
  assert.deepEqual(counts, { manifest: 1, bundle: 1, imports: 1, revoked: 1 });
  loader.invalidate(url);
  await loader.load(url, expected);
  assert.deepEqual(counts, { manifest: 2, bundle: 1, imports: 1, revoked: 1 });
});

test("manifest expiry checks for a release without re-importing an unchanged bundle", async () => {
  let time = 0;
  const { loader, counts } = fixture({ now: () => time, manifestTtlMs: 100 });
  await loader.load(url, expected);
  time = 101;
  await loader.load(url, expected);
  assert.equal(counts.manifest, 2);
  assert.equal(counts.imports, 1);
});

test("failed retrieval is retryable without poisoning other modules", async () => {
  let available = false;
  const { loader } = fixture({ fetchImpl: async target => {
    if (target.endsWith("manifest.json")) {
      if (!available) throw new Error("fixture outage");
      return { ok: true, json: async () => manifest };
    }
    return { ok: true, arrayBuffer: async () => bytes.buffer };
  } });
  await assert.rejects(loader.load(url, expected), /outage/);
  available = true;
  await loader.load(url, expected);
});

test("invalid lifecycle exports reject and always revoke the Blob URL", async () => {
  let revoked = 0;
  const { loader } = fixture({ importModule: async () => ({ mount() {} }), revokeObjectURL: () => { revoked++; } });
  await assert.rejects(loader.load(url, expected), /lifecycle/);
  assert.equal(revoked, 1);
});

test("unsupported remote version rejects even if its manifest declares v1", async () => {
  const { loader } = fixture({ importModule: async () => ({ mount() {}, unmount() {}, contractVersion: 2 }) });
  await assert.rejects(loader.load(url, expected), /version/);
});

test("integrity failure never imports remote code", async () => {
  let imports = 0;
  const { loader } = fixture({
    fetchImpl: async target => target.endsWith("manifest.json")
      ? { ok: true, json: async () => manifest }
      : { ok: true, arrayBuffer: async () => new TextEncoder().encode("tampered").buffer },
    importModule: async () => { imports++; return {}; },
  });
  await assert.rejects(loader.load(url, expected), /integrity/);
  assert.equal(imports, 0);
});


test("Cases same-origin JS and CSS are resolved and integrity checked before import",async()=>{
  const css=new TextEncoder().encode('.workflow-platform-root{color:navy}');
  const styles=[{file:'styles.fixture.css',integrity:'sha384-'+createHash('sha384').update(css).digest('base64')}];
  const fetched=[];let imported=0;
  const loader=createRemoteLoader({baseUrl:()=> 'https://workbench.example/workflow/cases',cryptoImpl:webcrypto,
    fetchImpl:async url=>{fetched.push(url);return url.endsWith('manifest.json')?{ok:true,json:async()=>({...manifest,styles})}:{ok:true,arrayBuffer:async()=>url.endsWith('.css')?css.buffer:bytes.buffer}},
    createObjectURL:()=> 'blob:fixture',revokeObjectURL:()=>{},importModule:async()=>{imported++;return {mount(){},unmount(){},contractVersion:1}}});
  const remote=await loader.load('/ui/cases/manifest.json',expected);
  assert.equal(remote.styleText,'.workflow-platform-root{color:navy}');assert.equal(imported,1);
  assert.deepEqual(fetched,['/ui/cases/manifest.json','https://workbench.example/ui/cases/mount.fixture.js','https://workbench.example/ui/cases/styles.fixture.css']);
});
test("untrusted CSS fails before executing Cases and is retryable",async()=>{
  const css=new TextEncoder().encode('trusted');const styles=[{file:'styles.fixture.css',integrity:'sha384-'+createHash('sha384').update(css).digest('base64')}];
  let corrupted=true,imports=0;
  const loader=createRemoteLoader({cryptoImpl:webcrypto,
    fetchImpl:async url=>url.endsWith('manifest.json')?{ok:true,json:async()=>({...manifest,styles})}:{ok:true,arrayBuffer:async()=>url.endsWith('.css')?(corrupted?new TextEncoder().encode('tampered').buffer:css.buffer):bytes.buffer},
    createObjectURL:()=> 'blob:fixture',revokeObjectURL:()=>{},importModule:async()=>{imports++;return {mount(){},unmount(){}}}});
  await assert.rejects(loader.load(url,expected),/integrity/);assert.equal(imports,0);
  corrupted=false;await loader.load(url,expected);assert.equal(imports,1);
});
test("CSS metadata cannot escape the artifact directory or omit integrity",()=>{
  for(const style of [{file:'../styles.css',integrity},{file:'styles.fixture.css'},{file:'https://other.example/styles.css',integrity}])
    assert.throws(()=>validateManifest({...manifest,styles:[style]},expected),/styles manifest/);
});
