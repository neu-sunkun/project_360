from cars.pdpa_clients p
  inner join gold.dim_account a on a.account_number = p.clino
  left join gold.dim_customer c on c.customer_id = a.customer_id
