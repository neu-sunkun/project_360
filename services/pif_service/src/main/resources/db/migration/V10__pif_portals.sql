-- Additive portal authorization. No users or accounts are granted access by this migration.
CREATE TABLE portal_identity (
    tenant_id UUID NOT NULL,
    object_id UUID NOT NULL,
    portal VARCHAR(3) NOT NULL CHECK (portal IN ('tr','eam')),
    scope_key VARCHAR(120) NOT NULL CHECK (length(trim(scope_key)) > 0),
    enabled BOOLEAN NOT NULL DEFAULT true,
    PRIMARY KEY (tenant_id, object_id, portal)
);
CREATE TABLE portal_account_firm (
    account_number VARCHAR(100) PRIMARY KEY,
    firm_key VARCHAR(120) NOT NULL CHECK (length(trim(firm_key)) > 0)
);
-- Immutable, minimal per-client evidence captured when the order is handed to Notification.
-- No internal pricing, other clients, original email or raw terms are exposed to EAM.
CREATE TABLE portal_notice (
    id UUID PRIMARY KEY,
    order_id UUID NOT NULL REFERENCES pif_order(id),
    order_version INTEGER NOT NULL,
    account_number VARCHAR(100) NOT NULL,
    firm_key VARCHAR(120) NOT NULL,
    client_name VARCHAR(320) NOT NULL,
    product VARCHAR(320) NOT NULL,
    queued_at TIMESTAMPTZ NOT NULL,
    UNIQUE (order_id, order_version, account_number)
);
CREATE INDEX ix_portal_notice_firm ON portal_notice(firm_key, queued_at DESC, id);
CREATE TABLE portal_acceptance (
    notice_id UUID PRIMARY KEY REFERENCES portal_notice(id),
    tenant_id UUID NOT NULL,
    object_id UUID NOT NULL,
    accepted_at TIMESTAMPTZ NOT NULL
);
CREATE FUNCTION reject_portal_evidence_mutation() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN RAISE EXCEPTION 'Portal evidence is append-only'; END $$;
CREATE TRIGGER portal_notice_append_only BEFORE UPDATE OR DELETE ON portal_notice
    FOR EACH ROW EXECUTE FUNCTION reject_portal_evidence_mutation();
CREATE TRIGGER portal_acceptance_append_only BEFORE UPDATE OR DELETE ON portal_acceptance
    FOR EACH ROW EXECUTE FUNCTION reject_portal_evidence_mutation();
