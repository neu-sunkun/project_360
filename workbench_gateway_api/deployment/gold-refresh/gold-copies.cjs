// Local copies of Gold, and of two CDB reference views for PDPA, in each consuming database. They replace the
// postgres_fdw foreign tables (local_gold, pdpa_cdb): same schema, table and column names, so the business SQL and
// the services' queries are unchanged. The daily jobs refresh them after each verified Gold publication, before their
// own processing, so no database stores another database's credentials.
const path=require('node:path');
const {createRequire}=require('node:module');
const {pipeline}=require('node:stream/promises');
const {roleName}=require('../../tools/data-import/role-names');
const GOLD_INDEXES=require('../../tools/data-import/gold-indexes');

const toolRequire=createRequire(path.resolve(__dirname,'../../tools/data-import/package.json'));
const failure=code=>Object.assign(new Error(code),{code});

const inhousesystemsReaders=['workbench_rws_writer','workbench_pdpa_writer','inhousesystems_batch_role'];
const cdbReaders=['cdb_service_reader','cdb_service_writer','cdb_batch_role'];
const dimensions=['dim_account','dim_customer','dim_dealer'];
const subs8=['subs8_datepf','subs8_cliadd','subs8_clichg','subs8_clidel'];
const runAccount=[['run_account','run_id, account_id']];
const runAccountField=[['run_account_field','run_id, account_id, field_name']];
const copy=(target,source,options={})=>({target,source,...options});

// Each set is refreshed in one transaction of its target database. `since` copies only rows whose key is above the
// local maximum (Gold keeps its change history); every other table is replaced in full.
const copySets={
  // Shared by RWS and PDPA processing and read by inhousesystems-service.
  inhousesystems:{source:'gold',tables:[
    ...[...dimensions,'dim_account_marketinfo','fact_client_add','fact_client_change','fact_client_delete']
      .map(name=>copy(`gold.${name}`,`gold.${name}`,{readers:inhousesystemsReaders})),
    copy('gold_delta.runs','gold_changes.runs',{readers:inhousesystemsReaders}),
    copy('gold_delta.account_deltas','gold_changes.account_deltas',{readers:inhousesystemsReaders,since:'run_id',indexes:runAccount}),
    copy('gold_delta.field_deltas','gold_changes.field_deltas',{readers:inhousesystemsReaders,since:'run_id',indexes:runAccountField}),
  ]},
  rws:{source:'gold',tables:subs8.map(name=>copy(`rws_processing.${name}`,`gold.${name}`))},
  pdpa:{source:'gold',tables:[
    copy('pdpa_daily.gold_runs','gold_changes.runs'),
    copy('pdpa_daily.gold_deletes','gold.subs8_clidel'),
  ]},
  // Read from CDB after its batch committed; small, so refreshed on every run.
  'pdpa-cdb':{source:'cdb',always:true,tables:[
    copy('pdpa_daily.cdb_publication','pdpa_reference.completed_publication'),
    copy('pdpa_daily.cdb_joint_holder','pdpa_reference.joint_holder'),
  ]},
  cdb:{source:'gold',tables:[
    ...dimensions.map(name=>copy(`gold.${name}`,`gold.${name}`,{readers:cdbReaders})),
    copy('gold.source_publication','app_meta.source_sync',{readers:cdbReaders}),
    copy('cdb_daily.gold_runs','gold_changes.runs',{readers:['cdb_batch_role']}),
    copy('cdb_daily.gold_fields','gold_changes.field_deltas',{readers:['cdb_batch_role'],since:'run_id',indexes:runAccountField}),
    copy('cdb_daily.gold_accounts','gold.cdb_daily_accounts',{readers:['cdb_batch_role']}),
    copy('cdb_daily.cliadd','gold.subs8_cliadd',{readers:['cdb_batch_role']}),
    copy('cdb_daily.clichg','gold.subs8_clichg',{readers:['cdb_batch_role']}),
    copy('cdb_daily.clidel','gold.subs8_clidel',{readers:['cdb_batch_role']}),
  ]},
  client360:{source:'gold',tables:[
    ...[...dimensions,'subs8_datepf'].map(name=>copy(`ca.${name}`,`gold.${name}`,{readers:['workbench_ca_reader']})),
    copy('ca.source_sync','app_meta.source_sync',{readers:['workbench_ca_reader']}),
    copy('ca.account_deltas','gold_changes.account_deltas',{readers:['workbench_ca_reader'],since:'run_id',indexes:runAccount}),
  ]},
  mastersearch:{source:'gold',tables:[
    // Master Search runs as its database's login, which owns these copies.
    ...dimensions.map(name=>copy(`gold.${name}`,`gold.${name}`)),
    copy('app_meta.source_sync','app_meta.source_sync'),
  ]},
};

function identifier(value) {
  if (!/^[a-z_][a-z0-9_]*$/.test(value) || value.length>63) throw failure('GOLD_COPY_UNSAFE_NAME');
  return `"${value}"`;
}
function qualified(name) {
  const parts=name.split('.');
  if (parts.length!==2) throw failure('GOLD_COPY_UNSAFE_NAME');
  return parts.map(identifier).join('.');
}

// CREATE SCHEMA needs CREATE on the database even with IF NOT EXISTS, so only ask for it when the schema is missing.
async function ensureSchema(client,schema) {
  if (!(await client.query('SELECT 1 FROM pg_namespace WHERE nspname=$1',[schema])).rowCount) {
    await client.query(`CREATE SCHEMA ${identifier(schema)}`);
  }
}

async function columns(client,name) {
  const result=await client.query(`SELECT a.attname AS name, format_type(a.atttypid,a.atttypmod) AS type
    FROM pg_attribute a WHERE a.attrelid=to_regclass($1) AND a.attnum>0 AND NOT a.attisdropped ORDER BY a.attnum`,[name]);
  return result.rows;
}

// Gold's own indexes for the source table, on a copy that has all of the source's columns.
function indexesFor(spec,complete) {
  const [schema,table]=spec.source.split('.');
  const gold=schema==='gold' && complete ? GOLD_INDEXES.filter(([,source])=>source===table) : [];
  return [...gold.map(([name,,expression,unique])=>[name,expression,unique]),...(spec.indexes||[])];
}

async function copyTable(source,target,spec,env) {
  const [schema,table]=spec.target.split('.');
  const into=qualified(spec.target),from=qualified(spec.source);
  const sourceColumns=await columns(source,spec.source);
  if (!sourceColumns.length) throw failure('GOLD_COPY_SOURCE_MISSING');
  await ensureSchema(target,schema);
  // Work as the schema's owner, so a created copy belongs to it as installed objects do.
  const owner=(await target.query('SELECT nspowner::regrole::text AS owner FROM pg_namespace WHERE nspname=$1',[schema])).rows[0].owner;
  await target.query(`SET LOCAL ROLE ${owner}`);
  const kind=(await target.query('SELECT relkind FROM pg_class WHERE oid=to_regclass($1)',[spec.target])).rows[0]?.relkind;
  if (kind==='f') throw failure('GOLD_COPY_FOREIGN_TABLE');
  if (kind && !['r','p'].includes(kind)) throw failure('GOLD_COPY_TARGET_INVALID');
  if (!kind) {
    await target.query(`CREATE TABLE ${into} (${sourceColumns.map(column=>`${identifier(column.name)} ${column.type}`).join(', ')})`);
  }
  // The copy's columns are the contract: an installed copy may keep fewer columns than its source.
  const names=(await columns(target,spec.target)).map(column=>column.name);
  const available=new Set(sourceColumns.map(column=>column.name));
  if (names.some(name=>!available.has(name))) throw failure('GOLD_COPY_COLUMNS_MISSING');
  const list=names.map(identifier).join(', ');

  let filter='';
  if (spec.since) {
    const key=identifier(spec.since);
    const local=(await target.query(`SELECT max(${key})::text AS max FROM ${into}`)).rows[0].max;
    const remote=(await source.query(`SELECT max(${key})::text AS max FROM ${from}`)).rows[0].max;
    // A source rebuilt with lower keys is copied in full again.
    if (local!==null && remote!==null && BigInt(local)<=BigInt(remote)) filter=` WHERE ${key}>${BigInt(local)}`;
  }
  if (!filter) await target.query(`DELETE FROM ${into}`);
  const expected=Number((await source.query(`SELECT count(*)::bigint AS count FROM ${from}${filter}`)).rows[0].count);
  const {to:copyTo,from:copyFrom}=toolRequire('pg-copy-streams');
  const input=target.query(copyFrom(`COPY ${into} (${list}) FROM STDIN`));
  await pipeline(source.query(copyTo(`COPY (SELECT ${list} FROM ${from}${filter}) TO STDOUT`)),input);
  if (Number(input.rowCount)!==expected) throw failure('GOLD_COPY_COUNT_MISMATCH');

  for (const [name,expression,unique] of indexesFor(spec,names.length===sourceColumns.length)) {
    await target.query(`CREATE ${unique?'UNIQUE ':''}INDEX IF NOT EXISTS ${identifier(`${table}__${name}`.slice(0,63))} ON ${into} (${expression})`);
  }
  await target.query(`ANALYZE ${into}`);
  const readers=(spec.readers||[]).map(role=>roleName(role,env));
  if (readers.length) {
    // Roles a database does not use (e.g. CDB's optional writer) are skipped.
    const existing=(await target.query('SELECT rolname FROM pg_roles WHERE rolname=ANY($1::text[]) ORDER BY rolname',[readers])).rows
      .map(row=>identifier(row.rolname));
    if (existing.length) {
      await target.query(`GRANT USAGE ON SCHEMA ${identifier(schema)} TO ${existing.join(', ')}`);
      await target.query(`GRANT SELECT ON ${into} TO ${existing.join(', ')}`);
    }
  }
  await target.query('RESET ROLE');
  return {table:spec.target,rows:expected,incremental:Boolean(filter)};
}

// Refreshes the named sets in `target`. Sources: {gold, cdb}. A set already copied for this publication is skipped
// (RWS and PDPA share the inhousesystems set), unless it is marked `always`.
async function refreshCopies({sources,target,sets,publication,env=process.env,log=console.log}) {
  await ensureSchema(target,'gold_copy');
  await target.query(`CREATE TABLE IF NOT EXISTS gold_copy.state(copy_set text PRIMARY KEY, publication timestamptz NOT NULL,
      copied_at timestamptz NOT NULL DEFAULT clock_timestamp(), row_counts jsonb NOT NULL)`);
  const results={};
  for (const name of sets) {
    const set=copySets[name];
    if (!set) throw failure('GOLD_COPY_SET_UNKNOWN');
    const source=sources[set.source];
    if (!source) throw failure('GOLD_COPY_SOURCE_UNAVAILABLE');
    const done=(await target.query('SELECT publication FROM gold_copy.state WHERE copy_set=$1 AND publication=$2::timestamptz',
      [name,publication])).rowCount;
    if (done && !set.always) { log(`Copies ${name} already refreshed for this publication.`); continue; }
    await source.query('BEGIN ISOLATION LEVEL REPEATABLE READ READ ONLY');
    await target.query('BEGIN');
    try {
      const counts={};
      for (const spec of set.tables) counts[spec.target]=(await copyTable(source,target,spec,env)).rows;
      await target.query(`INSERT INTO gold_copy.state(copy_set,publication,row_counts) VALUES($1,$2::timestamptz,$3::jsonb)
        ON CONFLICT(copy_set) DO UPDATE SET publication=excluded.publication,copied_at=clock_timestamp(),row_counts=excluded.row_counts`,
        [name,publication,JSON.stringify(counts)]);
      await target.query('COMMIT');
      await source.query('COMMIT');
      results[name]=counts;
      log(`Copies ${name} refreshed: ${set.tables.length} tables.`);
    } catch (error) {
      await target.query('ROLLBACK').catch(()=>{});
      await source.query('ROLLBACK').catch(()=>{});
      throw error;
    }
  }
  return results;
}

// Operator CLI, outside the daily Jobs: the first fill after database/retire-gold-fdw.sql, or local development.
//   node gold-copies.cjs <set>...   e.g. `inhousesystems rws pdpa pdpa-cdb`, `cdb`, `client360`, `mastersearch`
// GOLD_COPY_SOURCE_URL (gold), GOLD_COPY_TARGET_URL and, for pdpa-cdb, GOLD_COPY_CDB_URL; set DATABASE_AUTH=iam
// and AWS_REGION to use RDS IAM tokens, otherwise the URLs carry passwords. Copies Gold's current publication.
async function main(sets,env=process.env) {
  const {Client}=toolRequire('pg');
  const {clientSettings}=require('../../tools/data-import/database-auth');
  if (!sets.length || sets.some(name=>!copySets[name])) throw failure('GOLD_COPY_SET_UNKNOWN');
  const open=async (key,options)=>{
    if (!env[key]) throw new Error(`${key} is required`);
    const client=new Client(clientSettings(env[key],env,{application_name:'gold-copies-operator',...options}));
    await client.connect();
    return client;
  };
  const clients=[];
  try {
    const gold=await open('GOLD_COPY_SOURCE_URL',{options:'-c default_transaction_read_only=on'});clients.push(gold);
    const target=await open('GOLD_COPY_TARGET_URL',{});clients.push(target);
    const sources={gold};
    if (sets.some(name=>copySets[name].source==='cdb')) {
      sources.cdb=await open('GOLD_COPY_CDB_URL',{options:'-c default_transaction_read_only=on'});clients.push(sources.cdb);
    }
    const publication=(await gold.query("SELECT completed_at::text AS stamp FROM app_meta.source_sync WHERE source='gold'")).rows[0]?.stamp;
    if (!publication) throw failure('GOLD_NOT_READY');
    const results=await refreshCopies({sources,target,sets,publication,env});
    for (const [name,counts] of Object.entries(results)) console.log(`${name}: ${JSON.stringify(counts)}`);
  } finally {
    await Promise.allSettled(clients.map(client=>client.end()));
  }
}

if (require.main===module) {
  main(process.argv.slice(2)).catch(error=>{
    // Copy errors can carry row data; print only the code.
    console.error(`Gold copies failed (${/^[A-Z0-9_]{1,40}$/.test(error.code||'')?error.code:'database error'}).`);
    process.exitCode=1;
  });
}

module.exports={copySets,refreshCopies,copyTable,indexesFor,main};
