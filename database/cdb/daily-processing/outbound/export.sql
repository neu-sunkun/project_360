SELECT row_data FROM cdb_daily.third_party_outbound_rows(current_setting('cdb.outbound_date')::date) AS row_data
