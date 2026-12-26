-- PIF sender check: case-insensitive exact email, with the same local part shared only between
-- the two corporate domains uobkh.com and uobkayhian.com. Aggregate both variants before active checks.
-- Codes and status only; never names, contacts or other dealer details.
select d.dealer_code as "code", bool_or(d.is_active is true) as "active"
  from gold.dim_dealer d
 where (
       lower(d.email) = lower($1)
       or (
         lower(split_part($1, '@', 2)) in ('uobkh.com', 'uobkayhian.com')
         and lower(d.email) in (
           lower(split_part($1, '@', 1)) || '@uobkh.com',
           lower(split_part($1, '@', 1)) || '@uobkayhian.com'
         )
       )
     )
   and d.dealer_code is not null and d.dealer_code <> ''
 group by d.dealer_code
 order by d.dealer_code
 limit 50
