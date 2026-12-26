ALTER TABLE request_type
    ADD COLUMN payload_fields JSONB NOT NULL DEFAULT '[]'::jsonb,
    ADD CONSTRAINT request_type_payload_fields_array CHECK (jsonb_typeof(payload_fields) = 'array');

UPDATE request_type
SET payload_fields = '["pifOrderId","verifier","trCode","trName","trEmail","pifNotificationTo","pifNotificationRecipientName","isEAM"]'::jsonb
WHERE code IN ('PIF', 'PIF_ORDER');
