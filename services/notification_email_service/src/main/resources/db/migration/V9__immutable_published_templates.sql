-- Published template versions are permanent snapshots. Changes are new versions.
-- This adds a metadata-only trigger; existing versions are neither scanned nor rewritten.
CREATE FUNCTION reject_published_template_change() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    RAISE EXCEPTION 'Published template versions are immutable; publish a new version';
END;
$$;

CREATE TRIGGER notification_template_immutable
    BEFORE UPDATE OR DELETE ON notification_template
    FOR EACH ROW EXECUTE FUNCTION reject_published_template_change();
