import test from "node:test";
import assert from "node:assert/strict";
import { readFileSync, mkdtempSync, rmSync, rmdirSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { fileURLToPath } from "node:url";
import { spawnSync } from "node:child_process";

const root = new URL("../../", import.meta.url);
const read = path => JSON.parse(readFileSync(new URL(path, root), "utf8"));
const descriptor = read("deployment/dev-deploy.json");
const source = read("src/main/resources/config/modules.json");
const args = descriptor.images.find(image => image.repository === "workbench-api").buildArgs;

function generate(t, keys) {
  const directory = mkdtempSync(join(tmpdir(), "workbench-eks-registry-"));
  const output = join(directory, "modules.json");
  t.after(() => { rmSync(output, { force: true }); rmdirSync(directory); });
  return { output, result: spawnSync(process.execPath, [
    fileURLToPath(new URL("deployment/docker/deployed-registry.mjs", root)),
    fileURLToPath(new URL("src/main/resources/config/modules.json", root)), output,
  ], { env: { ...process.env, MFE_KEYS: keys }, encoding: "utf8" }) };
}

test("EKS registry retains Access Rights, stable identity and restricted roles", t => {
  assert.ok(args.MFE_KEYS.split(",").includes("access"));
  const { output, result } = generate(t, args.MFE_KEYS);
  assert.equal(result.status, 0, result.stderr);
  const deployed = JSON.parse(readFileSync(output, "utf8"));
  const access = deployed.modules.find(module => module.key === "access");
  assert.ok(access, "Access Rights must survive the EKS module filter");
  assert.equal(access.path, "/admin/access");
  assert.equal(access.manifestUrl, "/modules/access/manifest.json");
  assert.deepEqual(access.roles, ["admin", "superadmin"]);
  assert.deepEqual(deployed.modules.filter(module => module.type !== "federated"),
    source.modules.filter(module => module.type !== "federated"));
  assert.deepEqual(deployed.modules.filter(module => module.type === "federated").map(module => module.key).sort(),
    args.MFE_KEYS.split(",").sort());
});

test("UAT and production images build a registry of exactly the eight Workbench modules", t => {
  const expected = ["access", "cases", "cdb", "client-360", "delegation", "inhouse-systems", "master-search", "pif-review"];
  for (const env of ["uat", "prod"]) {
    const values = readFileSync(new URL(`deployment/${env}.yaml`, root), "utf8");
    const keys = /^\s+MFE_KEYS:\s*"?([a-z0-9,-]+)"?\s*$/m.exec(values)?.[1];
    assert.ok(keys, `deployment/${env}.yaml must declare imageBuild.MFE_KEYS`);
    assert.deepEqual(keys.split(",").sort(), expected, env);
    const { output, result } = generate(t, keys);
    assert.equal(result.status, 0, result.stderr);
    const deployed = JSON.parse(readFileSync(output, "utf8"));
    assert.deepEqual(deployed.modules.filter(module => module.type === "federated").map(module => module.key).sort(), expected);
    rmSync(output, { force: true });
  }
});

test("the image the pipeline builds without arguments fits UAT and production and holds the RDS certificates", () => {
  const dockerfile = readFileSync(new URL("Dockerfile", root), "utf8");
  const keys = /^ARG MFE_KEYS=(\S+)\s*$/m.exec(dockerfile)?.[1];
  assert.ok(keys);
  for (const env of ["uat", "prod"]) {
    const values = readFileSync(new URL(`deployment/${env}.yaml`, root), "utf8");
    assert.equal(keys, /^\s+MFE_KEYS:\s*(\S+)\s*$/m.exec(values)?.[1], env);
  }
  assert.doesNotMatch(dockerfile, /PUBLIC_URL|https:\/\/(?!truststore\.pki\.rds\.amazonaws\.com\/)/, "no environment address in the image");
  assert.match(dockerfile, /^COPY --from=registry \/registry\/deployed\.json \/app\/config\/modules\.json\s*$/m);
  assert.match(dockerfile, /^ADD .*global-bundle\.pem \/app\/rds-global-bundle\.pem\s*$/m);
});

test("unknown module keys still fail instead of publishing a broken registry", t => {
  const { result } = generate(t, `${args.MFE_KEYS},not-a-registered-module`);
  assert.notEqual(result.status, 0);
  assert.match(result.stderr, /MFE_KEYS not in the registry/);
});
