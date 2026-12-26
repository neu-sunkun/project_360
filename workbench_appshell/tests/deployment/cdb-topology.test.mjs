import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync, readdirSync } from 'node:fs';
const root = new URL('../../',import.meta.url);
const read = path => readFileSync(new URL(path,root),'utf8');
const definition = JSON.parse(read('mfe-cdb/mfe.config.json'));
test('CDB has independent local and cloud identity with matching nested route',()=>{
  assert.equal(definition.name,'mfe-cdb');assert.equal(definition.moduleKey,'cdb');
  assert.equal(definition.basePath,'/clients/inhouse-systems/cdb');
  const registry=JSON.parse(read('tests/deployment/fixtures/mfe-registry-contract.json'));
  assert.equal(registry.modules.find(module=>module.key==='cdb').path,definition.basePath);
  const image=JSON.parse(read('deployment/dev-deploy.json')).images.find(image=>image.tagValue==='mfes.cdb.image.tag');
  assert.equal(image.buildArgs.MFE,'mfe-cdb');assert.ok(image.inputs.includes('mfe-cdb'));
  assert.match(read('deployment/chart/values.yaml'),/cdb:\r?\n    image: \{ repository: workbench-mfe-cdb/);
  assert.ok(read('deployment/docker/mfe.Dockerfile.dockerignore').includes('!mfe-cdb'));
});
test('Regulatory Services links to CDB without importing its source',()=>{
  const source=read('mfe-inhousesystems/src/InhouseSystems.jsx');
  assert.ok(source.includes('if (name === "CDB") { navigate?.(`${BASE_PATH}/cdb`); return; }'));
  assert.ok(!source.includes('import CdbWorkspace'));
  assert.ok(!readdirSync(new URL('mfe-inhousesystems/src/',root)).some(name=>/^cdb/i.test(name)));
  assert.match(read('frontend/nginx.conf'),/location \^~ \/ui\/cdb\//);
});
