select p.clino as "accountNumber", p.nric as "consentIdNumber",
         p.consentdte as "consentDate", p.consent_updateddte as "updatedDate",
         p.phoneind as "phoneIndicator", p.text_messageind as "textMessageIndicator",
         p.faxind as "faxIndicator", p.remark as remark,
         p.applicantindex as "applicantIndex", p.pdpa_updated_by as "updatedBy",
         case when p.timestamp_timezone = 'Asia/Singapore'
           then TO_CHAR(p.pdpa_updated_date, 'YYYY-MM-DD"T"HH24:MI:SS.US"+08:00"')
           else TO_CHAR(p.pdpa_updated_date, 'YYYY-MM-DD"T"HH24:MI:SS.US"Z"') end as "sourceUpdatedAt",
         p.timestamp_timezone as "timestampTimezone",
         cast(p.pdpa_updated_date as varchar) as "revisionTimestamp" from cars.pdpa_clients p
