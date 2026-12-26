CREATE FUNCTION cdb_daily.risk_code(p_code text) RETURNS text
LANGUAGE sql IMMUTABLE SET search_path=pg_catalog AS $$
  SELECT regexp_replace(upper(btrim(p_code)), '^RA([0-9]+)$', 'R\1');
$$;

-- A code must be in the existing account-scope catalogue. Non-indicator
-- reasons and holder/person reasons are outside this reconciliation.
CREATE VIEW cdb_daily.indicator_catalogue AS
SELECT r.risk_type_id,r.risk_area,s.domain_schema,
       cdb_daily.risk_code(coalesce(nullif(btrim(r.risk_code),''),r.item_code)) AS code,
       r.is_active AND s.is_active AS active
FROM ref.risk_type r JOIN ref.risk_type_scope s USING(risk_type_id)
WHERE s.subject_kind='ACCOUNT'
  AND cdb_daily.risk_code(coalesce(nullif(btrim(r.risk_code),''),r.item_code))
      ~ '^(R[0-9]+|XCY|RCY|CY[12]?|B|@|[$])$';

\ir classify_risk.sql

CREATE FUNCTION cdb_daily.start_audit(p_batch cdb_daily.batch,p_item cdb_daily.work_item,p_account uuid)
RETURNS uuid LANGUAGE plpgsql SET search_path=pg_catalog AS $$
DECLARE operation uuid;
DECLARE evidence jsonb;
BEGIN
  INSERT INTO audit.operation(operation_kind,actor_subject,actor_provider,actor_display_name,database_principal,reason)
  VALUES('BUSINESS','cdb-daily-gold','SYSTEM','CDB daily GOLD processing',session_user,
         'GOLD business date '||p_batch.business_date)
  RETURNING operation_id INTO operation;
  PERFORM set_config('cdb.operation_id',operation::text,true);
  evidence:=jsonb_build_object('gold_run_id',p_batch.gold_run_id,'gold_account_id',p_item.gold_account_id,
                               'business_date',p_batch.business_date,'source_paths',p_item.source_paths);
  INSERT INTO audit.reference_snapshot(operation_id,account_id,gold_publication_marker,
                                       source_record_refs,consulted_fields,reference_fingerprint)
  VALUES(operation,p_account,p_batch.publication,evidence,
         ARRAY['account status','legal holders','special_indicator_1','special_indicator_2'],
         encode(sha256(convert_to(evidence::text,'UTF8')),'hex'));
  RETURN operation;
END $$;

CREATE FUNCTION cdb_daily.has_separate_links(p_account uuid,p_gold integer,p_number text)
RETURNS boolean LANGUAGE sql STABLE SET search_path=pg_catalog AS $$
  SELECT EXISTS(SELECT 1 FROM third_party.authorisation WHERE account_id=p_account)
      OR EXISTS(SELECT 1 FROM third_party.linked_account
                WHERE linked_account_id_ref=p_account OR linked_gold_account_id=p_gold)
      OR EXISTS(SELECT 1 FROM estate_trustee.estate_profile WHERE account_id=p_account)
      OR EXISTS(SELECT 1 FROM estate_trustee.trustee_assignment WHERE account_id=p_account)
      OR EXISTS(SELECT 1 FROM da_sub.account WHERE account_number=p_number);
$$;

CREATE PROCEDURE cdb_daily.create_profile(p_domain text,p_account uuid,p_identity text,p_gold cdb_daily.gold_accounts)
LANGUAGE plpgsql SET search_path=pg_catalog AS $$
BEGIN
  IF p_domain='individual' THEN
    INSERT INTO individual.account_profile(account_id,account_number,id_number)
    VALUES(p_account,p_gold.account_number,p_identity);
  ELSIF p_domain='joint' THEN
    INSERT INTO joint.account_profile(account_id,account_number) VALUES(p_account,p_gold.account_number);
    INSERT INTO joint.holder(account_id,account_number,gold_customer_id,id_number,holder_sequence)
    SELECT p_account,p_gold.account_number,m.customer_id,m.id_number,
           row_number() OVER(ORDER BY m.slot)::integer
    FROM unnest(p_gold.member_ids,p_gold.member_numbers) WITH ORDINALITY AS m(customer_id,id_number,slot)
    WHERE m.customer_id IS NOT NULL;
  ELSE
    RAISE EXCEPTION 'Corporate creation is manual';
  END IF;
END $$;

-- Return whether rows or flags differ. A planning call with p_apply=false
-- avoids creating an audit operation for an unchanged account.
CREATE FUNCTION cdb_daily.sync_risk(p_domain text,p_account uuid,p_codes text[],p_types uuid[],p_apply boolean)
RETURNS boolean LANGUAGE plpgsql SET search_path=pg_catalog AS $$
DECLARE
  family text;
  target text;
  desired uuid[];
  add_types uuid[];
  remove_assignments uuid[];
  any_tags boolean;
  aml boolean;
  tax boolean;
  old_aml boolean;
  old_tax boolean;
  changed boolean:=false;
BEGIN
  IF p_domain NOT IN ('individual','joint','corporate') THEN RAISE EXCEPTION 'Invalid risk domain'; END IF;
  FOREACH family IN ARRAY ARRAY['AML','TAX'] LOOP
    target:=CASE WHEN p_domain='individual' THEN '' ELSE 'account_' END
        || CASE WHEN family='TAX' THEN 'tax_' ELSE '' END ||'risk_assessment';
    desired:=ARRAY(SELECT risk_type_id FROM ref.risk_type WHERE risk_type_id=ANY(p_types) AND risk_area=family);
    EXECUTE format(
      'SELECT ARRAY(SELECT a.risk_assignment_id FROM %1$I.%2$I a
         JOIN cdb_daily.indicator_catalogue c ON c.risk_type_id=a.risk_type_id AND c.domain_schema=$2
         WHERE a.account_id=$1 AND NOT(c.code=ANY($3))),
       ARRAY(SELECT c.risk_type_id FROM cdb_daily.indicator_catalogue c
         WHERE c.domain_schema=$2 AND c.risk_type_id=ANY($4) AND NOT EXISTS(
           SELECT 1 FROM %1$I.%2$I a JOIN cdb_daily.indicator_catalogue current_code
             ON current_code.risk_type_id=a.risk_type_id AND current_code.domain_schema=$2
           WHERE a.account_id=$1 AND current_code.code=c.code))',p_domain,target)
      INTO remove_assignments,add_types USING p_account,p_domain,p_codes,desired;
    changed:=changed OR cardinality(remove_assignments)>0 OR cardinality(add_types)>0;
    EXECUTE format('SELECT EXISTS(SELECT 1 FROM %I.%I WHERE account_id=$1 AND NOT(risk_assignment_id=ANY($2)))',p_domain,target)
      INTO any_tags USING p_account,remove_assignments;
    any_tags:=any_tags OR cardinality(add_types)>0;
    IF family='AML' THEN aml:=any_tags; ELSE tax:=any_tags; END IF;
    IF p_apply THEN
      IF cardinality(remove_assignments)>0 THEN
        EXECUTE format('DELETE FROM %I.%I WHERE risk_assignment_id=ANY($1)',p_domain,target) USING remove_assignments;
      END IF;
      IF cardinality(add_types)>0 THEN
        EXECUTE format('INSERT INTO %I.%I(account_id,risk_type_id) SELECT $1,unnest($2)',p_domain,target)
          USING p_account,add_types;
      END IF;
    END IF;
  END LOOP;
  EXECUTE format('SELECT is_high_aml_risk,is_high_tax_aml_risk FROM %I.account_profile WHERE account_id=$1',p_domain)
    INTO old_aml,old_tax USING p_account;
  IF old_aml IS DISTINCT FROM aml OR old_tax IS DISTINCT FROM tax THEN
    changed:=true;
    IF p_apply THEN
      EXECUTE format('UPDATE %I.account_profile SET is_high_aml_risk=$2,is_high_tax_aml_risk=$3 WHERE account_id=$1',p_domain)
        USING p_account,aml,tax;
    END IF;
  END IF;
  RETURN changed;
END $$;
