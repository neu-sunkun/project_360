import test from 'node:test';
import assert from 'node:assert/strict';
import {checkedExport,pendingExport} from '../src/useCdbReportExport.js';
const job={id:'01234567-89ab-cdef-0123-456789abcdef',reportType:'cdb-history',status:'queued'};
test('CDB export responses cannot switch report family, native job identity shape or status contract',()=>{
  assert.equal(checkedExport(job),job);
  for(const changed of [{reportType:'pdpa-audit'},{id:'../other'},{status:'unknown'}])assert.throws(()=>checkedExport({...job,...changed}));
  assert.equal(pendingExport(job),true);assert.equal(pendingExport({...job,status:'completed'}),false);assert.equal(pendingExport(null),false);
});
