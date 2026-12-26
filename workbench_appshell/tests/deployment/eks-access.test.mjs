import test from "node:test";
import assert from "node:assert/strict";
import { existsSync, readFileSync } from "node:fs";
import { resolve } from "node:path";

const read = path => readFileSync(new URL(`../../${path}`, import.meta.url), "utf8");
const descriptor = JSON.parse(read("deployment/dev-deploy.json"));
const definition = JSON.parse(read("mfe-admin/mfe.config.json"));

// The module keys an environment deploys: the chart defaults plus that environment file's own mfes.
const mfeBlock = file => (read(file).split(/\r?\nmfes:\s*\r?\n/)[1] ?? "").split(/\r?\n(?=\S)/)[0];
const deployedKeys = env => [...(mfeBlock("deployment/chart/values.yaml") + "\n" + mfeBlock(`deployment/${env}.yaml`))
  .matchAll(/^  ([a-z0-9-]+):\s*$/gm)].map(match => match[1]).sort();
const WORKBENCH_MODULES = ["access", "cases", "cdb", "client-360", "delegation", "inhouse-systems", "master-search", "pif-review"];

test("UAT and production deploy exactly the eight Workbench modules, matching the gateway's MFE_KEYS", () => {
  for (const env of ["uat", "prod"]) {
    assert.deepEqual(deployedKeys(env), WORKBENCH_MODULES, `${env} modules`);
    const gateway = new URL(`../../../workbench_gateway_api/deployment/${env}.yaml`, import.meta.url);
    if (!existsSync(gateway)) continue;
    const keys = /^\s+MFE_KEYS:\s*"?([a-z0-9,-]+)"?\s*$/m.exec(readFileSync(gateway, "utf8"))?.[1];
    assert.ok(keys, `workbench_gateway_api/deployment/${env}.yaml must declare imageBuild.MFE_KEYS`);
    assert.deepEqual(keys.split(",").sort(), WORKBENCH_MODULES, `${env} gateway MFE_KEYS`);
  }
});

test("Dev deploys the shared Workbench modules and Reporting", () => {
  assert.deepEqual(deployedKeys("dev"), [...WORKBENCH_MODULES, "report"].sort());
});

test("EKS builds Administration under its stable access module key", () => {
  assert.equal(definition.moduleKey, "access");
  assert.equal(definition.basePath, "/admin/access");
  const images = descriptor.images.filter(image => image.tagValue === "mfes.access.image.tag");
  assert.equal(images.length, 1);
  const image = images[0];
  assert.equal(image.repository, "workbench-mfe-admin");
  assert.equal(image.context, ".");
  assert.equal(image.dockerfile, "deployment/docker/mfe.Dockerfile");
  assert.deepEqual(image.buildArgs, { MFE: definition.name });
  assert.equal(image.build, "bash deployment/docker/build-dist.sh --dir mfe-admin --out mfe-admin/dist build");
  for (const path of ["mfe-admin", image.dockerfile, image.dockerfile + ".dockerignore", "deployment/docker/mfe-nginx.conf", "deployment/dev-deploy.json", "deployment/docker/build-dist.sh"])
    assert.ok(image.inputs.includes(path), `Image revision must track ${path}`);
});

test("Helm packages each declared MFE and places Admin at modules/access", () => {
  // Shared modules are in the chart defaults; dev.yaml adds Reporting.
  const mfeKeys = file => (read(file).split(/\r?\nmfes:\s*\r?\n/)[1] ?? "").split(/\r?\n(?=\S)/)[0];
  const values = mfeKeys("deployment/chart/values.yaml") + "\n" + mfeKeys("deployment/dev.yaml");
  const keys = [...values.matchAll(/^  ([a-z0-9-]+):\s*$/gm)].map(match => match[1]).sort();
  const imageKeys = descriptor.images.map(image => /^mfes\.([a-z0-9-]+)\.image\.tag$/.exec(image.tagValue)?.[1]).filter(Boolean).sort();
  assert.deepEqual(keys, imageKeys);
  assert.match(values, /  access:\r?\n    image: \{ repository: workbench-mfe-admin, tag: "" \}/);
  const chart = read("deployment/chart/templates/workbench.yaml");
  assert.ok(chart.includes("range $key, $mfe := $.Values.mfes"));
  assert.ok(chart.includes("/modules/{{ $key }}/"));
  assert.ok(chart.includes("mountPath: /srv/modules, readOnly: true"));
  assert.ok(!keys.includes("pif"), "Do not enable unrelated PIF deployment");
});

test("Docker permits only Admin's prebuilt bundle, retains secret exclusions and the pinned Node build", () => {
  const ignore = read("deployment/docker/mfe.Dockerfile.dockerignore");
  assert.match(ignore, /^!mfe-admin\/dist\s*$/m);
  assert.doesNotMatch(ignore, /^!mfe-admin\s*$/m, "Sources stay out of the image");
  for (const pattern of ["**/.env", "**/.env.*", "**/node_modules"])
    assert.ok(ignore.split(/\r?\n/).includes(pattern));
  const dockerfile = read("deployment/docker/mfe.Dockerfile");
  assert.ok(dockerfile.includes("COPY ${MFE}/dist/ /usr/share/nginx/html/"));
  const instructions = dockerfile.split(/\r?\n/).filter(line => !line.startsWith("#")).join("\n");
  assert.doesNotMatch(instructions, /\bnpm\b/, "The image only copies the bundle");
  const build = read("deployment/docker/build-dist.sh");
  assert.ok(build.includes('NODE_IMAGE="${NODE_IMAGE:-node:26.13.0-alpine}"'));
  for (const pattern of ["--exclude=node_modules", "--exclude=dist", "--exclude=.env", "--exclude='.env.*'"])
    assert.ok(build.includes(pattern), `build-dist.sh must keep ${pattern}`);
});

test("Every EKS image is built outside Docker, then its image copies that bundle", () => {
  for (const image of descriptor.images) {
    assert.match(image.build ?? "", /(^| )bash deployment\/docker\/build-dist\.sh /, `${image.repository} needs a build command`);
    assert.ok(image.inputs.includes("deployment/docker/build-dist.sh"), `${image.repository} must track build-dist.sh`);
    const out = /--out (\S+)/.exec(image.build)[1];
    const dockerfile = read(image.dockerfile);
    if (dockerfile.includes("COPY ${MFE}/dist/")) assert.equal(`${image.buildArgs.MFE}/dist`, out, `${image.repository} copies what its build writes`);
    else assert.ok(dockerfile.includes(`COPY ${out}/ `), `${image.dockerfile} copies ${out}`);
    assert.ok(read(image.dockerfile + ".dockerignore").includes(`!${out}`), `${image.dockerfile}.dockerignore lets in ${out}`);
  }
});

test("API EKS allowlist matches the frontend images", {
  skip: !process.env.WORKBENCH_API_REPOSITORY && "Set WORKBENCH_API_REPOSITORY for optional cross-repository validation",
}, () => {
  const api = JSON.parse(readFileSync(resolve(process.env.WORKBENCH_API_REPOSITORY, "deployment/dev-deploy.json"), "utf8"));
  const keys = api.images.find(image => image.repository === "workbench-api").buildArgs.MFE_KEYS.split(",").map(key => key.trim()).sort();
  const expected = descriptor.images.map(image => /^mfes\.([a-z0-9-]+)\.image\.tag$/.exec(image.tagValue)?.[1]).filter(Boolean).sort();
  assert.deepEqual(keys, expected);
});
