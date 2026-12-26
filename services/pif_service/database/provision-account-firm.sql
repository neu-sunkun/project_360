-- Owner-run mapping from an authoritative register. Supply account_number and firm_key as psql variables.
-- A change applies to future notices; existing notice snapshots stay immutable.
BEGIN;
INSERT INTO pif.portal_account_firm(account_number,firm_key) VALUES(:'account_number',:'firm_key')
ON CONFLICT(account_number) DO UPDATE SET firm_key=EXCLUDED.firm_key;
COMMIT;
