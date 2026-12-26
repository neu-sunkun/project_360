package com.workbench.cdb;
import static org.junit.jupiter.api.Assertions.*;
import com.workbench.shared.*;
import com.workbench.security.User;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.mock.env.MockEnvironment;

@EnabledIfEnvironmentVariable(named="CDB_OPERATIONS_TEST",matches="true")
class CdbRiskEditorTest {
 @Test void onlyActiveRisksAreSelectableWhileHistoricalAssignmentsAndAccountFlagsRoundTrip(){
  String url=System.getenv("CDB_DATABASE_URL");assertTrue(url.matches(".*?/cdb_ops_test_[a-z0-9_]+$"));
  var env=new Env(new MockEnvironment().withProperty("CDB_DATABASE_URL",url).withProperty("CDB_WRITER_DATABASE_URL",System.getenv("CDB_WRITER_DATABASE_URL")).withProperty("CDB_ALLOW_DISPOSABLE_TEST_DATABASE","true"));var read=new ReadDatabase(env);var write=new WriteDatabase(env);
  try{
   var ops=new CdbOperations(read,write);var repository=new CdbRepository(read);UUID account=CdbQuery.id("00000000-0000-4000-8000-000000009002"),assignment=CdbQuery.id("00000000-0000-4000-8000-000000009003");
   for(String type:List.of("individual","joint","corporate","third-party","estate-trustee","da-sub")){
    var model=Json.object(ops.editor(type,null));for(var lookup:Json.object(model.get("lookups")).entrySet())if(lookup.getKey().endsWith(":risk"))assertTrue(Json.objects(lookup.getValue()).stream().allMatch(r->Boolean.TRUE.equals(r.get("active"))),"Inactive risk leaked into creation choices for "+type);
   }
   var editor=Json.object(ops.editor("individual",account));var section=Json.objects(editor.get("sections")).stream().filter(e->"risk_assessment".equals(e.get("key"))).findFirst().orElseThrow();var row=Json.objects(section.get("rows")).getFirst();String stored=Json.text(Json.object(row.get("values")).get("risk_type_id"));
   var recorded=Json.object(Json.object(row.get("recordedReferences")).get("risk_type_id"));assertEquals(stored,recorded.get("value"));assertEquals(false,recorded.get("active"));assertFalse(Json.text(recorded.get("label")).isBlank());assertTrue(Json.objects(Json.object(editor.get("lookups")).get("risk_assessment:risk")).stream().noneMatch(r->stored.equals(r.get("value"))));
   assertEquals(true,Json.object(repository.detail("individual",account)).get("youngInvestor"));
   var actor=new User("fixture","risk-editor","Synthetic reviewer",null,List.of("reviewer"),Map.of(),"");var edit=command();edit.put("version",editor.get("version"));edit.put("changes",List.of(Json.map("entity","risk_assessment","id",assignment.toString(),"action","update","values",Json.map("remarks","Updated synthetic historic remarks")),Json.map("entity","account_profile","id",account.toString(),"action","update","values",Json.map("is_young_investor",false))));ops.save("individual",account,edit,actor);
   var detail=Json.object(repository.detail("individual",account));assertEquals(false,detail.get("youngInvestor"));var shown=Json.objects(Json.objects(detail.get("riskSubjects")).getFirst().get("amlRisks")).stream().filter(r->assignment.toString().equals(r.get("id"))).findFirst().orElseThrow();assertEquals(stored,shown.get("riskTypeId"));assertEquals("Updated synthetic historic remarks",shown.get("remarks"));
   var events=read.read(s->s.rows("SELECT json_build_object('before',before_values,'after',after_values)::text FROM audit.all_history WHERE operation_id=? AND entity_table='risk_assessment'",List.of(CdbQuery.id(Json.text(edit.get("commandId"))))));assertEquals(1,events.size());assertEquals(stored,Json.object(events.getFirst().get("before")).get("risk_type_id"));assertEquals(stored,Json.object(events.getFirst().get("after")).get("risk_type_id"));
   var invalid=command();invalid.put("version",Json.object(ops.editor("individual",account)).get("version"));invalid.put("changes",List.of(Json.map("entity","risk_assessment","id",UUID.randomUUID().toString(),"action","add","values",Json.map("risk_type_id",stored))));assertEquals(400,assertThrows(ApiException.class,()->ops.save("individual",account,invalid,actor)).status);
   long rejectedAudits=read.read(s->s.scalar("SELECT count(*) FROM audit.all_history WHERE operation_id=?",List.of(CdbQuery.id(Json.text(invalid.get("commandId"))))));assertEquals(0,rejectedAudits);
   var clear=command();clear.put("version",Json.object(ops.editor("individual",account)).get("version"));clear.put("changes",List.of(Json.map("entity","account_profile","id",account.toString(),"action","update","values",Collections.singletonMap("is_young_investor",null))));ops.save("individual",account,clear,actor);var cleared=Json.object(repository.detail("individual",account));assertTrue(cleared.containsKey("youngInvestor"));assertNull(cleared.get("youngInvestor"));
  }finally{read.close();write.close();}
 }
 static Map<String,Object> command(){return Json.map("commandId",UUID.randomUUID().toString(),"auditNote","Synthetic risk display acceptance","changes",List.of());}
}
