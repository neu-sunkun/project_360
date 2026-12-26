-- Owner-only compensation. Source receipts and the original DELETE audit remain in place.
CREATE PROCEDURE pdpa_daily.restore_batch(run_to_restore bigint, operator_subject text)
LANGUAGE plpgsql SECURITY DEFINER SET search_path = pg_catalog AS $$
DECLARE
  removed pdpa_daily.removal;
  operation uuid;
BEGIN
  IF nullif(btrim(operator_subject), '') IS NULL OR length(operator_subject) > 256 THEN
    RAISE EXCEPTION 'An identified rollback operator is required';
  END IF;
  PERFORM pg_advisory_xact_lock(360, 4);
  IF (SELECT enabled FROM pdpa_daily.control) THEN RAISE EXCEPTION 'Disable PDPA refresh first'; END IF;
  IF run_to_restore IS DISTINCT FROM (SELECT max(gold_run_id) FROM pdpa_daily.batch WHERE restored_at IS NULL) THEN
    RAISE EXCEPTION 'Restore unrestored batches newest first';
  END IF;
  LOCK TABLE cars.pdpa_clients IN SHARE ROW EXCLUSIVE MODE;
  FOR removed IN SELECT * FROM pdpa_daily.removal WHERE gold_run_id = run_to_restore ORDER BY account_number LOOP
    IF EXISTS (SELECT FROM cars.pdpa_clients p WHERE pdpa_daily.account_number(p.clino) = removed.account_number)
       OR EXISTS (
         SELECT FROM cars.pdpa_audit_log a WHERE pdpa_daily.account_number(a.account_number) = removed.account_number
           AND a.operation_id <> removed.operation_id::text
           AND CASE WHEN a.timestamp_timezone = 'Asia/Singapore' THEN a.occurred_at
                    ELSE a.occurred_at AT TIME ZONE 'UTC' AT TIME ZONE 'Asia/Singapore' END >= removed.deleted_at
       ) THEN
      RAISE EXCEPTION 'Consent or audit events exist after the deletion for %, reconcile manually', removed.account_number;
    END IF;
    operation := gen_random_uuid();
    INSERT INTO cars.pdpa_clients
      SELECT * FROM jsonb_populate_recordset(NULL::cars.pdpa_clients, removed.before_rows);
    CALL pdpa_daily.audit_change(operation, 'CREATE', removed.before_rows, operator_subject);
    UPDATE pdpa_daily.removal SET restored_operation_id = operation
    WHERE (gold_run_id, account_number) = (removed.gold_run_id, removed.account_number);
  END LOOP;
  DELETE FROM pdpa_daily.joint_applicant;
  INSERT INTO pdpa_daily.joint_applicant SELECT * FROM pdpa_daily.plan_joint_applicants();
  UPDATE pdpa_daily.batch SET restored_at = clock_timestamp() WHERE gold_run_id = run_to_restore;
END $$;
