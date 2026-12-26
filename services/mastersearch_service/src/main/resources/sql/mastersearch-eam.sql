select a.account_id as "accountId", a.account_number as "accountNumber",
       a.account_name as "accountName", a.account_status as "accountStatus",
       a.account_group_code as "accountGroupCode", a.account_type_code as "accountTypeCode",
       {{gold_category}} as "accountCategory", a.base_currency as "baseCurrency",
       a.date_account_open as "accountOpenDate", a.dealer_code as "dealerCode",
       c.customer_id as "clientId", coalesce(c.name, a.account_name) as "clientName",
       coalesce(c.id_number, a.id_number) as "idNumber",
       coalesce(c.email, a.email) as "email", coalesce(c.mobile_phone, a.mobile_phone) as "mobilePhone",
       a.margin_indicator as "marginIndicator", a.position_account_indicator as "positionAccount",
       a.master_flag as "masterAccount", a.act_as_principal as "actsAsPrincipal",
       a.institution_flag as "institutionalAccount", a.special_code as "specialCode",
       a.correspondence_address as "correspondenceAddress",
       d.dealer_code as "assignedDealerCode", d.name as "dealerName", d.title as "dealerTitle",
       d.is_active as "dealerIsActive", d.email as "dealerEmail",
       d.office_phone as "dealerOfficePhone", d.mobile_phone as "dealerMobilePhone",
       d.address as "dealerAddress", d.postal_code as "dealerPostalCode",
       d.state as "dealerState", d.country as "dealerCountry",
       d.oic_name as "dealerOicName", d.oic_code as "dealerOicCode", d.ed_name as "dealerEdName"
  from gold.dim_account a
  join gold.dim_dealer d on d.dealer_code = a.dealer_code
  left join gold.dim_customer c on c.customer_id = a.customer_id
