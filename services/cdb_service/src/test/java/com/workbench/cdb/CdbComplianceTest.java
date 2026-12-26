package com.workbench.cdb;
import static org.junit.jupiter.api.Assertions.*;
import com.workbench.shared.*;
import com.workbench.security.User;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.mock.env.MockEnvironment;

@EnabledIfEnvironmentVariable(named="CDB_OPERATIONS_TEST",matches="true")
class CdbComplianceTest {
 @Test void nativeGoldScopeRiskAssignmentsMissingProfilesAndPagingRemainSeparate(){
  String url=System.getenv("CDB_DATABASE_URL");assertTrue(url.matches(".*?/cdb_ops_test_[a-z0-9_]+$"));
  var env=new Env(new MockEnvironment().withProperty("CDB_DATABASE_URL",url).withProperty("CDB_WRITER_DATABASE_URL",System.getenv("CDB_WRITER_DATABASE_URL")).withProperty("CDB_ALLOW_DISPOSABLE_TEST_DATABASE","true"));
  var read=new ReadDatabase(env);var write=new WriteDatabase(env);
  try{
   var ops=new CdbOperations(read,write);var reader=new CdbCompliance(read);var user=new User("fixture","client-summary","Synthetic reviewer",null,List.of("reviewer"),Map.of(),"");
   var empty=Json.object(reader.accounts("920001",0));assertTrue(Json.array(empty.get("items")).isEmpty());assertEquals("joint",available(empty,920002).get("type"));assertEquals("corporate",available(Json.object(reader.accounts("920002",0)),920003).get("type"));assertNull(available(empty,920005).get("type"));
   UUID individual=create(ops,"individual",920001,user),estate=create(ops,"estate-trustee",920004,user);create(ops,"joint",920002,user);create(ops,"corporate",920003,user);create(ops,"individual",920006,user);
   // Same ID text in another GOLD customer must never confer client/account membership.
   for(int i=1;i<=26;i++)create(ops,"individual",921000+i,user);
   var editor=Json.object(ops.editor("individual",individual));var changes=new ArrayList<Map<String,Object>>();var assignmentIds=new HashSet<String>();
   for(String section:List.of("risk_assessment","tax_risk_assessment")){
    var risk=Json.objects(Json.object(editor.get("lookups")).get(section+":risk")).stream().filter(r->Boolean.TRUE.equals(r.get("active"))).findFirst().orElseThrow();String id=UUID.randomUUID().toString();assignmentIds.add(id);
    changes.add(Json.map("entity",section,"id",id,"action","add","values",Json.map("risk_type_id",risk.get("value"),"remarks","Synthetic linked risk")));
   }
   var edit=command();edit.put("version",editor.get("version"));edit.put("changes",changes);ops.save("individual",individual,edit,user);
   long auditBefore=read.read(s->s.scalar("SELECT count(*) FROM audit.all_history",List.of()));
   var first=Json.object(reader.accounts("920001",0));assertEquals(25,Json.array(first.get("items")).size());assertEquals(true,first.get("hasNext"));assertEquals(false,first.get("hasPrevious"));
   var all=new ArrayList<>(Json.objects(first.get("items")));var next=Json.object(reader.accounts("920001",1));all.addAll(Json.objects(next.get("items")));assertEquals(29,all.size());assertEquals(false,next.get("hasNext"));assertEquals(true,next.get("hasPrevious"));
   assertTrue(all.stream().noneMatch(r->Set.of(920003,920005,920006).contains(((Number)r.get("goldAccountId")).intValue())));
   var profile=all.stream().filter(r->individual.toString().equals(r.get("id"))).findFirst().orElseThrow();assertNull(profile.get("amlHigh"));assertEquals(assignmentIds,Json.objects(profile.get("risks")).stream().map(r->Json.text(r.get("id"))).collect(java.util.stream.Collectors.toSet()));assertEquals(Set.of("AML","TAX"),Json.objects(profile.get("risks")).stream().map(r->r.get("area")).collect(java.util.stream.Collectors.toSet()));
   assertTrue(Json.objects(first.get("availableAccounts")).stream().noneMatch(a->Set.of(920001,920002,920004).contains(((Number)a.get("goldAccountId")).intValue())));
   assertTrue(all.stream().anyMatch(r->estate.toString().equals(r.get("id"))&&"estate-trustee".equals(r.get("type"))));
   long auditAfter=read.read(s->s.scalar("SELECT count(*) FROM audit.all_history",List.of()));assertEquals(auditBefore,auditAfter);
   assertThrows(ApiException.class,()->reader.accounts("bad",0));assertThrows(ApiException.class,()->reader.accounts("2147483648",0));assertThrows(ApiException.class,()->reader.accounts("920001",-1));
   assertTrue(Json.array(Json.object(reader.accounts("999999",0)).get("items")).isEmpty());
  }finally{read.close();write.close();}
 }
 static Map<String,Object> available(Map<String,Object> data,int id){return Json.objects(data.get("availableAccounts")).stream().filter(r->((Number)r.get("goldAccountId")).intValue()==id).findFirst().orElseThrow();}
 static Map<String,Object> command(){return Json.map("commandId",UUID.randomUUID().toString(),"auditNote","Synthetic compliance acceptance","changes",List.of());}
 static UUID create(CdbOperations ops,String type,int gold,User user){var body=command();body.put("goldAccountId",gold);body.put("profile",Map.of());return UUID.fromString(Json.text(Json.object(ops.save(type,null,body,user)).get("accountId")));}
}
