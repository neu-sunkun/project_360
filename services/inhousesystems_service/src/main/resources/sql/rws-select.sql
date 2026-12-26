select r.acctno as "accountNumber", r.nric, r.rws_date as "rwsDate",
  r.channel_type as "channelType", m.channel_description as "channelDescription",
  r.block_ind as blocked, r.block_date as "blockDate", r.block_remarks as "blockRemarks",
  r.remarks, r.created_by as "createdBy", r.created_date as "createdDate",
  r.updated_by as "updatedBy", r.updated_date as "updatedDate",
  md5(to_jsonb(r)::text) as revision,
  a.account_name as "accountName",
  a.account_id as "accountId", c.customer_id as "clientId",
  coalesce(nullif(trim(a.nationality),''),c.nationality) as nationality,
  coalesce(nullif(trim(a.residence_country),''),c.residence_country) as "countryOfResidence",
  case when c.pr_status is true then 'Yes' when c.pr_status is false then 'No'
    else a.permanent_residence end as "prStatus",
  a.dealer_code as "dealerCode", d.name as "dealerName"
from rws.rws_clients r
left join rws.channel_mapping m on m.channel_type=r.channel_type
left join gold.dim_account a on a.account_number=r.acctno
left join gold.dim_customer c on c.customer_id=a.customer_id
left join gold.dim_dealer d on d.dealer_code=a.dealer_code
