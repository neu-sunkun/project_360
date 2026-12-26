CREATE SCHEMA gold;
CREATE TABLE gold.dim_account(account_id integer,account_number text,customer_id integer,dealer_code text,account_group_code text,account_category text,id_number text);
INSERT INTO gold.dim_account VALUES(1,'1000001',1,'D1','A','INDIVIDUAL','SYNTHETIC');
CREATE TABLE gold.dim_customer(customer_id integer,id_number text); INSERT INTO gold.dim_customer VALUES(1,'SYNTHETIC');
CREATE TABLE gold.dim_dealer(dealer_code text); INSERT INTO gold.dim_dealer VALUES('D1');
CREATE TABLE gold.dim_account_marketinfo(account_id integer,companyid text,branchid text,eafid text,acctno text,acctsbno text,mrktcd text);
INSERT INTO gold.dim_account_marketinfo VALUES(1,'C','B','E','1000001','0','SG');
CREATE TABLE gold.fact_client_add(client_add_id integer,account_id integer,clino text,dateup text); INSERT INTO gold.fact_client_add VALUES(1,1,'1000001','20261110');
CREATE TABLE gold.fact_client_change(client_change_id integer,account_id integer,clino text,dateup text); INSERT INTO gold.fact_client_change VALUES(1,1,'1000001','20261110');
CREATE TABLE gold.fact_client_delete(client_delete_id integer,account_id integer,clino text,dateup text); INSERT INTO gold.fact_client_delete VALUES(1,1,'1000001','20261110');
CREATE SCHEMA silver;
CREATE TABLE silver.subs8_datepf(lbusdt text); INSERT INTO silver.subs8_datepf VALUES('2026-11-10');
CREATE TABLE silver.subs8_cliadd(clino numeric,ingestion_date date,dateup text,timeup text,catycd text,corpcd text,clinm1 text);
CREATE TABLE silver.subs8_clichg(clino numeric,ingestion_date date,dateup text,timeup text,chgcde text,recno numeric,oldfda text,newfda text,chgdes text,clinm1 text);
CREATE TABLE silver.subs8_clidel(clino numeric,ingestion_date date,dateup text,timeup text);
INSERT INTO silver.subs8_cliadd VALUES(1000001,'2026-11-10','20261110','10:00:00','1','','SYNTHETIC');
INSERT INTO silver.subs8_clichg VALUES(1000001,'2026-11-10','20261110','100100','64',1,'','R5','RISK CODE','SYNTHETIC'),
  (1000001,'2026-11-10','20261110','100200','01',2,'SYNTH-OLD','SYNTH-NEW','NRIC NO.','SYNTHETIC');
INSERT INTO silver.subs8_clidel VALUES(1000001,'2026-11-10','20261110','100200');
