-- In each deployed environment, run SET search_path = notification_inbox before applying this file.
-- Owner-run, additive gate on the CURRENT inbox database. Run with psql -1 -v ON_ERROR_STOP=1.
-- No database/user/password changes. Runtime never installs this migration.
SET LOCAL lock_timeout = '5s';
LOCK TABLE workbench_notifications IN SHARE ROW EXCLUSIVE MODE;

CREATE TABLE IF NOT EXISTS workbench_inbox_owner_state (
  owner_key text PRIMARY KEY,
  revision bigint NOT NULL CHECK (revision > 0),
  updated_at timestamptz NOT NULL DEFAULT clock_timestamp()
);

-- Called only by the owner-controlled trigger, never exposed as a runtime write API.
CREATE OR REPLACE FUNCTION workbench_inbox_touch_owners(owners text[])
RETURNS void LANGUAGE plpgsql SET search_path FROM CURRENT AS $$
DECLARE inbox_owner text; new_revision bigint;
BEGIN
  -- Stable lock order also protects concurrent multi-recipient statements from lock inversion.
  FOR inbox_owner IN SELECT DISTINCT value FROM unnest(owners) AS value WHERE value IS NOT NULL ORDER BY value LOOP
    INSERT INTO workbench_inbox_owner_state AS s(owner_key, revision)
      VALUES(inbox_owner, 1)
      ON CONFLICT(owner_key) DO UPDATE SET revision=s.revision+1, updated_at=clock_timestamp()
      RETURNING revision INTO new_revision;
    PERFORM pg_notify('workbench_inbox_changed', json_build_object('owner',inbox_owner,'revision',new_revision)::text);
  END LOOP;
END;
$$;
REVOKE ALL ON FUNCTION workbench_inbox_touch_owners(text[]) FROM PUBLIC;

CREATE OR REPLACE FUNCTION workbench_inbox_track_changes()
RETURNS trigger LANGUAGE plpgsql SECURITY DEFINER SET search_path FROM CURRENT AS $$
DECLARE owners text[];
BEGIN
  IF TG_OP='INSERT' THEN
    SELECT array_agg(DISTINCT recipient_key) INTO owners FROM inbox_new;
  ELSIF TG_OP='DELETE' THEN
    SELECT array_agg(DISTINCT recipient_key) INTO owners FROM inbox_old;
  ELSE
    -- Repeated mark-read and no-op updates must not generate extra revisions/signals.
    SELECT array_agg(owner_key) INTO owners FROM (
      SELECT n.recipient_key AS owner_key FROM inbox_new n FULL JOIN inbox_old o USING(id)
        WHERE to_jsonb(n) IS DISTINCT FROM to_jsonb(o)
      UNION
      SELECT o.recipient_key FROM inbox_new n FULL JOIN inbox_old o USING(id)
        WHERE to_jsonb(n) IS DISTINCT FROM to_jsonb(o)
    ) changed WHERE owner_key IS NOT NULL;
  END IF;
  PERFORM workbench_inbox_touch_owners(owners);
  RETURN NULL;
END;
$$;
REVOKE ALL ON FUNCTION workbench_inbox_track_changes() FROM PUBLIC;

DROP TRIGGER IF EXISTS inbox_revision_insert ON workbench_notifications;
CREATE TRIGGER inbox_revision_insert AFTER INSERT ON workbench_notifications
  REFERENCING NEW TABLE AS inbox_new FOR EACH STATEMENT EXECUTE FUNCTION workbench_inbox_track_changes();
DROP TRIGGER IF EXISTS inbox_revision_update ON workbench_notifications;
CREATE TRIGGER inbox_revision_update AFTER UPDATE ON workbench_notifications
  REFERENCING OLD TABLE AS inbox_old NEW TABLE AS inbox_new FOR EACH STATEMENT EXECUTE FUNCTION workbench_inbox_track_changes();
DROP TRIGGER IF EXISTS inbox_revision_delete ON workbench_notifications;
CREATE TRIGGER inbox_revision_delete AFTER DELETE ON workbench_notifications
  REFERENCING OLD TABLE AS inbox_old FOR EACH STATEMENT EXECUTE FUNCTION workbench_inbox_track_changes();

-- Safe to rerun; existing revisions (including empty inboxes) are never reset or deleted.
INSERT INTO workbench_inbox_owner_state(owner_key,revision)
  SELECT DISTINCT recipient_key,1 FROM workbench_notifications ON CONFLICT DO NOTHING;

GRANT SELECT ON workbench_inbox_owner_state TO workbench_inbox_service;
