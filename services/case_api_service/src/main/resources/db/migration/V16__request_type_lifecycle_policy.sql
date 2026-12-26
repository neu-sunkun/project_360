-- Versioned lifecycle policy belongs to the Case API request type/version, not the platform globally.
ALTER TABLE numbering_scheme ADD COLUMN lifecycle_policy JSONB NOT NULL DEFAULT
    '{"allowed":["SUBMITTED","PENDING_APPROVAL","APPROVED","PENDING_CLIENT_RESPONSE","PROCESSING","IN_PROGRESS","COMPLETED","REJECTED","CANCELLED","RETURNED"],"terminal":["COMPLETED","REJECTED","CANCELLED"],"completion":"COMPLETED","approval":"PENDING_APPROVAL","inProgress":"IN_PROGRESS"}'::jsonb;
