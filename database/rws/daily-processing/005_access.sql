REVOKE ALL ON ALL TABLES IN SCHEMA rws_processing FROM PUBLIC,workbench_rws_writer,workbench_pdpa_writer,rws_batch_runner;
REVOKE ALL ON ALL SEQUENCES IN SCHEMA rws_processing FROM PUBLIC,workbench_rws_writer,workbench_pdpa_writer,rws_batch_runner;
REVOKE ALL ON ALL ROUTINES IN SCHEMA rws_processing FROM PUBLIC,workbench_rws_writer,workbench_pdpa_writer,rws_batch_runner;
GRANT USAGE ON SCHEMA rws_processing TO rws_batch_runner;
GRANT EXECUTE ON PROCEDURE rws_processing.run_daily_rws_from_gold(text,uuid,text) TO rws_batch_runner;
RESET ROLE;
COMMIT;
