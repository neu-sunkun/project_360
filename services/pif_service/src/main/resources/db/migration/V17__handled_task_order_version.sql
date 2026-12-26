-- The order version a handled request acted on. A Return is notified at most once per order version, whatever the
-- requestId: after an ops Retry the workflow sends a new request, and a late first one may still arrive.
ALTER TABLE handled_task ADD COLUMN order_version INTEGER;

-- Preserve successful sends/notices handled before this migration. Return notices did not store their version,
-- but their audit row identifies the request; preceding EDITED rows record every version increase. Use audit IDs,
-- not timestamps (several changes can share a timestamp), and never the order's possibly newer current version.
UPDATE handled_task handled
   SET order_version = COALESCE((event.details ->> 'version')::INTEGER,
       (SELECT MAX((edit.details ->> 'version')::INTEGER)
          FROM order_audit_event edit
         WHERE edit.order_id = handled.order_id AND edit.event_type = 'EDITED' AND edit.id < event.id), 1)
  FROM order_audit_event event
 WHERE event.order_id = handled.order_id AND event.details ->> 'requestId' = handled.request_id
   AND ((handled.topic = 'pif.send-order' AND event.event_type = 'SENT')
        OR (handled.topic = 'pif.return-order' AND event.event_type = 'RETURN_NOTIFIED'));

CREATE INDEX ix_handled_task_order_version ON handled_task(order_id, topic, order_version);
