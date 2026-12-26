select a.account_id as "accountId", c.customer_id as "clientId",
         coalesce(c.name, a.account_name) as "clientName",
         coalesce(c.id_number, a.id_number) as "idNumber",
         a.account_number as "accountNumber", a.account_name as "accountName",
         a.account_status as "accountStatus", a.account_group_code as "accountGroupCode",
         a.account_type_code as "accountTypeCode", {{gold_category}} as "accountCategory",
         a.base_currency as "baseCurrency", a.date_account_open as "accountOpenDate",
         a.dealer_code as "dealerCode", d.name as "dealerName"
    from ca.dim_account a
    left join ca.dim_customer c on c.customer_id = a.customer_id
    left join ca.dim_dealer d on d.dealer_code = a.dealer_code
