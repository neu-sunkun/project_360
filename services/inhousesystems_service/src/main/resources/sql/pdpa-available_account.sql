not exists (
  select 1 from cars.pdpa_clients p where p.clino = a.account_number
)
