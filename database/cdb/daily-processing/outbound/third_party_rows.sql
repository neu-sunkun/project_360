CREATE OR REPLACE FUNCTION cdb_daily.third_party_outbound_rows(processing_date date) RETURNS SETOF json
LANGUAGE plpgsql STABLE SECURITY DEFINER SET search_path = pg_catalog
SET work_mem = '32MB' SET enable_nestloop = off SET enable_mergejoin = off AS $$
BEGIN
  PERFORM cdb_daily.third_party_outbound_snapshot(processing_date);
  RETURN QUERY
  WITH accounts AS MATERIALIZED (
    SELECT account_id, account_number, account_name, account_group_code, account_status, customer_category_code,
      customer_id, joint_account_customer_id_linkage_1 AS joint_id_1, joint_account_customer_id_linkage_2 AS joint_id_2,
      id_number, dealer_code, date_account_open, last_trade_date
    FROM gold.dim_account
  ), customers AS MATERIALIZED (
    SELECT customer_id, nullif(btrim(id_number), '') AS id_number, residential_address, residential_postal_code,
      residential_country, occupation, employer_name, company_address, company_postal_code, company_country
    FROM gold.dim_customer
  ), mandates AS MATERIALIZED (
    SELECT p.*, a.account_number AS client_number, a.account_id AS client_gold_account_id,
      CASE WHEN app_meta.usable_id(p.id_number) THEN upper(btrim(p.id_number)) END AS person_key
    FROM third_party.authorisation p
    JOIN shared.account s USING (account_id)
    JOIN accounts a ON a.account_id = s.gold_account_id AND a.account_number = s.account_number
    WHERE s.record_status = 'ACTIVE' AND a.account_status NOT IN ('CLOSED', 'C', 'CLOSE')
      AND p.authorisation_status IN ('ACTIVE', 'UNRESOLVED')
      AND (p.valid_to IS NULL OR p.valid_to >= processing_date)
  ), dealers AS (
    SELECT DISTINCT ON (dealer_code) dealer_code, name, ed_name FROM gold.dim_dealer
    ORDER BY dealer_code, is_active DESC NULLS LAST, dealer_id
  ), appointments AS (
    SELECT entity_id, min(occurred_at AT TIME ZONE 'Asia/Singapore') FILTER (WHERE action = 'CREATE') AS created,
      min(source_created_at) AS legacy_created
    FROM third_party.audit_log WHERE entity_table = 'authorisation' AND action IN ('CREATE', 'MIGRATION_BASELINE')
    GROUP BY entity_id
  ), account_lists AS (
    SELECT authorisation_id,
      string_agg(DISTINCT number, ', ' ORDER BY number) FILTER (WHERE kind = 'PERSONAL') AS personal,
      string_agg(DISTINCT number, ', ' ORDER BY number) FILTER (WHERE kind = 'OTHER') AS other_accounts
    FROM (
      SELECT p.authorisation_id, l.link_kind AS kind, a.account_number AS number
      FROM mandates p JOIN third_party.linked_account l USING (authorisation_id)
      LEFT JOIN shared.account s ON s.account_id = l.linked_account_id_ref
      JOIN accounts a ON a.account_id = coalesce(l.linked_gold_account_id, s.gold_account_id)
      WHERE l.link_kind IN ('PERSONAL', 'OTHER') AND (l.link_kind <> 'OTHER' OR a.account_status NOT IN ('CLOSED', 'C', 'CLOSE'))
        AND (l.link_kind <> 'OTHER' OR a.account_number <> p.client_number)
      UNION ALL
      SELECT p.authorisation_id, 'PERSONAL', a.account_number
      FROM mandates p JOIN accounts a ON a.customer_id = p.gold_customer_id
      WHERE coalesce(a.account_group_code, '') NOT IN ('RMCOM', 'RMCOL')
      UNION ALL
      SELECT p.authorisation_id, 'OTHER', other.client_number
      FROM mandates p JOIN mandates other ON other.person_key = p.person_key
      WHERE other.client_number <> p.client_number
        AND (p.gold_customer_id IS NULL OR other.gold_customer_id IS NULL OR p.gold_customer_id = other.gold_customer_id)
    ) links GROUP BY authorisation_id
  ), risks AS (
    SELECT authorisation_id,
      string_agg(DISTINCT r.description, ', ' ORDER BY r.description) FILTER (WHERE a.kind = 'AML') AS aml,
      string_agg(DISTINCT r.description, ', ' ORDER BY r.description) FILTER (WHERE a.kind = 'TAX') AS tax
    FROM (
      SELECT authorisation_id, risk_type_id, 'AML' AS kind FROM third_party.risk_assessment
      UNION ALL SELECT authorisation_id, risk_type_id, 'TAX' FROM third_party.tax_risk_assessment
    ) a JOIN ref.risk_type r USING (risk_type_id) GROUP BY authorisation_id
  ), relationships AS (
    SELECT authorisation_id, coalesce(nullif(r.relationship_text,''), t.description) AS label,
      r.relationship_context_code AS kind, r.related_holder_sequence AS holder
    FROM third_party.relationship r LEFT JOIN ref.relationship_type t USING (relationship_type_id)
  ), relationship_columns AS (
    SELECT authorisation_id,
      string_agg(DISTINCT label, ', ' ORDER BY label) FILTER (WHERE kind = 'HOLDER_TO_AUTHORISED_PERSON' AND holder = 1) AS tp1,
      string_agg(DISTINCT label, ', ' ORDER BY label) FILTER (WHERE kind = 'HOLDER_TO_AUTHORISED_PERSON' AND holder = 2) AS tp2,
      string_agg(DISTINCT label, ', ' ORDER BY label) FILTER (WHERE kind = 'HOLDER_TO_AUTHORISED_PERSON' AND holder = 3) AS tp3,
      string_agg(DISTINCT label, ', ' ORDER BY label) FILTER (WHERE kind = 'HOLDER_TO_TR' AND holder = 1) AS tr1,
      string_agg(DISTINCT label, ', ' ORDER BY label) FILTER (WHERE kind = 'HOLDER_TO_TR' AND holder = 2) AS tr2,
      string_agg(DISTINCT label, ', ' ORDER BY label) FILTER (WHERE kind = 'HOLDER_TO_TR' AND holder = 3) AS tr3,
      string_agg(DISTINCT label, ', ' ORDER BY label) FILTER (WHERE kind = 'AUTHORISED_PERSON_TO_TR' AND holder = 1) AS tp_tr
    FROM relationships GROUP BY authorisation_id
  ), emails AS (
    SELECT authorisation_id, max(email_address) FILTER (WHERE is_primary) AS main_email
    FROM third_party.email_address WHERE record_status = 'ACTIVE' GROUP BY authorisation_id
  ), access AS (
    SELECT a.authorisation_id, a.is_primary, e.is_primary AS email_primary, e.email_address,
      coalesce(t.description, nullif(a.source_access_text,'')) AS access_label
    FROM third_party.access_grant a LEFT JOIN ref.access_type t USING (access_type_id)
    LEFT JOIN third_party.email_address e ON e.email_id = a.email_id AND e.authorisation_id = a.authorisation_id
      AND e.record_status = 'ACTIVE'
    WHERE (a.email_id IS NULL OR e.email_id IS NOT NULL)
      AND (a.valid_from IS NULL OR a.valid_from <= processing_date)
      AND (a.valid_to IS NULL OR a.valid_to >= processing_date)
  ), access_columns AS (
    SELECT authorisation_id,
      string_agg(DISTINCT access_label, ', ' ORDER BY access_label) FILTER (WHERE is_primary) AS main_access,
      string_agg(DISTINCT email_address || '(' || access_label || ')', ', '
        ORDER BY email_address || '(' || access_label || ')') FILTER (WHERE NOT email_primary) AS additional_access
    FROM access GROUP BY authorisation_id
  )
  SELECT json_build_array(
    a.account_number, a.account_name,
    CASE WHEN cdb_daily.account_type(a.customer_category_code, a.account_number) = 'joint' THEN concat_ws('/', coalesce(c.id_number, nullif(btrim(a.id_number), '')), j1.id_number, j2.id_number)
         ELSE coalesce(c.id_number, nullif(btrim(a.id_number), '')) END,
    a.dealer_code, d.name, d.ed_name,
    to_char(a.date_account_open, 'DD/MM/YYYY'),
    CASE WHEN a.last_trade_date NOT IN (DATE '0001-01-01', DATE '1900-01-01') THEN to_char(a.last_trade_date, 'DD/MM/YYYY') END,
    address.residential[1], address.residential[2], address.residential[3], address.residential[4],
    c.residential_postal_code, c.residential_country, c.occupation, c.employer_name,
    address.employer[1], address.employer[2], address.employer[3], address.employer[4], c.company_postal_code, c.company_country,
    st.static_values->>'full_name', st.static_values->>'gender_code', to_char((st.static_values->>'date_of_birth')::date, 'DD/MM/YYYY'),
    st.static_values->>'nationality', coalesce(birth.country_name, st.static_values->>'country_of_birth_code'), p.id_number,
    to_char(coalesce(ap.legacy_created, ap.created), 'DD/MM/YYYY'), l.personal, l.other_accounts,
    nullif(concat_ws(' ', nullif(st.static_values->>'address_line_1',''), nullif(st.static_values->>'address_line_2',''),
      nullif(st.static_values->>'address_line_3',''), nullif(st.static_values->>'address_line_4','')), ''),
    st.static_values->>'address_postal_code', coalesce(residence.country_name, st.static_values->>'country_of_residence_code'),
    coalesce(residence.country_name, st.static_values->>'country_of_residence_code'),
    risk.aml, risk.tax, CASE WHEN p.is_ex_delinquent THEN 'Yes' ELSE 'No' END,
    CASE WHEN p.is_ex_bankrupt THEN 'Yes' ELSE 'No' END, CASE WHEN p.is_delinquent THEN 'Yes' ELSE 'No' END,
    CASE WHEN p.is_bankrupt THEN 'Yes' ELSE 'No' END, p.pershing_account_number,
    CASE WHEN p.is_power_of_attorney THEN 'Yes' ELSE 'No' END, p.remarks,
    rel.tp1, rel.tp2, rel.tp3, rel.tr1, rel.tr2, rel.tr3, rel.tp_tr,
    coalesce(e.main_email, st.static_values->>'email_address'), ua.main_access, ua.additional_access
  )
  FROM mandates p
  JOIN accounts a ON a.account_id = p.client_gold_account_id
  LEFT JOIN customers c ON c.customer_id = a.customer_id
  LEFT JOIN customers j1 ON j1.customer_id = a.joint_id_1
  LEFT JOIN customers j2 ON j2.customer_id = a.joint_id_2
  CROSS JOIN LATERAL (SELECT regexp_split_to_array(c.residential_address, E'\\r?\\n') AS residential,
    regexp_split_to_array(c.company_address, E'\\r?\\n') AS employer) address
  LEFT JOIN dealers d USING (dealer_code)
  LEFT JOIN third_party.person_static st ON st.authorisation_id = p.authorisation_id
  LEFT JOIN ref.country birth ON birth.country_code = st.static_values->>'country_of_birth_code'
  LEFT JOIN ref.country residence ON residence.country_code = st.static_values->>'country_of_residence_code'
  LEFT JOIN appointments ap ON ap.entity_id = p.authorisation_id
  LEFT JOIN account_lists l ON l.authorisation_id = p.authorisation_id
  LEFT JOIN risks risk ON risk.authorisation_id = p.authorisation_id
  LEFT JOIN relationship_columns rel ON rel.authorisation_id = p.authorisation_id
  LEFT JOIN emails e ON e.authorisation_id = p.authorisation_id
  LEFT JOIN access_columns ua ON ua.authorisation_id = p.authorisation_id
  ORDER BY a.account_number COLLATE "C", p.authorisation_id;
END $$;
