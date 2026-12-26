case when timestamp_timezone = 'Asia/Singapore'
  then ((occurred_at AT TIME ZONE 'Asia/Singapore') AT TIME ZONE 'UTC') else occurred_at end
