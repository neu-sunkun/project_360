\set ON_ERROR_STOP on
UPDATE rws_processing.settings SET enabled=false WHERE singleton;
SELECT enabled,baseline_run_id,cutover_date FROM rws_processing.settings;
