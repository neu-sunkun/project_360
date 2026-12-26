package com.workbench;

import static org.junit.jupiter.api.Assertions.*;
import com.workbench.configuration.Database;
import com.workbench.rws.RwsReportDefinition;





import com.workbench.security.User;
import com.workbench.shared.*;
import java.net.URI;
import java.nio.file.*;
import java.sql.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.core.env.*;

@EnabledIfEnvironmentVariable(named="JAVA_TEST_DATABASE_URL",matches=".+")
class RwsReportPostgresTest {
  @Test void singaporeBoundariesClosingSnapshotsBatchesAndSharedCsvWorker() throws Exception {
    URI uri=URI.create(System.getenv("JAVA_TEST_DATABASE_URL"));
    String name="wb_rws_report_"+UUID.randomUUID().toString().replace("-","");
    String[] credentials=uri.getUserInfo().split(":",2);
    String jdbc="jdbc:postgresql://"+uri.getHost()+":"+uri.getPort()+"/";
    Path output=Files.createTempDirectory("wb-rws-report-fixture-");
    try(Connection admin=DriverManager.getConnection(jdbc+"postgres",credentials[0],credentials[1])) {
      admin.createStatement().execute("create database "+name);
      Database db=null;
      try {
        String url="postgresql://"+uri.getRawUserInfo()+"@"+uri.getHost()+":"+uri.getPort()+"/"+name;
        var environment=new StandardEnvironment();
        environment.getPropertySources().addFirst(new MapPropertySource("fixture",Json.map("RWS_DATABASE_URL",url,"EXPORT_STORE_URL",url,"EXPORT_OUTPUT_DIR",output.toString())));
        var env=new Env(environment); db=new Database(env);
        db.update("rws","""
          create schema rws;
          create table rws.rws_clients(acctno varchar(7),nric varchar(50),rws_date date,channel_type varchar(50),block_ind boolean,block_date date,block_remarks text,remarks text,created_by varchar(256),created_date timestamptz,updated_by varchar(256),updated_date timestamptz);
          create table rws.channel_mapping(channel_type varchar(50) primary key,channel_description text);
          insert into rws.channel_mapping values('1','EBiz Online');
          create table rws.rws_audit_log(audit_id text,operation_id text,action text,acctno text,occurred_at timestamptz,actor_username text,actor_provider text,before_values jsonb,after_values jsonb);
          insert into rws.rws_clients values('ONE0001','FIXTURE-ID','2026-10-22','1',true,'2026-10-22','Fixture block','Fixture remark','fixture','2026-10-21T16:00:00Z','editor','2026-10-22T15:59:59.999999Z'),('ONE0002','FIXTURE-ID','2026-10-23','1',false,null,null,null,'fixture','2026-10-22T16:00:00Z',null,null);
          insert into rws.rws_audit_log select 'audit-close','operation-close','DELETE','CLOSED1','2026-10-22T12:00:00+08','deleter','fixture',jsonb_set(to_jsonb(r),'{acctno}','"CLOSED1"'::jsonb),null from rws.rws_clients r where acctno='ONE0001';
          insert into rws.rws_audit_log select 'audit-update','operation-update','UPDATE','ONE0001','2026-10-22T23:59:59.999999+08','editor','fixture',to_jsonb(r),to_jsonb(r) from rws.rws_clients r where acctno='ONE0001';
          insert into rws.rws_audit_log select 'audit-partial','operation-partial','DELETE','ONE0001','2026-10-23T12:00:00+08','deleter','fixture',to_jsonb(r),null from rws.rws_clients r where acctno='ONE0001';
          insert into rws.rws_clients select 'B'||lpad(n::text,6,'0'),'BATCH-ID','2026-10-20','1',false,null,null,'=SUM(1)','fixture','2026-10-20T12:00:00+08',null,null from generate_series(1,1050) n;
          """);
        var report=new RwsReportDefinition(db);
        var opening=Json.object(report.preview(Json.map("action","OPENING","endDate","2026-10-22"),null));
        assertEquals(1L,opening.get("totalCount"));
        assertEquals("ONE0001",Json.objects(opening.get("items")).getFirst().get("accountNumber"));
        assertEquals("EBiz Online",Json.objects(opening.get("items")).getFirst().get("channelDescription"));
        assertTrue(Json.text(Json.objects(opening.get("items")).getFirst().get("createdDate")).endsWith("+08:00"));
        var amendment=Json.object(report.preview(Json.map("action","AMENDMENT","endDate","2026-10-22"),null));
        assertEquals(1L,amendment.get("totalCount"));
        var closing=Json.object(report.preview(Json.map("action","CLOSING","endDate","2026-10-22"),null));
        assertEquals(1L,closing.get("totalCount"));
        var closed=Json.objects(closing.get("items")).getFirst();
        assertEquals("CLOSED1",closed.get("accountNumber")); assertEquals("Fixture block",closed.get("blockRemarks"));
        assertEquals("deleter",closed.get("deletedBy")); assertEquals("audit-close",closed.get("auditId"));
        var closeRows=new ArrayList<Map<String,Object>>(); report.rows(Json.object(closing.get("parameters")),Map.of(),closeRows::add,()->false);
        assertEquals(1,closeRows.size());
        assertEquals(0L,Json.object(report.preview(Json.map("action","CLOSING","endDate","2026-10-23"),null)).get("totalCount"));
        assertEquals(1L,Json.object(report.preview(Json.map("action","AMENDMENT","endDate","2026-10-23"),null)).get("totalCount"));
        var batch=Json.object(report.preview(Json.map("action","OPENING","endDate","2026-10-20"),null));
        assertEquals(1050L,batch.get("totalCount")); assertEquals(50,Json.objects(batch.get("items")).size());
        var spec=Json.object(batch.get("parameters"));
        int[] emitted={0}; report.rows(spec,Map.of(),row->emitted[0]++,()->false); assertEquals(1050,emitted[0]);
        assertThrows(IllegalStateException.class,()->report.rows(spec,Map.of(),row->{},()->true));
      } finally {
        if(db!=null) db.close();
        admin.createStatement().execute("drop database "+name+" with (force)");
      }
    } finally {
      if(output.startsWith(Path.of(System.getProperty("java.io.tmpdir"))) && output.getFileName().toString().startsWith("wb-rws-report-fixture-")) {
        try(var files=Files.list(output)) { for(var file:files.toList()) Files.deleteIfExists(file); }
        Files.deleteIfExists(output);
      }
    }
  }
}
