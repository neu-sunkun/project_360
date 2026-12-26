with gold_identity_accounts as materialized (
    select a.account_number
    from gold.dim_customer c inner join gold.dim_account a on a.customer_id = c.customer_id
    where upper(trim(c.id_number)) = upper($2) and a.account_number <> $1
    union
    select a.account_number
    from gold.dim_account a left join gold.dim_customer c on c.customer_id = a.customer_id
    where nullif(trim(c.id_number), '') is null
      and upper(trim(a.id_number)) = upper($2) and a.account_number <> $1
  ), cars_identity_accounts as materialized (
    select distinct p.clino::text as account_number from cars.pdpa_clients p
    where upper(trim(p.nric)) = upper($2) and p.clino <> $1
  ), candidate_numbers as materialized (
    select account_number from gold_identity_accounts
    union select account_number from cars_identity_accounts
  ), closed_numbers as materialized (
    select closed.account_number from gold.dim_account closed
    where closed.account_number = ANY ((select array_agg(account_number) from candidate_numbers)::text[])
      and upper(trim(coalesce(closed.account_status, ''))) = 'CLOSED'
  ), family_accounts as materialized (
    select a.account_id as "accountId", a.account_number as "accountNumber",
    a.account_name as "accountName", c.customer_id as "clientId",
    coalesce(nullif(trim(c.name), ''), nullif(trim(a.account_name), '')) as "clientName",
    coalesce(nullif(trim(c.id_number), ''), nullif(trim(a.id_number), '')) as "idNumber",
    a.account_group_code as "accountGroupCode", {{gold_category}} as "accountCategory",
    a.account_status as "accountStatus"
  from gold.dim_account a
  left join gold.dim_customer c on c.customer_id = a.customer_id
    where a.account_number = ANY ((select array_agg(account_number) from candidate_numbers)::text[])
      and a.account_number <> ALL (coalesce((select array_agg(account_number) from closed_numbers)::text[], array[]::text[]))
      and (upper(coalesce(nullif(trim(c.id_number), ''), nullif(trim(a.id_number), ''))) = upper($2)
        or a.account_number = ANY ((select array_agg(account_number) from cars_identity_accounts)::text[]))
  )
