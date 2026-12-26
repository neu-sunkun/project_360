package com.workbench.cdb;
import static org.junit.jupiter.api.Assertions.*;
import com.workbench.security.User;
import com.workbench.shared.*;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.mock.env.MockEnvironment;

/** Native SQL acceptance in a synthetic database whose login cannot connect to real CDB. */
@EnabledIfEnvironmentVariable(named="CDB_OPERATIONS_TEST",matches="true")
class CdbReportReadTest {
 @Test void prefixLookupsAndUnpagedExportUseTheReviewedCutoff(){
  String url=System.getenv("CDB_DATABASE_URL");assertTrue(url.matches(".*?/cdb_ops_test_[a-z0-9_]+$"));
  var env=new Env(new MockEnvironment().withProperty("CDB_DATABASE_URL",url).withProperty("CDB_WRITER_DATABASE_URL",System.getenv("CDB_WRITER_DATABASE_URL")).withProperty("CDB_ALLOW_DISPOSABLE_TEST_DATABASE","true"));
  LocalDate today=LocalDate.now(ZoneId.of("Asia/Singapore"));
  String from=today.minusDays(1).toString(),to=today.plusDays(1).toString();
  try(var reads=new CloseRead(env);var writes=new CloseWrite(env)){
   var ops=new CdbOperations(reads.db,writes.db);var suggestions=Json.objects(ops.lookup("accounts","1123"));assertEquals(1,suggestions.size());assertEquals("1123001",suggestions.getFirst().get("number"));
   assertThrows(ApiException.class,()->ops.lookup("accounts","11"));assertTrue(Json.objects(ops.lookup("accounts","003")).stream().allMatch(r->Json.text(r.get("number")).startsWith("003")));
   var actor=new User("fixture","report-reviewer","Synthetic reviewer",null,List.of("reviewer"),Map.of(),"");var create=command();create.put("goldAccountId",900008);create.put("profile",Map.of());UUID id=UUID.fromString(Json.text(Json.object(ops.save("individual",null,create,actor)).get("accountId")));
   var initial=Json.object(new CdbHistory(reads.db).read("individual",id,"created","account",from,to,1,0,true));
   assertEquals(1,Json.objects(initial.get("items")).size());
   assertTrue(Json.objects(Json.objects(initial.get("items")).getFirst().get("changes")).stream().anyMatch(change->"account_profile".equals(change.get("entityTable"))));
   for(int i=0;i<3;i++)edit(ops,id,actor,"Synthetic edit "+i);
   var history=new CdbHistory(reads.db);var preview=Json.object(history.read("individual",id,"all","all",from,to,1,0,true));var parameters=Json.object(preview.get("parameters"));assertNotNull(parameters.get("cutoff"));assertEquals(1,Json.objects(preview.get("items")).size());assertEquals(1,((Number)preview.get("total")).longValue());var account=Json.objects(preview.get("items")).getFirst();assertTrue(((Number)account.get("eventCount")).longValue()>3);assertEquals(4,((Number)account.get("operationCount")).intValue());
   edit(ops,id,actor,"After preview");var report=new CdbReport(reads.db);assertEquals(((Number)preview.get("total")).longValue(),report.count(parameters));var rows=new ArrayList<Map<String,Object>>();report.rows(parameters,rows::add,()->false);assertEquals(((Number)preview.get("total")).intValue(),rows.size());assertEquals(account.get("id"),rows.getFirst().get("id"));assertEquals(account.get("eventCount"),rows.getFirst().get("eventCount"));assertTrue(rows.stream().noneMatch(r->Json.text(r.get("changeDetails")).contains("After preview")));assertTrue(Json.text(rows.getFirst().get("changeDetails")).contains("Synthetic edit 1 → Synthetic edit 2"));
   long auditBefore=reads.db.read(s->s.scalar("SELECT count(*) FROM audit.all_history",List.of()));
   for(String type:List.of("individual","joint","corporate","third-party","estate-trustee","da-sub")){
    var grouped=Json.object(history.read(type,null,"all","all",from,to,1,0,true));var p=Json.object(grouped.get("parameters"));var exported=new ArrayList<Map<String,Object>>();report.rows(p,exported::add,()->false);assertEquals(report.count(p),exported.size());assertEquals(exported.size(),exported.stream().map(r->r.get("id")).distinct().count());if(!exported.isEmpty())assertEquals(Json.objects(grouped.get("items")).getFirst().get("eventCount"),exported.getFirst().get("eventCount"));
    if(exported.size()>1){var next=Json.object(history.read(type,null,"all","all",from,to,1,1,true,Json.text(p.get("cutoff"))));assertEquals(exported.get(1).get("id"),Json.objects(next.get("items")).getFirst().get("id"));}
   }
   long auditAfter=reads.db.read(s->s.scalar("SELECT count(*) FROM audit.all_history",List.of()));assertEquals(auditBefore,auditAfter);
  }
 }
 @Test void riskAddedAtCreationStaysWithNewAccountAndLaterRiskChangesAreAmendments(){
  String url=System.getenv("CDB_DATABASE_URL");assertTrue(url.matches(".*?/cdb_ops_test_[a-z0-9_]+$"));
  var env=new Env(new MockEnvironment().withProperty("CDB_DATABASE_URL",url).withProperty("CDB_WRITER_DATABASE_URL",System.getenv("CDB_WRITER_DATABASE_URL")).withProperty("CDB_ALLOW_DISPOSABLE_TEST_DATABASE","true"));
  try(var reads=new CloseRead(env);var writes=new CloseWrite(env)){
   var ops=new CdbOperations(reads.db,writes.db);
   var actor=new User("fixture","lifecycle-reviewer","Synthetic lifecycle reviewer",null,List.of("reviewer"),Map.of(),"");
   var types=reads.db.read(s->s.rows("SELECT json_build_object('id',r.risk_type_id)::text FROM ref.risk_type r JOIN ref.risk_type_scope z USING(risk_type_id) WHERE r.risk_area='AML' AND r.is_active AND z.is_active AND z.domain_schema='individual' AND z.subject_kind='ACCOUNT' ORDER BY r.risk_type_id LIMIT 2",List.of()));
   assertEquals(2,types.size());
   var create=command();create.put("goldAccountId",900009);
   create.put("changes",List.of(Json.map("entity","risk_assessment","id",UUID.randomUUID().toString(),"action","add","values",Json.map("risk_type_id",types.getFirst().get("id")))));
   var id=UUID.fromString(Json.text(Json.object(ops.save("individual",null,create,actor)).get("accountId")));
   var amend=command();amend.put("version",Json.object(ops.editor("individual",id)).get("version"));
   amend.put("changes",List.of(Json.map("entity","risk_assessment","id",UUID.randomUUID().toString(),"action","add","values",Json.map("risk_type_id",types.getLast().get("id")))));
   ops.save("individual",id,amend,actor);
   var history=new CdbHistory(reads.db);var report=new CdbReport(reads.db);
   var day=LocalDate.now(ZoneId.of("Asia/Singapore")).toString();
   for(String kind:List.of("created","amended","archived")){
    var preview=Json.object(history.read("individual",id,kind,"account",day,day,20,0,true));
    var spec=Json.object(preview.get("parameters"));var rows=new ArrayList<Map<String,Object>>();report.rows(spec,rows::add,()->false);
    assertEquals(kind.equals("archived")?0:1,rows.size());assertEquals(rows.size(),report.count(spec));
    if(kind.equals("created"))assertTrue(Json.text(rows.getFirst().get("changeDetails")).contains("Added Account details"));
    if(kind.equals("amended"))assertEquals(1,rows.getFirst().get("eventCount"));
    if(!rows.isEmpty())assertTrue(Json.text(rows.getFirst().get("changeDetails")).contains("Added AML/CFT risk"));
   }
  }
 }
 static Map<String,Object> command(){return Json.map("commandId",UUID.randomUUID().toString(),"auditNote","Synthetic report acceptance","changes",new ArrayList<>());}
 static void edit(CdbOperations ops,UUID id,User actor,String note){var body=command();body.put("version",Json.object(ops.editor("individual",id)).get("version"));body.put("changes",List.of(Json.map("entity","account_profile","id",id.toString(),"action","update","values",Map.of("remarks",note))));ops.save("individual",id,body,actor);}
 static class CloseRead implements AutoCloseable {final ReadDatabase db;CloseRead(Env e){db=new ReadDatabase(e);}public void close(){db.close();}}
 static class CloseWrite implements AutoCloseable {final WriteDatabase db;CloseWrite(Env e){db=new WriteDatabase(e);}public void close(){db.close();}}
}
