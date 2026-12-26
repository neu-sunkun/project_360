select a.account_id as "accountId", a.account_number as "accountNumber", a.account_name as "accountName",
         a.account_status as "accountStatus", a.date_account_open as "accountOpenDate",
         a.account_group_code as "accountGroupCode", a.account_type_code as "accountTypeCode",
         {{gold_category}} as "accountCategory", a.base_currency as "baseCurrency", a.dealer_code as "dealerCode",
         d.name as "dealerName", d.title as "dealerTitle", d.is_active as "dealerIsActive",
         d.email as "dealerEmail", d.office_phone as "dealerOfficePhone",
         d.mobile_phone as "dealerMobilePhone", d.address as "dealerAddress",
         d.postal_code as "dealerPostalCode", d.state as "dealerState", d.country as "dealerCountry",
         d.oic_name as "dealerOicName", d.oic_code as "dealerOicCode", d.ed_name as "dealerEdName",
         c.customer_id as "clientId", c.customer_key as "clientKey", coalesce(c.title, main.title) as title,
         coalesce(c.name, main.account_name) as "fullName", coalesce(c.id_type, main.id_type) as "idType",
         coalesce(c.id_number, main.id_number) as "idNumber",
         coalesce(c.id_issuing_country, main.id_issuing_country) as "idIssuingCountry",
         coalesce(c.id_expiry_date, main.id_expired_date) as "idExpiryDate", c.date_of_birth as "dateOfBirth",
         c.country_of_birth as "countryOfBirth", coalesce(c.nationality, main.nationality) as nationality,
         c.pr_status as "permanentResident", coalesce(c.residence_country, main.residence_country) as "residenceCountry",
         c.gender as gender, c.marital_status as "maritalStatus", c.residential_address as "residentialAddress",
         c.residential_postal_code as "residentialPostalCode", c.residential_state as "residentialState",
         c.residential_country as "residentialCountry", coalesce(c.email, main.email) as email,
         coalesce(c.mobile_phone, main.mobile_phone) as "mobilePhone", coalesce(c.home_phone, main.home_phone) as "homePhone",
         coalesce(c.office_phone, main.office_phone) as "officePhone", coalesce(c.fax, main.fax) as fax,
         a.correspondence_method as "preferredContactMethod", a.correspondence_address as "correspondenceAddress",
         a.correspondence_postal_code as "correspondencePostalCode", a.correspondence_state as "correspondenceState",
         a.correspondence_country as "correspondenceCountry", a.position_account_indicator as "positionAccount",
         a.margin_indicator as "marginIndicator", a.master_flag as "masterAccount",
         a.act_as_principal as "actsAsPrincipal", a.institution_flag as "institutionalAccount",
         a.special_code as "specialCode", a.special_indicator_1 as "specialIndicator1",
         a.special_indicator_2 as "specialIndicator2", a.ownership_category_code as "ownershipCategoryCode",
         a.capacity as capacity, a.segregation as segregation, a.relationship as relationship%s
    from ca.dim_account a
    %s
    left join ca.dim_dealer d on d.dealer_code = a.dealer_code
    -- Account-level identity and contact fallbacks belong to the main applicant.
    left join lateral (select a.* where c.customer_id is null or c.customer_id = a.customer_id) main on true
