audit_id, operation_id, action, account_number, applicant_index,
  case when timestamp_timezone = 'Asia/Singapore'
    then TO_CHAR(occurred_at, 'YYYY-MM-DD"T"HH24:MI:SS.US"+08:00"')
    else TO_CHAR(occurred_at, 'YYYY-MM-DD"T"HH24:MI:SS.US"Z"') end as occurred_at,
  actor_subject, actor_provider, actor_username, snapshot_version, changed_fields, operation_size
