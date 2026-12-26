a.account_number = ANY ((select array_agg(clino::text) from cars.pdpa_clients)::text[])
