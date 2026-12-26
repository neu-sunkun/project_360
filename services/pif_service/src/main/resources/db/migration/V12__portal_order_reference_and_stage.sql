-- PIF presentation reference is independent of the linked Workflow Case number.
ALTER TABLE pif_order ADD COLUMN reference VARCHAR(40);
ALTER TABLE pif_order ADD COLUMN client_accepted_at TIMESTAMPTZ;

CREATE TABLE order_reference_counter (
    reference_month VARCHAR(7) PRIMARY KEY,
    last_number INTEGER NOT NULL CHECK (last_number BETWEEN 1 AND 9999)
);

-- Existing orders receive stable references in creation order, per Singapore month.
DO $$ BEGIN
    IF EXISTS (SELECT 1 FROM pif_order GROUP BY to_char(created_at AT TIME ZONE 'Asia/Singapore','YYYY-MM') HAVING count(*) > 9999) THEN
        RAISE EXCEPTION 'PIF reference capacity exceeded for an existing month';
    END IF;
END $$;
WITH numbered AS (
    SELECT id,to_char(created_at AT TIME ZONE 'Asia/Singapore','YYYY-MM') AS month,
           row_number() OVER (PARTITION BY to_char(created_at AT TIME ZONE 'Asia/Singapore','YYYY-MM') ORDER BY created_at,id) AS number
    FROM pif_order
)
UPDATE pif_order o SET reference='PIF-'||n.month||'-'||lpad(n.number::text,4,'0') FROM numbered n WHERE o.id=n.id;
INSERT INTO order_reference_counter(reference_month,last_number)
SELECT to_char(created_at AT TIME ZONE 'Asia/Singapore','YYYY-MM'),count(*)::integer
FROM pif_order GROUP BY 1;
ALTER TABLE pif_order ALTER COLUMN reference SET NOT NULL;
ALTER TABLE pif_order ADD CONSTRAINT uq_pif_order_reference UNIQUE(reference);
ALTER TABLE pif_order ADD CONSTRAINT ck_pif_order_reference CHECK (reference ~ '^PIF-[0-9]{4}-(0[1-9]|1[0-2])-[0-9]{4}$');

CREATE FUNCTION assign_pif_order_reference() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE reference_month text; next_number integer;
BEGIN
    IF TG_OP='UPDATE' THEN
        IF NEW.reference IS DISTINCT FROM OLD.reference THEN
            RAISE EXCEPTION 'PIF reference is immutable';
        END IF;
        RETURN NEW;
    END IF;
    reference_month:=to_char(NEW.created_at AT TIME ZONE 'Asia/Singapore','YYYY-MM');
    IF NEW.reference IS NULL THEN
        INSERT INTO pif.order_reference_counter AS c(reference_month,last_number) VALUES(reference_month,1)
        ON CONFLICT ON CONSTRAINT order_reference_counter_pkey
        DO UPDATE SET last_number=c.last_number+1 RETURNING last_number INTO next_number;
        NEW.reference:='PIF-'||reference_month||'-'||lpad(next_number::text,4,'0');
    ELSE
        -- Owner-run data restores preserve references and advance allocation safely.
        IF NEW.reference !~ '^PIF-[0-9]{4}-(0[1-9]|1[0-2])-[0-9]{4}$'
           OR substring(NEW.reference FROM 5 FOR 7) <> reference_month
           OR right(NEW.reference,4)::integer < 1 THEN
            RAISE EXCEPTION 'Invalid restored PIF reference';
        END IF;
        INSERT INTO pif.order_reference_counter AS c(reference_month,last_number)
        VALUES(reference_month,right(NEW.reference,4)::integer)
        ON CONFLICT ON CONSTRAINT order_reference_counter_pkey
        DO UPDATE SET last_number=greatest(c.last_number,EXCLUDED.last_number);
    END IF;
    RETURN NEW;
END $$;
CREATE TRIGGER pif_order_reference BEFORE INSERT OR UPDATE OF reference ON pif_order
FOR EACH ROW EXECUTE FUNCTION assign_pif_order_reference();

-- Internal processing states stay compatible. EAM acceptance never completes an order.
-- client_accepted_at is only a business marker; a verified client command is future work.
CREATE VIEW portal_order_state AS
SELECT id,reference,status,
       CASE WHEN status='SENT' AND client_accepted_at IS NOT NULL THEN 'COMPLETED'
            WHEN status IN ('SUBMITTED','SENT') THEN 'AWAITING_ACCEPTANCE'
            WHEN status='RETURNED' THEN 'RETURNED_FOR_CORRECTION'
            ELSE 'AWAITING_REVIEW' END AS business_status
FROM pif_order;
