case when p.timestamp_timezone = 'Asia/Singapore'
  then ((p.pdpa_updated_date AT TIME ZONE 'Asia/Singapore') AT TIME ZONE 'UTC') else p.pdpa_updated_date end
