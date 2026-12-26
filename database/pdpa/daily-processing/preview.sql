\set ON_ERROR_STOP on
BEGIN READ ONLY;
SET LOCAL statement_timeout = '2min';
SELECT account_number, events, consent_rows
FROM pdpa_daily.plan_removals(:'publication'::timestamptz, :'after_date'::date);
SELECT applicant_index, outcome, count(*) AS applicant_slots
FROM pdpa_daily.plan_joint_applicants()
GROUP BY applicant_index, outcome ORDER BY applicant_index, outcome;
COMMIT;
