const {createReadStream}=require('node:fs');
const {mkdtemp,rmdir,unlink}=require('node:fs/promises');
const {tmpdir}=require('node:os');
const path=require('node:path');
const {createRequire}=require('node:module');
const toolRequire=createRequire(path.resolve(__dirname,'../../tools/data-import/package.json'));

const failure=code=>Object.assign(new Error(code),{code});

function s3Store(config,client) {
  const sdk=toolRequire('@aws-sdk/client-s3');
  client=client||new sdk.S3Client({region:config.region});
  const send=(command,input)=>client.send(new command({Bucket:config.bucket,...input}),{abortSignal:AbortSignal.timeout(120000)});
  async function get(key) {
    try { return await send(sdk.GetObjectCommand,{Key:key}); }
    catch (error) {
      if (error.name==='NoSuchKey') return null;
      if (error.$metadata?.httpStatusCode!==403) throw error;
      // A private bucket can return 403 for a missing key. Probe only this exact prefix.
      const listed=await send(sdk.ListObjectsV2Command,{Prefix:key,MaxKeys:1});
      if (!listed.Contents?.some(object=>object.Key===key)) return null;
      throw error;
    }
  }
  return {
    get,
    async putOnce(key,input) {
      try { await send(sdk.PutObjectCommand,{Key:key,IfNoneMatch:'*',...input});return true; }
      catch (error) {if (error.$metadata?.httpStatusCode===412) return false;throw error;}
    },
    copy:(source,key)=>send(sdk.CopyObjectCommand,{Key:key,CopySource:`${config.bucket}/${source.split('/').map(encodeURIComponent).join('/')}`}),
    head:key=>send(sdk.HeadObjectCommand,{Key:key}),
    close:()=>client.destroy(),
  };
}

async function jsonReceipt(store,key,stage) {
  const object=await store.get(key);
  if (!object) return null;
  try {
    if (!Number.isSafeInteger(object.ContentLength) || object.ContentLength>65536) throw failure(stage+'_EXPORT_RECEIPT_INVALID');
    return JSON.parse(await object.Body.transformToString());
  } catch {throw failure(stage+'_EXPORT_RECEIPT_INVALID');}
  finally {object.Body.destroy?.();}
}

function validateReceipt(receipt,snapshot,files,prefix,sameSnapshot,stage) {
  if (!sameSnapshot(receipt?.snapshot,snapshot) || !Array.isArray(receipt.files) || receipt.files.length!==files.length ||
    !receipt.files.every((file,index)=>file?.filename===files[index].filename && Number.isSafeInteger(file.rows) && file.rows>=0 &&
      Number.isSafeInteger(file.bytes) && file.bytes>=0 && /^[a-f0-9]{64}$/.test(file.sha256) &&
      file.source===`${prefix}/${file.sha256}/${file.filename}`)) throw failure(stage+'_EXPORT_RECEIPT_CONFLICT');
}

const putJson=(store,key,value)=>store.putOnce(key,{Body:JSON.stringify(value),ContentType:'application/json'});

async function prepare(store,{records,specifications,prefix,prepareRecords}) {
  const directory=await mkdtemp(path.join(tmpdir(),'database-outbound-'));
  try {
    const receipt=await prepareRecords(records(),specifications,directory);
    for (const file of receipt.files) {
      file.source=`${prefix}/${file.sha256}/${file.filename}`;
      const body=createReadStream(path.join(directory,file.filename));
      try {await store.putOnce(file.source,{Body:body,ContentLength:file.bytes,
        ChecksumSHA256:Buffer.from(file.sha256,'hex').toString('base64'),Metadata:{sha256:file.sha256}});}
      finally {body.destroy();}
    }
    return receipt;
  } finally {
    await Promise.all(specifications.map(file=>unlink(path.join(directory,file.filename)).catch(()=>{})));
    await rmdir(directory).catch(()=>{});
  }
}

async function publishOutbound(store,{date,snapshot,outbound,log,definition,exporter,ensureCurrent,sameSnapshot,records,stage}) {
  const specifications=exporter.validateDefinition(definition,date);
  const prefix=`${outbound}/_runs/${date}`;
  const readyKey=`${prefix}/published.json`;
  const ready=await jsonReceipt(store,readyKey,stage);
  if (ready) {
    validateReceipt(ready,snapshot,specifications,prefix,sameSnapshot,stage);
    log(`${stage} outbound ${date} ALREADY_PUBLISHED.`);return;
  }
  const preparedKey=`${prefix}/prepared.json`;
  let receipt=await jsonReceipt(store,preparedKey,stage);
  if (!receipt) {
    receipt=await prepare(store,{records,specifications,prefix,prepareRecords:exporter.prepareRecords});
    if (!await putJson(store,preparedKey,receipt)) receipt=await jsonReceipt(store,preparedKey,stage);
  }
  validateReceipt(receipt,snapshot,specifications,prefix,sameSnapshot,stage);
  // For a multi-file delivery, expose the replace-in-place detail last.
  for (const file of [...receipt.files].reverse()) {
    ensureCurrent();
    const key=`${outbound}/${file.filename}`;
    await store.copy(file.source,key);
    const published=await store.head(key);
    if (published.ContentLength!==file.bytes || published.Metadata?.sha256!==file.sha256) throw failure(stage+'_EXPORT_VERIFY_FAILED');
  }
  ensureCurrent();
  if (!await putJson(store,readyKey,receipt)) validateReceipt(await jsonReceipt(store,readyKey,stage),snapshot,specifications,prefix,sameSnapshot,stage);
  log(`${stage} outbound ${date} PUBLISHED; ${receipt.files.map(file=>`${file.filename}: ${file.rows}`).join(', ')}.`);
}

module.exports={s3Store,publishOutbound};
