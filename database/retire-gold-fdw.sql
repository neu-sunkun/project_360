-- Retires postgres_fdw (local_gold, pdpa_cdb) in one consuming database that was installed with foreign tables:
-- inhousesystems, cdb, centralised_address or mastersearch. The daily jobs replace them with local copies
-- (gold-refresh/gold-copies.cjs). Fresh installations never create foreign tables and do not need this.
--
-- Run once per database, in a maintenance window with that database's services and daily jobs stopped, as a role
-- that owns the foreign servers and is a member of the batch schema owners (normally the database's login after
-- provisioning, database/README.md). Then run the database's daily Job (or recovery) to fill the copies before
-- restarting its services. Rollback: restore the database's pre-change backup; nothing here touches business data.
--
-- What it does, in one transaction:
--   * Foreign tables in the batch schemas (rws_processing, pdpa_daily, cdb_daily) become empty tables with the same
--     columns, owned by the schema's owner, so the business procedures keep their contracts.
--   * Functions whose signature uses one of those row types (e.g. pdpa_daily.publication) are dropped with it and
--     recreated unchanged, with their EXECUTE grants.
--   * Every other foreign table (gold.*, gold_delta.*, Client 360's ca.* and their views) is dropped; the first
--     copy recreates it with Gold's columns, indexes and the readers' grants.
--   * Both foreign servers and every user mapping, with their stored passwords, are dropped.
\set ON_ERROR_STOP on
BEGIN;
SET LOCAL lock_timeout = '15s';
DO $retire$
DECLARE
  item record;
  grantee text;
  kept jsonb := '[]';
  routines jsonb := '[]';
BEGIN
  IF current_database() NOT IN ('inhousesystems','cdb','centralised_address','mastersearch') THEN
    RAISE EXCEPTION 'Run in a database that read Gold or CDB through postgres_fdw';
  END IF;
  FOR item IN
    SELECT n.nspname AS schema_name, c.relname AS table_name, n.nspowner::regrole::text AS owner,
      (SELECT string_agg(format('%I %s',a.attname,format_type(a.atttypid,a.atttypmod)),', ' ORDER BY a.attnum)
         FROM pg_attribute a WHERE a.attrelid=c.oid AND a.attnum>0 AND NOT a.attisdropped) AS columns
    FROM pg_foreign_table f JOIN pg_class c ON c.oid=f.ftrelid JOIN pg_namespace n ON n.oid=c.relnamespace
    WHERE n.nspname IN ('rws_processing','pdpa_daily','cdb_daily')
  LOOP
    kept := kept || to_jsonb(item);
  END LOOP;
  FOR item IN
    SELECT DISTINCT p.oid, pg_get_functiondef(p.oid) AS definition, p.proowner::regrole::text AS owner,
      p.oid::regprocedure::text AS signature,
      (SELECT coalesce(jsonb_agg(CASE WHEN e.grantee=0 THEN 'PUBLIC' ELSE e.grantee::regrole::text END),'[]')
         FROM aclexplode(p.proacl) e WHERE e.privilege_type='EXECUTE' AND e.grantee<>p.proowner) AS grantees
    FROM pg_proc p
    JOIN pg_depend d ON d.classid='pg_proc'::regclass AND d.objid=p.oid AND d.refclassid='pg_type'::regclass
    JOIN pg_type t ON t.oid=d.refobjid
    JOIN pg_foreign_table f ON f.ftrelid=t.typrelid
  LOOP
    routines := routines || jsonb_build_object('definition',item.definition,'owner',item.owner,
      'signature',item.signature,'grantees',item.grantees);
  END LOOP;

  DROP SERVER IF EXISTS local_gold CASCADE;
  DROP SERVER IF EXISTS pdpa_cdb CASCADE;
  IF EXISTS (SELECT FROM pg_foreign_table) THEN
    RAISE EXCEPTION 'Foreign tables remain on another server; review them before retiring postgres_fdw';
  END IF;

  FOR item IN SELECT * FROM jsonb_to_recordset(kept) AS x(schema_name text,table_name text,owner text,columns text) LOOP
    EXECUTE format('SET LOCAL ROLE %s',item.owner);
    EXECUTE format('CREATE TABLE %I.%I (%s)',item.schema_name,item.table_name,item.columns);
    RESET ROLE;
  END LOOP;
  FOR item IN SELECT * FROM jsonb_to_recordset(routines) AS x(definition text,owner text,signature text,grantees jsonb) LOOP
    EXECUTE format('SET LOCAL ROLE %s',item.owner);
    EXECUTE item.definition;
    RESET ROLE;
    FOR grantee IN SELECT jsonb_array_elements_text(item.grantees) LOOP
      EXECUTE format('GRANT EXECUTE ON ROUTINE %s TO %s',item.signature,grantee);
    END LOOP;
  END LOOP;
  RAISE NOTICE 'postgres_fdw retired in %: % batch tables and % functions recreated; the next daily Job fills the copies',
    current_database(), jsonb_array_length(kept), jsonb_array_length(routines);
END $retire$;
COMMIT;
