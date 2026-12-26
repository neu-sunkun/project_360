-- Materialize only this client's gold accounts before joining the local store.
-- Compare integer keys directly so postgres_fdw pushes the indexed filter to gold.
with client_accounts as materialized (
  select a.account_number from gold.dim_account a where a.customer_id=$1::integer
)
select r.acctno as "accountNumber", r.rws_date as "rwsDate",
  r.channel_type as "channelType", m.channel_description as "channelDescription",
  r.block_ind as blocked, r.block_date as "blockDate", r.block_remarks as "blockRemarks",
  md5(to_jsonb(r)::text) as revision
from client_accounts a
join rws.rws_clients r on r.acctno=a.account_number
left join rws.channel_mapping m on m.channel_type=r.channel_type
order by r.acctno,r.channel_type,r.nric,revision
limit 51 offset $2
