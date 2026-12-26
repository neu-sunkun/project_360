select a.account_number as "accountNumber", a.account_name as "accountName",
  a.account_id as "accountId", c.customer_id as "clientId",
  coalesce(nullif(trim(c.id_number),''),nullif(trim(a.id_number),'')) as nric,
  coalesce(nullif(trim(a.nationality),''),c.nationality) as nationality,
  coalesce(nullif(trim(a.residence_country),''),c.residence_country) as "countryOfResidence",
  case when c.pr_status is true then 'Yes' when c.pr_status is false then 'No'
    else a.permanent_residence end as "prStatus",
  a.dealer_code as "dealerCode", d.name as "dealerName"
from gold.dim_account a
left join gold.dim_customer c on c.customer_id=a.customer_id
left join gold.dim_dealer d on d.dealer_code=a.dealer_code
where not exists (select 1 from rws.rws_clients r where r.acctno=a.account_number)
