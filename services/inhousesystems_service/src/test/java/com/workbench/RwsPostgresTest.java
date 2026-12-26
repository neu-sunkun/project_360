package com.workbench;

import static org.junit.jupiter.api.Assertions.*;
import com.workbench.configuration.Database;
import com.workbench.rws.RwsRepository;
import com.workbench.security.User;
import com.workbench.shared.*;
import java.net.URI;
import java.sql.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.core.env.*;

/** Synthetic fixtures only, in a generated disposable database. */
@EnabledIfEnvironmentVariable(named="JAVA_TEST_DATABASE_URL", matches=".+")
class RwsPostgresTest {
  @Test void scopesEnrichmentCrudDuplicatesRevisionsAndAuditRollback() throws Exception {
    URI uri=URI.create(System.getenv("JAVA_TEST_DATABASE_URL"));
    String name="wb_rws_it_"+UUID.randomUUID().toString().replace("-","");
    String[] credentials=uri.getUserInfo().split(":",2);
    String jdbc="jdbc:postgresql://"+uri.getHost()+":"+uri.getPort()+"/";
    try(Connection admin=DriverManager.getConnection(jdbc+"postgres",credentials[0],credentials[1])) {
      admin.createStatement().execute("CREATE DATABASE "+name);
      Database db=null;
      try {
        var environment=new StandardEnvironment();
        environment.getPropertySources().addFirst(new MapPropertySource("fixture",Json.map("RWS_DATABASE_URL","postgresql://"+uri.getRawUserInfo()+"@"+uri.getHost()+":"+uri.getPort()+"/"+name)));
        db=new Database(new Env(environment));
        db.update("rws","""
          create schema rws; create schema gold;
          create table rws.rws_clients(acctno varchar(7) not null,nric varchar(50) not null,rws_date date,channel_type varchar(50),block_ind boolean not null default false,block_date date,block_remarks text,remarks text,created_by varchar(256),created_date timestamptz not null default now(),updated_by varchar(256),updated_date timestamptz);
          create table rws.channel_mapping(channel_type varchar(50) primary key,channel_description varchar(255) not null);
          insert into rws.channel_mapping values('1','EBiz Online'),('2','EBiz Portal');
          create table rws.rws_audit_log(audit_id varchar(36) primary key,operation_id varchar(36) not null,action varchar(6) not null,acctno varchar(7) not null,nric varchar(50) not null,channel_type varchar(50),occurred_at timestamptz default now(),actor_subject varchar(256) not null,actor_provider varchar(64) not null,actor_username varchar(256) not null,snapshot_version smallint,before_values jsonb,after_values jsonb,changed_fields varchar(1024),operation_size integer);
          create table gold.dim_account(account_id integer,account_number text,account_name text,customer_id integer,id_number text,nationality text,residence_country text,permanent_residence text,dealer_code text);
          create table gold.dim_customer(customer_id integer,id_number text,nationality text,residence_country text,pr_status boolean);
          create table gold.dim_dealer(dealer_code text,name text);
          insert into gold.dim_customer values(1,'CUSTOMER-ID','SG','SG',true);
          insert into gold.dim_dealer values('D01','Fixture Dealer');
          insert into gold.dim_account values(101,'SYN0001','Fixture Existing',1,'ACCOUNT-ID','MY','SG',null,'D01'),(102,'SYN0002','Fixture Available',1,'S****123A','SG','SG',null,'D01'),(103,'SYN0003','Fixture Fallback',null,'ACCOUNT-FALLBACK','SG','SG',null,'D01');
          insert into rws.rws_clients(acctno,nric,channel_type) values('SYN0001','SAVED-ID','1'),('OLD0001','ORPHAN-ID','2');
          """);
        var repository=new RwsRepository(db);
        var user=new User("entra","fixture-oid","Fixture User","fixture@example.invalid",List.of("reviewer"),Map.of(),"");
        var available=Json.objects(Json.object(repository.suggestions("SYN",false)).get("items"));
        assertEquals(2,available.size()); assertEquals("SYN0002",available.getFirst().get("accountNumber"));
        assertEquals("CUSTOMER-ID",available.getFirst().get("nric"));
        assertEquals(102,available.getFirst().get("accountId"));
        assertEquals(1,available.getFirst().get("clientId"));
        assertEquals("ACCOUNT-FALLBACK",Json.object(repository.available("SYN0003")).get("nric"));
        var current=Json.objects(Json.object(repository.suggestions("SYN0001",true)).get("items")).getFirst();
        assertEquals("SAVED-ID",current.get("nric")); assertEquals("Fixture Dealer",current.get("dealerName")); assertEquals("MY",current.get("nationality")); assertEquals("Yes",current.get("prStatus"));
        assertEquals(101,current.get("accountId")); assertEquals(1,current.get("clientId"));
        assertThrows(ApiException.class,()->repository.available("SYN0001"));
        assertEquals(1,Json.objects(Json.object(repository.suggestions("OLD",true)).get("items")).size());
        assertEquals(2,Json.objects(Json.object(repository.accounts(Map.of())).get("items")).size());
        var compliance=Json.object(repository.clientAcknowledgments("1",0));
        assertEquals(1,Json.objects(compliance.get("items")).size());
        assertEquals("SYN0001",Json.objects(compliance.get("items")).getFirst().get("accountNumber"));
        assertEquals(current.get("revision"),Json.objects(compliance.get("items")).getFirst().get("revision"));
        assertEquals(current.get("channelDescription"),Json.objects(compliance.get("items")).getFirst().get("channelDescription"));
        assertEquals(current.get("blocked"),Json.objects(compliance.get("items")).getFirst().get("blocked"));
        assertEquals("SYN0002",Json.objects(compliance.get("availableAccounts")).getFirst().get("accountNumber"));
        assertEquals(1,Json.objects(compliance.get("availableAccounts")).size());
        assertEquals(0,Json.objects(Json.object(repository.clientAcknowledgments("999",0)).get("items")).size());
        assertThrows(ApiException.class,()->repository.clientAcknowledgments("not-a-client",0));
        var missingBlockRemark=Json.map("accountNumber","SYN0002","channelType","1","blocked",true,"blockRemarks","   ");
        assertThrows(ApiException.class,()->repository.write("CREATE",missingBlockRemark,user));
        var body=Json.map("accountNumber","SYN0002","channelType","1","blocked",true,"blockRemarks","Fixture block","remarks","Fixture input");
        repository.write("CREATE",body,user);
        assertEquals("Fixture User",db.query("rws","select created_by from rws.rws_clients where acctno='SYN0002'").getFirst().get("created_by"));
        assertThrows(ApiException.class,()->repository.write("CREATE",body,user));
        var saved=Json.objects(Json.object(repository.suggestions("SYN0002",true)).get("items")).getFirst();
        assertEquals("CUSTOMER-ID",saved.get("nric")); assertNotNull(saved.get("blockDate"));
        var invalidBlockedEdit=Json.map("accountNumber","SYN0002","revision",saved.get("revision"),"channelType","1","blocked",true,"blockRemarks","\t ");
        assertThrows(ApiException.class,()->repository.write("UPDATE",invalidBlockedEdit,user));
        var edit=Json.map("accountNumber","SYN0002","revision",saved.get("revision"),"channelType","2","blocked",false,"remarks","Changed");
        repository.write("UPDATE",edit,user);
        assertEquals("Fixture User",db.query("rws","select updated_by from rws.rws_clients where acctno='SYN0002'").getFirst().get("updated_by"));
        assertThrows(ApiException.class,()->repository.write("UPDATE",edit,user));
        var changed=Json.objects(Json.object(repository.suggestions("SYN0002",true)).get("items")).getFirst();
        assertNull(changed.get("blockDate")); assertNull(changed.get("blockRemarks"));
        // Audit rejection must roll back the client change too.
        db.update("rws","create function rws.reject_audit() returns trigger language plpgsql as $$ begin raise exception 'fixture rejection'; end $$; create trigger reject_audit before insert on rws.rws_audit_log for each row execute function rws.reject_audit()");
        var rejected=Json.map("accountNumber","SYN0002","revision",changed.get("revision"),"channelType","1","blocked",false,"remarks","Must roll back");
        assertThrows(RuntimeException.class,()->repository.write("UPDATE",rejected,user));
        assertEquals("Changed",Json.object(repository.existing("SYN0002",Json.text(changed.get("revision")))).get("remarks"));
        db.update("rws","drop trigger reject_audit on rws.rws_audit_log");
        var deletion=Json.map("accountNumber","SYN0002","revision",changed.get("revision"),"confirmed",false);
        assertThrows(ApiException.class,()->repository.write("DELETE",deletion,user));
        deletion.put("confirmed",true); repository.write("DELETE",deletion,user);
        assertEquals(3,Json.objects(Json.object(repository.history()).get("items")).size());
        assertTrue(db.query("rws","select actor_username,actor_subject from rws.rws_audit_log").stream()
            .allMatch(row -> "Fixture User".equals(row.get("actor_username")) && "fixture-oid".equals(row.get("actor_subject"))));
        db.update("rws","insert into rws.rws_clients select * from rws.rws_clients where acctno='SYN0001'");
        assertThrows(ApiException.class,()->repository.existing("SYN0001",Json.text(current.get("revision"))));
        var duplicate=Json.map("accountNumber","SYN0001","revision",current.get("revision"),"confirmed",true);
        assertThrows(ApiException.class,()->repository.write("DELETE",duplicate,user));
        assertEquals(1,Json.objects(Json.object(repository.suggestions("SYN0002",false)).get("items")).size());
        db.update("rws","insert into gold.dim_customer values(2,'S****123A','SG','SG',false); insert into gold.dim_account values(104,'SYN0004','Masked Source',2,'S****123A','SG','SG',null,'D01')");
        var masked=Json.map("accountNumber","SYN0004","channelType","1","blocked",false);
        assertThrows(ApiException.class,()->repository.write("CREATE",masked,user));
        db.update("rws","""
          insert into rws.rws_clients(acctno,nric,channel_type,created_date,updated_date) values
            ('SORT001','FIXTURE-ID','1','2026-01-01 00:00:00+00',null),
            ('SORT002','FIXTURE-ID','1','2026-01-03 00:00:00+00',null),
            ('SORT003','FIXTURE-ID','1','2026-01-01 00:00:00+00','2026-01-03 00:00:00+00'),
            ('SORT004','FIXTURE-ID','1','2026-01-01 00:00:00+00','2026-01-04 00:00:00+00')
          """);
        var ordered = new ArrayList<String>();
        for (int page=0; page<4; page++) {
          var rows=Json.objects(Json.object(repository.accounts(
            Map.of("search","SORT","size","1","page",Integer.toString(page)))).get("items"));
          ordered.add(Json.text(rows.getFirst().get("accountNumber")));
        }
        assertEquals(List.of("SORT004","SORT002","SORT003","SORT001"),ordered);
        // The lightweight card queries preserve paging and client boundaries.
        db.update("rws","insert into gold.dim_customer values(3,'PAGING-ID','SG','SG',false); insert into gold.dim_account select 200+g,'P'||lpad(g::text,6,'0'),'Paging Account',3,'PAGING-ID','SG','SG',null,'D01' from generate_series(1,52) g; insert into rws.rws_clients(acctno,nric,channel_type) select account_number,'PAGING-ID','1' from gold.dim_account where customer_id=3");
        var firstPage=Json.object(repository.clientAcknowledgments("3",0));
        assertEquals(50,Json.objects(firstPage.get("items")).size());
        assertEquals(true,firstPage.get("hasNext")); assertEquals(false,firstPage.get("hasPrevious"));
        var nextPage=Json.object(repository.clientAcknowledgments("3",1));
        assertEquals(2,Json.objects(nextPage.get("items")).size());
        assertEquals(false,nextPage.get("hasNext")); assertEquals(true,nextPage.get("hasPrevious"));
        assertTrue(Json.objects(firstPage.get("items")).stream().allMatch(r->Json.text(r.get("accountNumber")).startsWith("P")));
        assertEquals(0,Json.objects(firstPage.get("availableAccounts")).size());
        assertEquals(0,Json.objects(Json.object(repository.clientAcknowledgments("2147483648",0)).get("items")).size());
      } finally {
        if(db!=null) db.close();
        admin.createStatement().execute("DROP DATABASE "+name+" WITH (FORCE)");
      }
    }
  }
}
