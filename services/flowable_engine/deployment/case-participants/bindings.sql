-- Run against Case API's PostgreSQL database. Redirect stdout to case-participant-bindings.csv.
COPY (
    SELECT case_id, root_process_id FROM case_application.case_workflow_binding
) TO STDOUT WITH (FORMAT csv);
