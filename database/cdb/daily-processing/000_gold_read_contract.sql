\set ON_ERROR_STOP on
BEGIN;
DO $$ BEGIN
  IF current_database() <> 'gold' THEN RAISE EXCEPTION 'Install the source view in gold'; END IF;
END $$;

-- Resolve memberships once at the source. CDB still verifies every copied ID
-- using its existing registry and holder triggers.
CREATE OR REPLACE VIEW gold.cdb_daily_accounts AS
SELECT a.account_id, a.account_number, a.account_category, a.account_status,
       a.date_account_open, a.special_indicator_1, a.special_indicator_2,
       a.id_number AS account_id_number,
       ARRAY[a.customer_id, a.joint_account_customer_id_linkage_1,
             a.joint_account_customer_id_linkage_2] AS member_ids,
       ARRAY[p.id_number, j1.id_number, j2.id_number] AS member_numbers,
       regexp_replace(p.id_number, '^[[:space:]]+|[[:space:]]+$', '', 'g') AS primary_number,
       p.customer_account_type AS primary_customer_type, a.customer_category_code
FROM gold.dim_account a
LEFT JOIN gold.dim_customer p ON p.customer_id=a.customer_id
LEFT JOIN gold.dim_customer j1 ON j1.customer_id=a.joint_account_customer_id_linkage_1
LEFT JOIN gold.dim_customer j2 ON j2.customer_id=a.joint_account_customer_id_linkage_2;
-- The CDB Job copies this view into cdb_daily.gold_accounts, reading Gold as gold_role.
REVOKE ALL ON gold.cdb_daily_accounts FROM PUBLIC;
COMMIT;
