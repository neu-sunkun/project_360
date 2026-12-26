\set FETCH_COUNT 1000
BEGIN ISOLATION LEVEL REPEATABLE READ READ ONLY;
SELECT json_build_object('snapshot',rws_processing.outbound_snapshot(:'batch_export_date'::date));
SELECT '{"start":"clients"}';
SELECT json_build_array(acctno,ack_date,remarks,channel,blocked,block_date,block_remarks,
                        created_by,created_date,updated_by,updated_date)
FROM rws_processing.outbound_clients();
SELECT '{"end":"clients"}';
SELECT '{"start":"oms"}';
SELECT json_build_array(acctno) FROM rws_processing.outbound_oms();
SELECT '{"end":"oms"}';
COMMIT;
