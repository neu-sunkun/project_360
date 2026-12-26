// Real PostgreSQL: every copy set, incremental change history, installed (narrower) copies, grants, skips and the
// refusal to overwrite a foreign table. Start postgres:15 with fixture-only credentials fixture / fixture-only and
// -c cluster_name=gold-copies-fixture, then pass its loopback port: node ./tests/gold-copies.integration.cjs <port>
const assert=require('node:assert/strict');
const path=require('node:path');
const {createRequire}=require('node:module');
const toolRequire=createRequire(path.resolve(__dirname,'../../../tools/data-import/package.json'));
const {Client}=toolRequire('pg');
const {refreshCopies,copySets}=require('../gold-copies.cjs');

const port=Number(process.argv[2]);
if (!Number.isInteger(port)||port<1024) throw new Error('Use an isolated fixture port');
const connect=async (database,user='fixture',password='fixture-only')=>{
  const client=new Client({connectionString:`postgresql://${user}:${password}@127.0.0.1:${port}/${database}`});
  await client.connect();
  return client;
};
const publication='2026-12-17 02:00:00+00';
const later='2026-12-18 02:00:00+00';
const env={DATABASE_ROLE_PREFIX:'uat_'};
const log=()=>{};
const count=async (client,table)=>Number((await client.query(`SELECT count(*) FROM ${table}`)).rows[0].count);

async function main() {
  const control=await connect('postgres');
  assert.equal((await control.query('SHOW cluster_name')).rows[0].cluster_name,'gold-copies-fixture');
  for (const db of ['gold','cdb','inhousesystems','centralised_address','mastersearch']) await control.query(`CREATE DATABASE ${db}`);
  // One login per database (IAM in AWS, passwords here) plus the NOLOGIN privilege roles it is a member of.
  await control.query(`
    CREATE ROLE uat_gold_role LOGIN PASSWORD 'fixture-only';
    GRANT pg_read_all_data TO uat_gold_role;
    CREATE ROLE uat_inhousesystems_batch_role NOLOGIN;
    CREATE ROLE uat_workbench_rws_writer NOLOGIN; CREATE ROLE uat_workbench_pdpa_writer NOLOGIN;
    CREATE ROLE uat_inhousesystems_role LOGIN PASSWORD 'fixture-only' IN ROLE uat_inhousesystems_batch_role;
    CREATE ROLE uat_cdb_batch_role NOLOGIN; CREATE ROLE uat_cdb_service_reader NOLOGIN;
    CREATE ROLE uat_cdb_role LOGIN PASSWORD 'fixture-only' IN ROLE uat_cdb_batch_role;
    CREATE ROLE uat_workbench_ca_reader NOLOGIN;
    CREATE ROLE uat_centralised_address_role LOGIN PASSWORD 'fixture-only';
    CREATE ROLE uat_workbench_mastersearch_service NOLOGIN;
    CREATE ROLE uat_mastersearch_role LOGIN PASSWORD 'fixture-only';
    GRANT CREATE ON DATABASE inhousesystems TO uat_inhousesystems_role;
    GRANT CREATE ON DATABASE cdb TO uat_cdb_role;
    GRANT CREATE ON DATABASE centralised_address TO uat_centralised_address_role;
    GRANT CREATE ON DATABASE mastersearch TO uat_mastersearch_role;`);
  await control.end();

  const admin=await connect('gold');
  await admin.query(`
    CREATE SCHEMA gold; CREATE SCHEMA gold_changes; CREATE SCHEMA app_meta;
    CREATE TABLE gold.dim_account(account_id integer,account_number text,customer_id integer,dealer_code text,
      account_group_code text,account_category text,id_number text,account_status text,date_account_open date,
      special_indicator_1 text,special_indicator_2 text,joint_account_customer_id_linkage_1 integer,
      joint_account_customer_id_linkage_2 integer,customer_category_code text);
    INSERT INTO gold.dim_account SELECT i,lpad(i::text,7,'0'),i,'D1','G','INDIVIDUAL','ID'||i,'A',date '2020-01-01',
      NULL,NULL,NULL,NULL,'R' FROM generate_series(1,250) i;
    CREATE TABLE gold.dim_customer(customer_id integer,id_number text,customer_account_type text,name text);
    INSERT INTO gold.dim_customer SELECT i,'ID'||i,'P','Synthetic '||i FROM generate_series(1,250) i;
    CREATE TABLE gold.dim_dealer(dealer_id integer,dealer_code text,name text); INSERT INTO gold.dim_dealer VALUES(1,'D1','Desk');
    CREATE TABLE gold.dim_account_marketinfo(account_id integer,companyid text,branchid text,eafid text,acctno text,acctsbno text,mrktcd text);
    INSERT INTO gold.dim_account_marketinfo VALUES(1,'C','B','E','0000001','0','SG');
    CREATE TABLE gold.fact_client_add(client_add_id integer,account_id integer,clino text,dateup text);
    CREATE TABLE gold.fact_client_change(client_change_id integer,account_id integer,clino text,dateup text);
    CREATE TABLE gold.fact_client_delete(client_delete_id integer,account_id integer,clino text,dateup text);
    INSERT INTO gold.fact_client_add VALUES(1,1,'1','20261217');
    CREATE TABLE gold.subs8_datepf(lbusdt date); INSERT INTO gold.subs8_datepf VALUES('2026-12-16');
    CREATE TABLE gold.subs8_cliadd(clino numeric,ingestion_date date,dateup text,timeup text,catycd text,corpcd text,source_cfd boolean);
    CREATE TABLE gold.subs8_clichg(clino numeric,ingestion_date date,dateup text,timeup text,chgcde text,recno numeric,oldfda text,newfda text,chgdes text,clinm1 text);
    CREATE TABLE gold.subs8_clidel(clino numeric,ingestion_date date,dateup text,timeup text);
    INSERT INTO gold.subs8_cliadd VALUES(1,'2026-12-16','20261216','100000','1','',false);
    INSERT INTO gold.subs8_clidel VALUES(2,'2026-12-16','20261216','100000');
    CREATE TABLE app_meta.source_sync(source text PRIMARY KEY,completed_at timestamptz NOT NULL,row_counts jsonb NOT NULL);
    INSERT INTO app_meta.source_sync VALUES('gold','${publication}','{}');
    CREATE TABLE gold_changes.snapshot_runs(run_id bigint PRIMARY KEY,previous_run_id bigint,source_completed_at timestamptz,
      projection_version integer,subs8_lbusdt date,source_row_counts jsonb);
    CREATE TABLE gold_changes.delta_accounts(run_id bigint,account_id integer,account_number text,PRIMARY KEY(run_id,account_id));
    CREATE TABLE gold_changes.delta_fields(run_id bigint,account_id integer,account_number text,field_name text,change_kind text,
      PRIMARY KEY(run_id,account_id,field_name));
    CREATE VIEW gold_changes.runs AS SELECT * FROM gold_changes.snapshot_runs;
    CREATE VIEW gold_changes.account_deltas AS SELECT * FROM gold_changes.delta_accounts;
    CREATE VIEW gold_changes.field_deltas AS SELECT * FROM gold_changes.delta_fields;
    INSERT INTO gold_changes.snapshot_runs VALUES(1,NULL,'${publication}',1,'2026-12-16','{"subs8_clidel":1}');
    INSERT INTO gold_changes.delta_accounts SELECT 1,i,lpad(i::text,7,'0') FROM generate_series(1,40) i;
    INSERT INTO gold_changes.delta_fields SELECT 1,i,lpad(i::text,7,'0'),'account_status','CHANGED' FROM generate_series(1,40) i;
    CREATE VIEW gold.cdb_daily_accounts AS SELECT a.account_id,a.account_number,a.account_category,a.account_status,
      a.date_account_open,a.special_indicator_1,a.special_indicator_2,a.id_number AS account_id_number,
      ARRAY[a.customer_id,a.joint_account_customer_id_linkage_1,a.joint_account_customer_id_linkage_2] AS member_ids,
      ARRAY[p.id_number] AS member_numbers,p.id_number AS primary_number,p.customer_account_type AS primary_customer_type,
      a.customer_category_code FROM gold.dim_account a LEFT JOIN gold.dim_customer p USING(customer_id);`);

  // Installed consumer objects, as the owner-run SQL leaves them.
  const inhAdmin=await connect('inhousesystems');
  await inhAdmin.query(`
    CREATE SCHEMA gold AUTHORIZATION uat_inhousesystems_role; CREATE SCHEMA gold_delta AUTHORIZATION uat_inhousesystems_role;
    CREATE SCHEMA rws_processing AUTHORIZATION uat_inhousesystems_batch_role;
    CREATE SCHEMA pdpa_daily AUTHORIZATION uat_inhousesystems_batch_role;
    SET ROLE uat_inhousesystems_batch_role;
    CREATE TABLE rws_processing.subs8_clidel(clino numeric,dateup text,timeup text);
    CREATE TABLE pdpa_daily.gold_runs(run_id bigint,source_completed_at timestamptz,subs8_lbusdt date,source_row_counts jsonb);
    CREATE TABLE pdpa_daily.gold_deletes(clino numeric,dateup text,timeup text);
    CREATE TABLE pdpa_daily.cdb_publication(gold_run_id bigint,publication timestamptz,business_date date,completed_at timestamptz);
    CREATE TABLE pdpa_daily.cdb_joint_holder(account_number text,holder_sequence integer,gold_customer_id integer);
    RESET ROLE;`);
  const cdbAdmin=await connect('cdb');
  await cdbAdmin.query(`
    CREATE SCHEMA gold AUTHORIZATION uat_cdb_role; CREATE SCHEMA cdb_daily AUTHORIZATION uat_cdb_role;
    CREATE SCHEMA pdpa_reference AUTHORIZATION uat_cdb_role;
    SET ROLE uat_cdb_role;
    CREATE TABLE cdb_daily.gold_runs(run_id bigint,previous_run_id bigint,source_completed_at timestamptz,
      projection_version integer,subs8_lbusdt date,source_row_counts jsonb);
    CREATE TABLE cdb_daily.gold_fields(run_id bigint,account_id integer,account_number text,field_name text,change_kind text);
    CREATE TABLE cdb_daily.cliadd(clino numeric,dateup text);
    CREATE TABLE pdpa_reference.publication(gold_run_id bigint,publication timestamptz,business_date date,completed_at timestamptz);
    INSERT INTO pdpa_reference.publication VALUES(1,'${publication}','2026-12-16',now());
    CREATE VIEW pdpa_reference.completed_publication AS SELECT * FROM pdpa_reference.publication;
    CREATE VIEW pdpa_reference.joint_holder AS SELECT '0000001'::text AS account_number,1 AS holder_sequence,7 AS gold_customer_id;
    RESET ROLE;`);
  const caAdmin=await connect('centralised_address');
  await caAdmin.query('CREATE SCHEMA ca AUTHORIZATION uat_centralised_address_role');
  await Promise.all([inhAdmin.end(),cdbAdmin.end(),caAdmin.end()]);

  const gold=await connect('gold','uat_gold_role');
  await gold.query('SET default_transaction_read_only=on');
  const inh=await connect('inhousesystems','uat_inhousesystems_role');
  const cdb=await connect('cdb','uat_cdb_role');
  const ca=await connect('centralised_address','uat_centralised_address_role');
  const ms=await connect('mastersearch','uat_mastersearch_role');
  try {
    // RWS then PDPA in inhousesystems: the shared set is copied once per publication.
    let result=await refreshCopies({sources:{gold},target:inh,sets:['inhousesystems','rws'],publication,env,log});
    assert.deepEqual(Object.keys(result),['inhousesystems','rws']);
    assert.equal(await count(inh,'gold.dim_account'),250);
    assert.equal(await count(inh,'gold_delta.account_deltas'),40);
    assert.equal(await count(inh,'rws_processing.subs8_cliadd'),1);
    // An installed copy keeps its own (narrower) columns; a created one has all of the source's.
    const columnsOf=async (client,table)=>(await client.query(`SELECT array_agg(attname::text ORDER BY attnum) AS names FROM pg_attribute
      WHERE attrelid=$1::regclass AND attnum>0 AND NOT attisdropped`,[table])).rows[0].names;
    assert.deepEqual(await columnsOf(inh,'rws_processing.subs8_clidel'),['clino','dateup','timeup']);
    assert.ok((await columnsOf(inh,'rws_processing.subs8_cliadd')).includes('ingestion_date'));
    // Created copies belong to their schema's owner, carry Gold's indexes and grant the readers.
    assert.equal((await inh.query("SELECT tableowner FROM pg_tables WHERE schemaname='rws_processing' AND tablename='subs8_cliadd'")).rows[0].tableowner,'uat_inhousesystems_batch_role');
    assert.equal((await inh.query("SELECT count(*)::int AS n FROM pg_indexes WHERE schemaname='gold' AND tablename='dim_account'")).rows[0].n,
      require('../../../tools/data-import/gold-indexes').filter(([,table])=>table==='dim_account').length);
    for (const role of ['uat_workbench_rws_writer','uat_workbench_pdpa_writer','uat_inhousesystems_batch_role'])
      assert.equal((await inh.query("SELECT has_table_privilege($1,'gold.dim_customer','SELECT') AS ok",[role])).rows[0].ok,true,role);
    assert.equal((await inh.query("SELECT has_table_privilege('uat_workbench_rws_writer','gold.dim_customer','INSERT') AS ok")).rows[0].ok,false);

    const cdbReader=await connect('cdb','uat_cdb_role');
    await cdbReader.query('SET default_transaction_read_only=on');
    result=await refreshCopies({sources:{gold,cdb:cdbReader},target:inh,sets:['inhousesystems','pdpa','pdpa-cdb'],publication,env,log});
    assert.deepEqual(Object.keys(result),['pdpa','pdpa-cdb'],'the shared set is not copied twice');
    assert.equal(await count(inh,'pdpa_daily.gold_deletes'),1);
    assert.equal((await inh.query('SELECT gold_customer_id FROM pdpa_daily.cdb_joint_holder')).rows[0].gold_customer_id,7);
    await cdbReader.end();

    await refreshCopies({sources:{gold},target:cdb,sets:['cdb'],publication,env,log});
    assert.equal(await count(cdb,'cdb_daily.gold_accounts'),250);
    assert.deepEqual((await cdb.query('SELECT member_ids FROM cdb_daily.gold_accounts WHERE account_id=1')).rows[0].member_ids,[1,null,null]);
    assert.equal((await cdb.query("SELECT completed_at::text FROM gold.source_publication WHERE source='gold'")).rows[0].completed_at,publication);
    assert.equal((await cdb.query("SELECT has_table_privilege('uat_cdb_service_reader','gold.dim_account','SELECT') AS ok")).rows[0].ok,true);

    await refreshCopies({sources:{gold},target:ca,sets:['client360'],publication,env,log});
    assert.equal(await count(ca,'ca.dim_customer'),250);
    assert.equal((await ca.query("SELECT has_table_privilege('uat_workbench_ca_reader','ca.account_deltas','SELECT') AS ok")).rows[0].ok,true);
    await refreshCopies({sources:{gold},target:ms,sets:['mastersearch'],publication,env,log});
    assert.equal(await count(ms,'gold.dim_dealer'),1);
    assert.equal(await count(ms,'app_meta.source_sync'),1);

    // The next publication: dimensions are replaced, change history is appended.
    await admin.query(`DELETE FROM gold.dim_account WHERE account_id>200;
      UPDATE app_meta.source_sync SET completed_at='${later}';
      INSERT INTO gold_changes.snapshot_runs VALUES(2,1,'${later}',1,'2026-12-17','{"subs8_clidel":0}');
      INSERT INTO gold_changes.delta_accounts SELECT 2,i,lpad(i::text,7,'0') FROM generate_series(1,5) i;
      INSERT INTO gold_changes.delta_fields SELECT 2,i,lpad(i::text,7,'0'),'account_status','CHANGED' FROM generate_series(1,5) i;`);
    const before=(await inh.query('SELECT count(*)::int AS n FROM gold_delta.account_deltas WHERE run_id=1')).rows[0].n;
    result=await refreshCopies({sources:{gold},target:inh,sets:['inhousesystems'],publication:later,env,log});
    assert.equal(result.inhousesystems['gold_delta.account_deltas'],5,'only the new run is copied');
    assert.equal(before,40);
    assert.equal(await count(inh,'gold_delta.account_deltas'),45);
    assert.equal(await count(inh,'gold.dim_account'),200);
    assert.equal((await inh.query('SELECT max(run_id)::int AS id FROM gold_delta.runs')).rows[0].id,2);
    // A rebuilt source (lower run IDs) is copied in full again.
    await admin.query('DELETE FROM gold_changes.delta_accounts WHERE run_id=2; DELETE FROM gold_changes.snapshot_runs WHERE run_id=2');
    await inh.query("DELETE FROM gold_copy.state WHERE copy_set='inhousesystems'");
    await refreshCopies({sources:{gold},target:inh,sets:['inhousesystems'],publication:later,env,log});
    assert.equal(await count(inh,'gold_delta.account_deltas'),40);

    // A failure rolls the whole set back.
    await admin.query('ALTER VIEW gold_changes.field_deltas RENAME TO field_deltas_hidden');
    await inh.query("DELETE FROM gold_copy.state WHERE copy_set='inhousesystems'");
    await assert.rejects(refreshCopies({sources:{gold},target:inh,sets:['inhousesystems'],publication,env,log}),{code:'GOLD_COPY_SOURCE_MISSING'});
    assert.equal(await count(inh,'gold.dim_account'),200,'rolled back');
    await admin.query('ALTER VIEW gold_changes.field_deltas_hidden RENAME TO field_deltas');

    // Existing foreign tables must be retired first (database/retire-gold-fdw.sql).
    const msAdmin=await connect('mastersearch');
    await msAdmin.query(`CREATE EXTENSION postgres_fdw; CREATE SERVER local_gold FOREIGN DATA WRAPPER postgres_fdw;
      DROP TABLE gold.dim_dealer; CREATE FOREIGN TABLE gold.dim_dealer(dealer_code text) SERVER local_gold;
      DELETE FROM gold_copy.state;`);
    await msAdmin.end();
    await assert.rejects(refreshCopies({sources:{gold},target:ms,sets:['mastersearch'],publication,env,log}),{code:'GOLD_COPY_FOREIGN_TABLE'});
    assert.ok(Object.keys(copySets).length===7);
    console.log('PASS: Gold copies for inhousesystems (RWS, PDPA), CDB, Client 360 and Master Search: full and incremental refresh, installed columns, owners, indexes, grants, skips, rollback and foreign-table refusal.');
  } finally {
    await Promise.allSettled([admin.end(),gold.end(),inh.end(),cdb.end(),ca.end(),ms.end()]);
  }
}
main().catch(error=>{console.error(`Gold copies fixture failed: ${error.code||''} ${error.message}`);process.exitCode=1;});
