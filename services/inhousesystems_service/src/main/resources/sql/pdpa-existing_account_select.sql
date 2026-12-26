select p.clino as "accountNumber", p.nric as "consentIdNumber",
         p.consentdte as "consentDate", p.consent_updateddte as "updatedDate",
         p.phoneind as "phoneIndicator", p.text_messageind as "textMessageIndicator",
         p.faxind as "faxIndicator", p.remark as remark,
         p.applicantindex as "applicantIndex", p.pdpa_updated_by as "updatedBy",
         case when p.timestamp_timezone = 'Asia/Singapore'
           then TO_CHAR(p.pdpa_updated_date, 'YYYY-MM-DD"T"HH24:MI:SS.US"+08:00"')
           else TO_CHAR(p.pdpa_updated_date, 'YYYY-MM-DD"T"HH24:MI:SS.US"Z"') end as "sourceUpdatedAt",
         p.timestamp_timezone as "timestampTimezone",
         cast(p.pdpa_updated_date as varchar) as "revisionTimestamp", a.account_id as "accountId",
         a.account_name as "accountName", c.customer_id as "clientId",
         coalesce(nullif(trim(c.name), ''), nullif(trim(a.account_name), '')) as "clientName",
         coalesce(nullif(trim(p.nric), ''), nullif(trim(c.id_number), ''), nullif(trim(a.id_number), '')) as "idNumber",
         {{gold_category}} as "accountCategory", a.account_group_code as "accountGroupCode", a.account_status as "accountStatus"
  from cars.pdpa_clients p
  left join gold.dim_account a on a.account_number = p.clino
  left join gold.dim_customer c on c.customer_id = a.customer_id
