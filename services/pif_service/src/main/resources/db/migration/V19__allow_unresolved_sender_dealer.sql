-- Entra-authenticated senders may have no Mastersearch dealer mapping. Keep the sender owner unresolved rather
-- than inventing a TR/EAM code; review and Submit authorization remain blocked until a real owner is known.
ALTER TABLE pif_order
    ALTER COLUMN tr_code DROP NOT NULL;
