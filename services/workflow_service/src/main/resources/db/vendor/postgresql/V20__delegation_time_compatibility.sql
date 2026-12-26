-- Date-only writers remain compatible while precise creation is disabled.
-- They cannot silently rewrite the dates of a precise period.
CREATE FUNCTION sync_delegation_period_time() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF NEW.starts_at IS NULL OR NEW.ends_at IS NULL THEN
        IF NOT NEW.all_day THEN RAISE EXCEPTION 'Precise period requires start and end timestamps'; END IF;
        NEW.starts_at=NEW.from_date::timestamp AT TIME ZONE 'Asia/Singapore';
        NEW.ends_at=(NEW.to_date+1)::timestamp AT TIME ZONE 'Asia/Singapore';
    ELSIF TG_OP='UPDATE' AND (NEW.from_date IS DISTINCT FROM OLD.from_date OR NEW.to_date IS DISTINCT FROM OLD.to_date)
          AND NEW.starts_at IS NOT DISTINCT FROM OLD.starts_at AND NEW.ends_at IS NOT DISTINCT FROM OLD.ends_at THEN
        IF NOT NEW.all_day OR NOT OLD.all_day THEN RAISE EXCEPTION 'Precise period must be edited with timestamps'; END IF;
        NEW.starts_at=NEW.from_date::timestamp AT TIME ZONE 'Asia/Singapore';
        NEW.ends_at=(NEW.to_date+1)::timestamp AT TIME ZONE 'Asia/Singapore';
    END IF;
    RETURN NEW;
END $$;
CREATE TRIGGER sync_delegation_period_time BEFORE INSERT OR UPDATE ON unavailable_period
    FOR EACH ROW EXECUTE FUNCTION sync_delegation_period_time();
CREATE INDEX ix_unavailable_due_transition ON unavailable_period(next_scan_at,id)
    WHERE lifecycle NOT IN ('ENDED','CANCELLED');
