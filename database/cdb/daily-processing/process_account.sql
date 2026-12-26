CREATE OR REPLACE PROCEDURE cdb_daily.evaluate_account(p_batch cdb_daily.batch,INOUT p_item cdb_daily.work_item)
LANGUAGE plpgsql SET search_path=pg_catalog AS $$
DECLARE
  source cdb_daily.gold_accounts;
  registry shared.account;
  account_key uuid;
  identity_number text;
  profile_exists boolean:=false;
  is_creation boolean:=false;
  is_removal boolean:='CLIDEL'=ANY(p_item.source_paths);
  risk_event boolean:=p_item.source_paths && ARRAY['CLICHG64','SPECIND2'];
  risk record;
  operation uuid;
  result text:='SKIPPED';
  detail text;
BEGIN
  <<decision>>
  BEGIN
    EXIT decision WHEN p_item.account_type IS NULL;
    SELECT * INTO STRICT source FROM cdb_daily.gold_accounts WHERE account_id=p_item.gold_account_id;

    -- Use the same registry/account locks as the interactive create/edit flow.
    PERFORM pg_advisory_xact_lock(hashtextextended('cdb-gold-account:'||source.account_id,0));
    SELECT * INTO registry FROM shared.account WHERE gold_account_id=source.account_id;
    IF registry.account_id IS NOT NULL THEN
      PERFORM pg_advisory_xact_lock(hashtextextended('cdb-account:'||registry.account_id,0));
      SELECT * INTO STRICT registry FROM shared.account WHERE account_id=registry.account_id FOR UPDATE;
      EXIT decision WHEN registry.record_status='ARCHIVED';
      IF registry.account_type_code<>upper(p_item.account_type)
         OR registry.account_number IS DISTINCT FROM source.account_number THEN
        detail:='REGISTRY_TYPE_OR_NUMBER_CONFLICT'; EXIT decision;
      END IF;
      EXECUTE format('SELECT EXISTS(SELECT 1 FROM %I.account_profile WHERE account_id=$1)',p_item.account_type)
        INTO profile_exists USING registry.account_id;
    END IF;

    IF is_removal THEN
      EXIT decision WHEN NOT profile_exists;
      IF source.account_status IS DISTINCT FROM 'CLOSED' THEN
        detail:='GOLD_DOES_NOT_CONFIRM_CLOSURE'; EXIT decision;
      END IF;
      IF cdb_daily.has_separate_links(registry.account_id,source.account_id,source.account_number) THEN
        detail:='CLOSURE_HAS_SEPARATE_LINKS'; EXIT decision;
      END IF;
      operation:=cdb_daily.start_audit(p_batch,p_item,registry.account_id);
      UPDATE shared.account SET record_status='ARCHIVED' WHERE account_id=registry.account_id;
      result:='ARCHIVED';
      EXIT decision;
    END IF;

    EXIT decision WHEN source.account_status IS NULL OR source.account_status='CLOSED';
    IF NOT profile_exists THEN
      IF p_item.account_type='corporate' THEN result:='MANUAL_CORPORATE'; EXIT decision; END IF;
      is_creation:=CASE p_item.account_type
        WHEN 'individual' THEN p_item.source_paths && ARRAY['OPENED','CLICHG64','SPECIND2','RELATED']
        WHEN 'joint' THEN p_item.source_paths && ARRAY['CLIADD','CLICHG','CLICHG64','RELATED'] END;
    END IF;
    EXIT decision WHEN NOT is_creation AND NOT (profile_exists AND risk_event);
    SELECT * INTO STRICT risk FROM cdb_daily.classify_risk(p_item.account_type,source.special_indicator_1,source.special_indicator_2);
    IF risk.hold_reason IS NOT NULL THEN detail:=risk.hold_reason; EXIT decision; END IF;

    IF is_creation THEN
      EXIT decision WHEN p_item.account_type='individual' AND NOT ('RELATED'=ANY(p_item.source_paths))
                         AND cardinality(risk.codes)=0;
      identity_number:=CASE WHEN app_meta.usable_id(source.member_numbers[1]) THEN source.member_numbers[1]
                            ELSE source.account_id_number END;
      IF NOT coalesce(app_meta.usable_id(identity_number),false)
         OR coalesce(source.primary_customer_type,'') NOT IN ('1','2')
         OR (p_item.account_type='individual' AND (source.primary_customer_type<>'1'
             OR cardinality(array_remove(source.member_ids,NULL))<>1))
         OR (p_item.account_type='joint' AND (cdb_daily.identity_set(source.member_numbers,source.member_ids) IS NULL
             OR source.member_ids[1] IS NULL)) THEN
        detail:='UNVERIFIED_GOLD_IDENTITY_OR_HOLDERS'; EXIT decision;
      END IF;
      IF registry.account_id IS NOT NULL AND registry.id_number IS DISTINCT FROM identity_number THEN
        detail:='EXISTING_IDENTITY_LEFT_UNCHANGED'; EXIT decision;
      END IF;
      account_key:=coalesce(registry.account_id,gen_random_uuid());
      operation:=cdb_daily.start_audit(p_batch,p_item,account_key);
      IF registry.account_id IS NULL THEN
        INSERT INTO shared.account(account_id,gold_account_id,account_number,id_number,account_type_code)
        VALUES(account_key,source.account_id,source.account_number,identity_number,upper(p_item.account_type));
      END IF;
      CALL cdb_daily.create_profile(p_item.account_type,account_key,identity_number,source);
      PERFORM cdb_daily.sync_risk(p_item.account_type,account_key,risk.codes,risk.risk_types,true);
      result:='CREATED';
    ELSIF cdb_daily.sync_risk(p_item.account_type,registry.account_id,risk.codes,risk.risk_types,false) THEN
      operation:=cdb_daily.start_audit(p_batch,p_item,registry.account_id);
      PERFORM cdb_daily.sync_risk(p_item.account_type,registry.account_id,risk.codes,risk.risk_types,true);
      result:='UPDATED_RISK';
    ELSE
      result:='UNCHANGED_RISK';
    END IF;
  END decision;

  p_item.outcome:=CASE WHEN detail IS NULL THEN result ELSE 'HELD' END;
  p_item.hold_reason:=detail;
  p_item.operation_id:=operation;
END $$;

CREATE OR REPLACE PROCEDURE cdb_daily.process_account(p_batch cdb_daily.batch,p_item cdb_daily.work_item)
LANGUAGE plpgsql SET search_path=pg_catalog AS $$
BEGIN
  CALL cdb_daily.evaluate_account(p_batch,p_item);
  UPDATE cdb_daily.work_item SET outcome=p_item.outcome,hold_reason=p_item.hold_reason,operation_id=p_item.operation_id
    WHERE gold_run_id=p_batch.gold_run_id AND account_number=p_item.account_number;
END $$;
