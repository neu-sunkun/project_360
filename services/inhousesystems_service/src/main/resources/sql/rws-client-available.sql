with client_accounts as materialized (
  select a.account_number,a.account_name from gold.dim_account a where a.customer_id=$1::integer
)
select a.account_number as "accountNumber",a.account_name as "accountName"
from client_accounts a
where not exists (select 1 from rws.rws_clients r where r.acctno=a.account_number)
order by a.account_number
limit 51
