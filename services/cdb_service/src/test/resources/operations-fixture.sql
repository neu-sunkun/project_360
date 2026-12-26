-- Synthetic CDB and Gold test records. Run only in the disposable operations fixture.
INSERT INTO gold.source_publication(source,completed_at) VALUES('gold','2026-11-13T00:00:00Z');
INSERT INTO gold.dim_customer(customer_id,name,id_number,customer_account_type,email,date_of_birth,residential_address,residential_country,mailing_address,mailing_country)
 SELECT 900000+i,'Synthetic person '||i,'SYNTHETIC-ID-'||i,CASE WHEN i IN (3,7) THEN '2' ELSE '1' END,'person'||i||'@example.invalid','1980-01-01'::date,'Synthetic address','SINGAPORE','Synthetic mailing','SINGAPORE' FROM generate_series(1,9)i;
INSERT INTO gold.dim_account(account_id,account_number,account_name,customer_id,id_number,account_category,customer_category_code,joint_account_customer_id_linkage_1)
 SELECT 900000+i,'SYNTH-'||i,'Synthetic account '||i,900000+i,'SYNTHETIC-ID-'||i,
        'INDIVIDUAL',CASE WHEN i=2 THEN 'JOINT ACCOUNT' WHEN i=3 THEN 'NOMINEES'
                          WHEN i=7 THEN 'TRUSTEE' ELSE 'INDIVIDUAL' END,
        CASE WHEN i=2 THEN 900001 END FROM generate_series(1,9)i;
INSERT INTO gold.dim_account(account_id,account_number,account_name,customer_id,account_category,customer_category_code)
VALUES (930101,'0130001','Synthetic normal individual',900001,'CORPORATION','INDIVIDUAL'),
       (930102,'013COMM','Synthetic commission',900001,'INDIVIDUAL','INDIVIDUAL'),
       (930103,'013COLL','Synthetic collateral',900001,'INDIVIDUAL','INDIVIDUAL'),
       (930104,'0130004','Synthetic missing category',900001,'INDIVIDUAL',null),
       (930105,'0130005','Synthetic suspense',900001,'INDIVIDUAL','SUSPENSE ACCOUNT'),
       (930106,'0130006','Synthetic stock',900001,'INDIVIDUAL','STOCK ACCOUNT'),
       (930107,'0130007','Synthetic arbitrage',900001,'INDIVIDUAL','ARBITRAGE ACCOUNT');
INSERT INTO gold.dim_customer(customer_id,name,id_number,customer_account_type) VALUES(910001,'Synthetic prefix person','PREFIX-ID','1'),(910002,'Synthetic numeric ID','1123-ID','1');
INSERT INTO gold.dim_account(account_id,account_number,account_name,customer_id,id_number) VALUES(910001,'1123001','Synthetic prefix account',910001,'PREFIX-ID'),(910002,'0031123','Synthetic contains account',910002,'1123-ID'),(910003,'X1123','Synthetic suffix account',910001,'PREFIX-ID');
INSERT INTO gold.dim_customer(customer_id,name,id_number,customer_account_type) VALUES(920001,'Synthetic linked person','CLIENT-SYNTH-ID','1'),(920002,'Synthetic linked corporation','CLIENT-CORP-ID','2'),(920003,'Synthetic joint holder','CLIENT-JOINT-ID','1'),(920004,'Synthetic unrelated person','CLIENT-SYNTH-ID','1');
INSERT INTO gold.dim_account(account_id,account_number,account_name,customer_id,id_number,customer_category_code,joint_account_customer_id_linkage_1) VALUES(920001,'0110001','Synthetic client account',920001,'CLIENT-SYNTH-ID','INDIVIDUAL',null),(920002,'0110002','Synthetic joint account',920001,'CLIENT-SYNTH-ID','JOINT ACCOUNT',920003),(920003,'0110003','Synthetic corporate account',920002,'CLIENT-CORP-ID','CORPORATION',null),(920004,'0110004','Synthetic estate account',920001,'CLIENT-SYNTH-ID','INDIVIDUAL',null),(920005,'0110005','Synthetic unclassified account',920001,'CLIENT-SYNTH-ID','UNKNOWN',null),(920006,'0110006','Synthetic unrelated account',920004,'CLIENT-SYNTH-ID','INDIVIDUAL',null);
INSERT INTO gold.dim_account(account_id,account_number,account_name,customer_id,id_number,customer_category_code) SELECT 921000+i,'0120'||lpad(i::text,3,'0'),'Synthetic paging account '||i,920001,'CLIENT-SYNTH-ID','INDIVIDUAL' FROM generate_series(1,26)i;
UPDATE gold.dim_customer SET residential_address='Synthetic residential address',residential_postal_code='123456',residential_state='Synthetic residential state',residential_country='SINGAPORE',mailing_address='Synthetic company mailing address',mailing_postal_code='654321',mailing_state='Synthetic mailing state',mailing_country='SINGAPORE',company_address='Synthetic employment company address',company_postal_code='112233',company_state='Synthetic company state',company_country='SINGAPORE',email='synthetic-company@example.invalid',date_incorporated='2000-01-02',id_issuing_country='SINGAPORE' WHERE customer_id=920002;
INSERT INTO gold.dim_account(account_id,account_number,account_name,customer_id,id_number,customer_category_code) VALUES(929001,'0900001','Synthetic registered address company',920002,'CLIENT-CORP-ID','CORPORATION');
INSERT INTO gold.dim_account(account_id,account_number,account_name,customer_id,id_number,customer_category_code) VALUES(929002,'0900002','Synthetic historical inactive risk',920004,'CLIENT-SYNTH-ID','INDIVIDUAL');
BEGIN;
SELECT set_config('cdb.operation_id','00000000-0000-4000-8000-000000009001',true);
INSERT INTO audit.operation(operation_id,operation_kind,actor_subject,actor_provider,database_principal,reason) VALUES('00000000-0000-4000-8000-000000009001','MIGRATION','synthetic-fixture','TEST',session_user,'Synthetic historical inactive risk and account flag');
INSERT INTO shared.account(account_id,gold_account_id,account_number,id_number,account_type_code,record_status) VALUES('00000000-0000-4000-8000-000000009002',929002,'0900002','CLIENT-SYNTH-ID','INDIVIDUAL','ACTIVE');
INSERT INTO individual.account_profile(account_id,account_number,id_number,is_young_investor) VALUES('00000000-0000-4000-8000-000000009002','0900002','CLIENT-SYNTH-ID',true);
INSERT INTO individual.risk_assessment(risk_assignment_id,account_id,risk_type_id,remarks) SELECT '00000000-0000-4000-8000-000000009003','00000000-0000-4000-8000-000000009002',r.risk_type_id,'Synthetic historical inactive assignment' FROM ref.risk_type r JOIN ref.risk_type_scope z USING(risk_type_id) WHERE r.is_active IS FALSE AND r.risk_area='AML' AND z.domain_schema='individual' AND z.subject_kind='ACCOUNT' ORDER BY r.risk_type_id LIMIT 1;
COMMIT;
GRANT USAGE ON SCHEMA shared,individual,joint,corporate,third_party,estate_trustee,da_sub,ref,gold,audit TO cdb_reader,cdb_writer;
GRANT SELECT ON ALL TABLES IN SCHEMA shared,individual,joint,corporate,third_party,estate_trustee,da_sub,ref,gold TO cdb_reader,cdb_writer;
GRANT INSERT,UPDATE,DELETE ON ALL TABLES IN SCHEMA shared,individual,joint,corporate,third_party,estate_trustee,da_sub TO cdb_writer;
REVOKE ALL ON shared.audit_log,individual.audit_log,joint.audit_log,corporate.audit_log,third_party.audit_log,estate_trustee.audit_log,da_sub.audit_log FROM cdb_writer;
GRANT SELECT,INSERT ON audit.operation,audit.reference_snapshot TO cdb_writer;
GRANT USAGE ON SCHEMA app_meta TO cdb_writer;
GRANT SELECT ON app_meta.schema_migration TO cdb_writer;
GRANT SELECT ON audit.operation,audit.all_history TO cdb_reader;
GRANT EXECUTE ON FUNCTION shared.effective_static(jsonb,jsonb,text),shared.gold_static_value(jsonb,text,text),ref.resolve_country(text) TO cdb_reader,cdb_writer;
