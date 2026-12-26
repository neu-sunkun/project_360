ALTER TABLE unavailable_period ADD COLUMN starts_at TIMESTAMP WITH TIME ZONE;
ALTER TABLE unavailable_period ADD COLUMN ends_at TIMESTAMP WITH TIME ZONE;
ALTER TABLE unavailable_period ADD COLUMN all_day BOOLEAN NOT NULL DEFAULT TRUE;

-- Preserve existing inclusive Singapore calendar days. No audit rows are changed.
UPDATE unavailable_period SET
    starts_at=from_date::timestamp AT TIME ZONE 'Asia/Singapore',
    ends_at=(to_date+INTERVAL '1' DAY)::timestamp AT TIME ZONE 'Asia/Singapore';
ALTER TABLE unavailable_period ALTER COLUMN starts_at SET NOT NULL;
ALTER TABLE unavailable_period ALTER COLUMN ends_at SET NOT NULL;
ALTER TABLE unavailable_period ADD CONSTRAINT ck_unavailable_time_window CHECK(starts_at<ends_at);
CREATE INDEX ix_unavailable_owner_times ON unavailable_period(owner_id,cancelled,starts_at,ends_at);

ALTER TABLE delegation_work ADD COLUMN generation BIGINT NOT NULL DEFAULT 1;
ALTER TABLE delegation_work ADD COLUMN completed_at TIMESTAMP WITH TIME ZONE;
-- Historical receipts have no completion timestamp; retain them for a full day after migration.
UPDATE delegation_work SET completed_at=CURRENT_TIMESTAMP WHERE status='DONE';
CREATE INDEX ix_delegation_work_completed ON delegation_work(status,completed_at,id);

-- Reconcile every existing period once after release, then only at a transition/change.
UPDATE unavailable_period SET next_scan_at=CURRENT_TIMESTAMP,scan_offset=0;
