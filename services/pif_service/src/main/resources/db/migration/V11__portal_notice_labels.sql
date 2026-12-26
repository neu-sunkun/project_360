-- Match the existing order/editor label contract without narrowing valid source values.
-- Widening varchar to text is metadata-only in PostgreSQL; run under the normal migration gate.
ALTER TABLE portal_notice ALTER COLUMN client_name TYPE TEXT;
ALTER TABLE portal_notice ALTER COLUMN product TYPE TEXT;
