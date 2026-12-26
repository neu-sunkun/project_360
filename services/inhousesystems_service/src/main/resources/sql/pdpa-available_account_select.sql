select a.account_id as "accountId", a.account_number as "accountNumber",
    a.account_name as "accountName", c.customer_id as "clientId",
    coalesce(nullif(trim(c.name), ''), nullif(trim(a.account_name), '')) as "clientName",
    coalesce(nullif(trim(c.id_number), ''), nullif(trim(a.id_number), '')) as "idNumber",
    a.account_group_code as "accountGroupCode", {{gold_category}} as "accountCategory",
    a.account_status as "accountStatus"
  from gold.dim_account a
  left join gold.dim_customer c on c.customer_id = a.customer_id
