-- PIF ops can cancel an order whose send or return notice timed out in the workflow; the case is cancelled with it.
ALTER TABLE pif_order DROP CONSTRAINT ck_pif_order_status;
ALTER TABLE pif_order ADD CONSTRAINT ck_pif_order_status CHECK (status IN
    ('RECEIVED', 'AWAITING_VERIFICATION', 'SUBMITTED', 'SENT', 'RETURNED', 'CANCELLED'));
