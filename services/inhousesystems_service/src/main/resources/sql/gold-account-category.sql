(case
  when a.account_number is null or a.account_number like '%COMM%' or a.account_number like '%COLL%' then null
  when upper(trim(a.customer_category_code)) = 'INDIVIDUAL' then 'INDIVIDUAL'
  when upper(trim(a.customer_category_code)) = 'JOINT ACCOUNT' then 'JOINT'
  when upper(trim(a.customer_category_code)) = 'OTHERS'
       and a.account_number in ('0069997', '0069999', '0189628', '1063966', '3122749') then null
  when upper(trim(a.customer_category_code)) in
       ('OTHERS', 'KLSE MEMBER', 'BROKER (NON SGX MEMBER)', 'NOMINEES', 'CORPORATION', 'TRUSTEE', 'MEMBER OF SGX')
       then 'CORPORATION'
end)
