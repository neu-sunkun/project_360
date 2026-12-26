CREATE TABLE business_calendar (
    id BIGSERIAL PRIMARY KEY,
    code VARCHAR(40) NOT NULL UNIQUE,
    name VARCHAR(160) NOT NULL,
    description VARCHAR(1000),
    time_zone VARCHAR(80) NOT NULL,
    created_by VARCHAR(120) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_by VARCHAR(120) NOT NULL,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT ck_business_calendar_code CHECK (code ~ '^[A-Z0-9_-]{2,40}$')
);

CREATE TABLE business_calendar_version (
    id BIGSERIAL PRIMARY KEY,
    calendar_id BIGINT NOT NULL REFERENCES business_calendar(id),
    version_number INTEGER NOT NULL,
    status VARCHAR(20) NOT NULL,
    effective_from DATE NOT NULL,
    working_days VARCHAR(40) NOT NULL,
    previous_version_id BIGINT REFERENCES business_calendar_version(id),
    change_reason VARCHAR(500),
    created_by VARCHAR(120) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    published_by VARCHAR(120),
    published_at TIMESTAMP WITH TIME ZONE,
    CONSTRAINT uq_business_calendar_version UNIQUE (calendar_id, version_number),
    CONSTRAINT ck_business_calendar_version_status CHECK (status IN ('DRAFT', 'PUBLISHED')),
    CONSTRAINT ck_business_calendar_working_days CHECK (working_days <> '')
);

CREATE UNIQUE INDEX uq_business_calendar_single_draft
    ON business_calendar_version(calendar_id) WHERE status = 'DRAFT';
CREATE INDEX ix_business_calendar_version_resolution
    ON business_calendar_version(calendar_id, status, effective_from DESC, version_number DESC);

CREATE TABLE business_calendar_exception (
    id BIGSERIAL PRIMARY KEY,
    version_id BIGINT NOT NULL REFERENCES business_calendar_version(id),
    exception_date DATE NOT NULL,
    name VARCHAR(200) NOT NULL,
    exception_type VARCHAR(30) NOT NULL,
    working_day BOOLEAN NOT NULL,
    notes VARCHAR(1000),
    source_uid VARCHAR(500),
    import_id BIGINT,
    created_by VARCHAR(120) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uq_business_calendar_exception_date UNIQUE (version_id, exception_date),
    CONSTRAINT ck_business_calendar_exception_type CHECK (
        exception_type IN ('PUBLIC_HOLIDAY', 'COMPANY_CLOSURE', 'WORKING_DAY_OVERRIDE'))
);

CREATE TABLE business_calendar_import (
    id BIGSERIAL PRIMARY KEY,
    calendar_id BIGINT NOT NULL REFERENCES business_calendar(id),
    version_id BIGINT NOT NULL REFERENCES business_calendar_version(id),
    original_filename VARCHAR(255) NOT NULL,
    file_sha256 VARCHAR(64) NOT NULL,
    file_size BIGINT NOT NULL,
    source_name VARCHAR(200),
    source_url VARCHAR(1000),
    status VARCHAR(20) NOT NULL,
    event_count INTEGER NOT NULL,
    new_count INTEGER NOT NULL,
    duplicate_count INTEGER NOT NULL,
    conflict_count INTEGER NOT NULL,
    invalid_count INTEGER NOT NULL,
    uploaded_by VARCHAR(120) NOT NULL,
    uploaded_at TIMESTAMP WITH TIME ZONE NOT NULL,
    confirmed_by VARCHAR(120),
    confirmed_at TIMESTAMP WITH TIME ZONE,
    CONSTRAINT ck_business_calendar_import_status CHECK (status IN ('PREVIEWED', 'CONFIRMED')),
    CONSTRAINT ck_business_calendar_import_size CHECK (file_size > 0 AND file_size <= 5242880)
);

ALTER TABLE business_calendar_exception
    ADD CONSTRAINT fk_business_calendar_exception_import
    FOREIGN KEY (import_id) REFERENCES business_calendar_import(id);

CREATE TABLE business_calendar_import_item (
    id BIGSERIAL PRIMARY KEY,
    import_id BIGINT NOT NULL REFERENCES business_calendar_import(id),
    event_uid VARCHAR(500),
    event_date DATE,
    name VARCHAR(200),
    description VARCHAR(1000),
    result VARCHAR(20) NOT NULL,
    message VARCHAR(500),
    imported_exception_id BIGINT REFERENCES business_calendar_exception(id),
    CONSTRAINT ck_business_calendar_import_result CHECK (
        result IN ('NEW', 'DUPLICATE', 'CONFLICT', 'INVALID', 'IMPORTED', 'REPLACED', 'SKIPPED'))
);

CREATE INDEX ix_business_calendar_import_version
    ON business_calendar_import(version_id, uploaded_at DESC, id DESC);

CREATE TABLE business_calendar_audit (
    id BIGSERIAL PRIMARY KEY,
    calendar_id BIGINT NOT NULL,
    version_id BIGINT,
    action VARCHAR(50) NOT NULL,
    actor VARCHAR(120) NOT NULL,
    occurred_at TIMESTAMP WITH TIME ZONE NOT NULL,
    details JSONB NOT NULL
);

CREATE INDEX ix_business_calendar_audit
    ON business_calendar_audit(calendar_id, occurred_at DESC, id DESC);

CREATE OR REPLACE FUNCTION reject_business_calendar_audit_mutation()
RETURNS trigger AS $$
BEGIN
    RAISE EXCEPTION 'business_calendar_audit is append-only';
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER business_calendar_audit_no_update
BEFORE UPDATE ON business_calendar_audit
FOR EACH ROW EXECUTE FUNCTION reject_business_calendar_audit_mutation();

CREATE TRIGGER business_calendar_audit_no_delete
BEFORE DELETE ON business_calendar_audit
FOR EACH ROW EXECUTE FUNCTION reject_business_calendar_audit_mutation();

CREATE OR REPLACE FUNCTION protect_published_business_calendar_version()
RETURNS trigger AS $$
DECLARE
    version_status VARCHAR(20);
BEGIN
    IF TG_TABLE_NAME = 'business_calendar_version' THEN
        IF OLD.status = 'PUBLISHED' THEN
            RAISE EXCEPTION 'published business calendar versions are immutable';
        END IF;
    ELSE
        SELECT status INTO version_status
        FROM business_calendar_version
        WHERE id = COALESCE(OLD.version_id, NEW.version_id);
        IF version_status = 'PUBLISHED' THEN
            RAISE EXCEPTION 'published business calendar exceptions are immutable';
        END IF;
    END IF;
    IF TG_OP = 'DELETE' THEN
        RETURN OLD;
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER business_calendar_version_no_published_mutation
BEFORE UPDATE OR DELETE ON business_calendar_version
FOR EACH ROW EXECUTE FUNCTION protect_published_business_calendar_version();

CREATE TRIGGER business_calendar_exception_no_published_update_delete
BEFORE UPDATE OR DELETE ON business_calendar_exception
FOR EACH ROW EXECUTE FUNCTION protect_published_business_calendar_version();

CREATE OR REPLACE FUNCTION protect_published_business_calendar_exception_insert()
RETURNS trigger AS $$
DECLARE
    version_status VARCHAR(20);
BEGIN
    SELECT status INTO version_status FROM business_calendar_version WHERE id = NEW.version_id;
    IF version_status = 'PUBLISHED' THEN
        RAISE EXCEPTION 'published business calendar exceptions are immutable';
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER business_calendar_exception_no_published_insert
BEFORE INSERT ON business_calendar_exception
FOR EACH ROW EXECUTE FUNCTION protect_published_business_calendar_exception_insert();
