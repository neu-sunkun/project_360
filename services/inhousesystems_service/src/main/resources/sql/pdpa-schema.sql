-- PostgreSQL PDPA write store. Gold is accessed through SELECT-only local FDW tables.
CREATE SCHEMA IF NOT EXISTS cars;
CREATE TABLE IF NOT EXISTS cars.pdpa_clients (
  clino VARCHAR(7) NOT NULL,
  nric VARCHAR(50) NOT NULL,
  consentdte VARCHAR(10),
  consent_updateddte VARCHAR(10),
  pdpa_updated_by VARCHAR(50),
  pdpa_updated_date TIMESTAMP,
  phoneind INTEGER,
  text_messageind INTEGER,
  faxind INTEGER,
  remark VARCHAR(255),
  applicantindex INTEGER,
  timestamp_timezone VARCHAR(32)
);
-- Deliberately no unique consent key: legacy duplicates are preserved and
-- ambiguous writes continue to be rejected by the repository's scope checks.
CREATE TABLE IF NOT EXISTS cars.pdpa_audit_log (
  audit_id VARCHAR(36) PRIMARY KEY,
  operation_id VARCHAR(36) NOT NULL,
  action VARCHAR(6) NOT NULL CHECK (action IN ('CREATE', 'UPDATE', 'DELETE')),
  account_number VARCHAR(7) NOT NULL,
  applicant_index INTEGER,
  occurred_at TIMESTAMP NOT NULL,
  actor_subject VARCHAR(256) NOT NULL,
  actor_provider VARCHAR(64) NOT NULL,
  actor_username VARCHAR(50) NOT NULL,
  snapshot_version SMALLINT NOT NULL,
  before_values VARCHAR(8192),
  after_values VARCHAR(8192),
  changed_fields VARCHAR(1024) NOT NULL,
  operation_size INTEGER NOT NULL,
  timestamp_timezone VARCHAR(32)
);
