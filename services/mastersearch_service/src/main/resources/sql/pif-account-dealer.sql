-- PIF ownership check: the dealer assigned to an account number. The repository appends the shared
-- clientdata-eligible scope and the exact account-number predicate. Dealer code only; no client data.
select distinct d.dealer_code as "dealerCode"
  from gold.dim_account a
  join gold.dim_dealer d on d.dealer_code = a.dealer_code
