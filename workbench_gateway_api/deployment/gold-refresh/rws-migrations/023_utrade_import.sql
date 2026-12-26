\set ON_ERROR_STOP on
BEGIN;
SET LOCAL lock_timeout = '15s';
DO $$ BEGIN
  IF current_database() NOT IN ('inhousesystems','rws_processing_test') THEN
    RAISE EXCEPTION 'Run in inhousesystems or rws_processing_test';
  END IF;
  EXECUTE format('GRANT TEMPORARY ON DATABASE %I TO rws_batch_runner',current_database());
END $$;
SET LOCAL ROLE inhousesystems_batch_role;

CREATE TABLE rws_processing.utrade_import_file (
  file_id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  file_date date NOT NULL UNIQUE,
  source_sha256 text NOT NULL CHECK (source_sha256 ~ '^[0-9a-f]{64}$'),
  gold_run_id bigint NOT NULL,
  acknowledgment_date date NOT NULL,
  loaded_at timestamptz NOT NULL DEFAULT clock_timestamp()
);

CREATE TABLE rws_processing.utrade_import_row (
  file_id bigint NOT NULL REFERENCES rws_processing.utrade_import_file,
  row_number integer NOT NULL CHECK (row_number > 0),
  source_account_number text NOT NULL,
  account_number text NOT NULL,
  source_account_name text NOT NULL,
  source_nric text,
  source_email text,
  channel_type text NOT NULL,
  source_acknowledgment_text text NOT NULL,
  PRIMARY KEY (file_id,row_number)
);

CREATE TABLE rws_processing.utrade_import_exception (
  file_id bigint NOT NULL,
  row_number integer NOT NULL,
  reason text NOT NULL CHECK (reason IN ('ACCOUNT_IN_GOLD_MISSING_RWS','ACCOUNT_NOT_FOUND_IN_GOLD')),
  gold_account_id integer,
  gold_customer_id integer,
  gold_primary_id_number text,
  PRIMARY KEY (file_id,row_number),
  FOREIGN KEY (file_id,row_number) REFERENCES rws_processing.utrade_import_row
);

CREATE VIEW rws_processing.utrade_import_status AS
SELECT f.*,
       (SELECT count(*) FROM rws_processing.utrade_import_row r WHERE r.file_id=f.file_id) AS staged_rows,
       (SELECT count(*) FROM rws_processing.utrade_import_exception e WHERE e.file_id=f.file_id
          AND e.reason='ACCOUNT_IN_GOLD_MISSING_RWS') AS known_exceptions,
       (SELECT count(*) FROM rws_processing.utrade_import_exception e WHERE e.file_id=f.file_id
          AND e.reason='ACCOUNT_NOT_FOUND_IN_GOLD') AS unknown_exceptions
FROM rws_processing.utrade_import_file f;

CREATE FUNCTION rws_processing.import_utrade_file(p_file_date date,p_sha256 text,p_rows jsonb)
RETURNS jsonb
LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog AS $$
DECLARE receipt rws_processing.utrade_import_file%ROWTYPE;
  publication record;
  outcome text;
  result jsonb;
BEGIN
  IF p_file_date IS NULL OR p_sha256 IS NULL OR p_sha256 !~ '^[0-9a-f]{64}$'
     OR jsonb_typeof(p_rows) IS DISTINCT FROM 'array' THEN
    RAISE EXCEPTION 'Invalid UTRADE file metadata';
  END IF;

  -- Serialize with the SUBS8 batch and with concurrent imports of the same file.
  PERFORM pg_advisory_xact_lock(hashtextextended('rws-processing',0));
  SELECT * INTO receipt FROM rws_processing.utrade_import_file WHERE file_date=p_file_date;
  IF FOUND THEN
    IF receipt.source_sha256 <> p_sha256 THEN
      RETURN jsonb_build_object('status','FILE_CHANGED','file_date',p_file_date);
    END IF;
    outcome='ALREADY_IMPORTED';
  ELSE
    SELECT g.run_id,g.subs8_lbusdt INTO publication
    FROM gold_delta.runs g
    WHERE g.business_date=p_file_date AND g.subs8_lbusdt IS NOT NULL
      AND EXISTS (SELECT FROM rws_processing.batch_run b WHERE b.gold_run_id=g.run_id
          AND b.processing_date=p_file_date AND b.status IN ('APPLIED','WITH_EXCEPTIONS'))
    ORDER BY g.run_id DESC LIMIT 1;
    IF NOT FOUND THEN
      RETURN jsonb_build_object('status','RWS_PUBLICATION_NOT_READY','file_date',p_file_date);
    END IF;

    -- Each invocation processes one load of one dated file, including historical replays.
    INSERT INTO rws_processing.utrade_import_file(file_date,source_sha256,gold_run_id,acknowledgment_date)
    VALUES(p_file_date,p_sha256,publication.run_id,publication.subs8_lbusdt) RETURNING * INTO receipt;

    INSERT INTO rws_processing.utrade_import_row(
      file_id,row_number,source_account_number,account_number,source_account_name,
      source_nric,source_email,channel_type,source_acknowledgment_text)
    SELECT receipt.file_id, ordinal, item->>'acctno',
           rws_processing.canonical_account_no(btrim(item->>'acctno')), item->>'name',
           nullif(item->>'nric',''),nullif(item->>'email',''),btrim(item->>'channel'),item->>'ack'
    FROM jsonb_array_elements(p_rows) WITH ORDINALITY AS input(item,ordinal);

    INSERT INTO rws_processing.utrade_import_exception(
      file_id,row_number,reason,gold_account_id,gold_customer_id,gold_primary_id_number)
    SELECT r.file_id,r.row_number,
           CASE WHEN a.account_id IS NULL THEN 'ACCOUNT_NOT_FOUND_IN_GOLD' ELSE 'ACCOUNT_IN_GOLD_MISSING_RWS' END,
           a.account_id,c.customer_id,
           CASE WHEN rws_processing.usable_id(c.id_number) THEN btrim(c.id_number) END
    FROM rws_processing.utrade_import_row r
    LEFT JOIN gold.dim_account a ON a.account_number=r.account_number
    LEFT JOIN gold.dim_customer c ON c.customer_id=a.customer_id
    WHERE r.file_id=receipt.file_id AND NOT EXISTS (
      SELECT FROM rws.rws_clients existing
      WHERE (CASE WHEN existing.acctno::text ~ '^[0-9]{1,7}$'
        THEN pg_catalog.lpad(existing.acctno::text,7,'0') ELSE existing.acctno::text END)=r.account_number
    );
    outcome='IMPORTED';
  END IF;

  SELECT jsonb_build_object(
    'status',outcome,'file_date',s.file_date,'gold_run_id',s.gold_run_id,
    'acknowledgment_date',s.acknowledgment_date,'staged_rows',s.staged_rows,
    'existing_rws',s.staged_rows-s.known_exceptions-s.unknown_exceptions,
    'known_exceptions',s.known_exceptions,'unknown_exceptions',s.unknown_exceptions)
  INTO result FROM rws_processing.utrade_import_status s WHERE s.file_id=receipt.file_id;
  RETURN result;
END $$;

REVOKE ALL ON FUNCTION rws_processing.import_utrade_file(date,text,jsonb) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION rws_processing.import_utrade_file(date,text,jsonb) TO rws_batch_runner;
RESET ROLE;
COMMIT;
