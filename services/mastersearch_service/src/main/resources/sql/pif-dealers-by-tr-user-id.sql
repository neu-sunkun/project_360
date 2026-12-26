-- The service caller supplies an approved TR user ID, never an inferred name or email fragment.
-- Preserve the entire ID, including leading zeroes; one user may own multiple dealer codes.
select d.dealer_code as "code", bool_or(d.is_active is true) as "active"
  from gold.dim_dealer d
 where d.tr_user_id = $1
   and d.dealer_code is not null and d.dealer_code <> ''
 group by d.dealer_code
 order by d.dealer_code
