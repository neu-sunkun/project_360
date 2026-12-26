CREATE SCHEMA gold;
CREATE TABLE gold.dim_customer(customer_id integer,name text,id_number text,email text,mobile_phone text);
CREATE TABLE gold.dim_dealer(dealer_code text,name text,title text,is_active boolean,email text,
  office_phone text,mobile_phone text,address text,postal_code text,state text,country text,
  oic_name text,oic_code text,ed_name text);
CREATE TABLE gold.dim_account(account_id bigint,account_number text,account_name text,account_status text,
  account_group_code text,account_type_code text,account_category text, customer_category_code text,base_currency text,
  date_account_open date,dealer_code text,customer_id integer,id_number text,email text,mobile_phone text,
  margin_indicator text,position_account_indicator boolean,master_flag boolean,act_as_principal boolean,
  institution_flag boolean,special_code text,special_indicator_1 text,special_indicator_2 text,
  correspondence_address text);
INSERT INTO gold.dim_customer VALUES(1,'Fixture Client','FIXTURE-ID','fixture@example.invalid','0000');
INSERT INTO gold.dim_dealer(dealer_code,name,is_active) VALUES('E001','Fixture EAM',true);
INSERT INTO gold.dim_account(account_id,account_number,account_name,account_status,account_group_code,
  dealer_code,customer_id,special_indicator_1,special_indicator_2,account_category,customer_category_code) VALUES
  (1,'000123','Fixture Account','CLOSED','MARGIN','E001',1,'ALPHA','FLAG-1','INDIVIDUAL','NOMINEES'),
  (2,'000124','Fixture Other','ACTIVE','BDQTY',null,1,'BETA',null,'JOINT','JOINT ACCOUNT');

-- Keep a tied sort value and a null sort value at separate 2,000-row export boundaries.
INSERT INTO gold.dim_account(account_id,account_number,account_name,account_group_code)
SELECT 2 + fixture_id, 'BATCH' || fixture_id,
       CASE WHEN fixture_id <= 2001 THEN 'Same fixture name' END, 'BDQTY'
FROM generate_series(1, 4001) AS fixture(fixture_id);

CREATE SCHEMA app_meta;
CREATE TABLE app_meta.source_sync(source text,completed_at timestamptz,row_counts jsonb);
INSERT INTO app_meta.source_sync VALUES('gold',CURRENT_TIMESTAMP,'{"dim_account":4003}');
