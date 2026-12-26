import test from "node:test";
import assert from "node:assert/strict";
import { loadCdbWorkspace } from "../src/utils/cdbService.js";
test("CDB uses the host client and preserves cancellation", async () => {
  const signal = new AbortController().signal;
  const data = { service: "cdb", mode: "LIVE_READ_ONLY", operationalFeatures: false };
  const result = await loadCdbWorkspace({ get: async (path, options) => {
    assert.equal(path,"/cdb/workspace"); assert.equal(options.signal,signal); return { data };
  } },signal);
  assert.equal(result,data);
});
test("missing, wrong-service and operational contracts cannot silently show sample mode", async () => {
  for (const data of [null,{}, { service:"inhousesystems",mode:"LIVE_READ_ONLY",operationalFeatures:false }, { service:"cdb",mode:"LIVE",operationalFeatures:true }])
    await assert.rejects(loadCdbWorkspace({ get:async()=>({data}) }));
});
test("audited operations are enabled only by the matching service contract",async()=>{
 const data={service:"cdb",mode:"LIVE_OPERATIONS",operationalFeatures:true};
 assert.equal(await loadCdbWorkspace({get:async()=>({data})}),data);
 await assert.rejects(loadCdbWorkspace({get:async()=>({data:{...data,operationalFeatures:false}})}));
});
