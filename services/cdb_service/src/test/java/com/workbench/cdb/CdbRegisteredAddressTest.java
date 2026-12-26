package com.workbench.cdb;
import static org.junit.jupiter.api.Assertions.*;
import com.workbench.shared.*;
import com.workbench.security.User;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.mock.env.MockEnvironment;

@EnabledIfEnvironmentVariable(named="CDB_OPERATIONS_TEST",matches="true")
class CdbRegisteredAddressTest {
 @Test void mailingAddressResolvesLiveWhileManualClearsAndAuditLinksRemainIntact(){
  String url=System.getenv("CDB_DATABASE_URL");assertTrue(url.matches(".*?/cdb_ops_test_[a-z0-9_]+$"));
  var env=new Env(new MockEnvironment().withProperty("CDB_DATABASE_URL",url).withProperty("CDB_WRITER_DATABASE_URL",System.getenv("CDB_WRITER_DATABASE_URL")).withProperty("CDB_ALLOW_DISPOSABLE_TEST_DATABASE","true"));var read=new ReadDatabase(env);var write=new WriteDatabase(env);
  try{
   var ops=new CdbOperations(read,write);var actor=new User("fixture","registered-address-reviewer","Synthetic reviewer",null,List.of("reviewer"),Map.of(),"");
   var create=command();create.put("goldAccountId",929001);create.put("profile",Map.of());UUID id=CdbQuery.id(Json.text(Json.object(ops.save("corporate",null,create,actor)).get("accountId")));
   var original=effective(read,id);assertEquals("Synthetic company mailing address",original.get("registered_address_line_1"));assertEquals("GOLD",original.get("registered_address_source"));
   var local=stored(read,id);assertNull(local.get("registered_address_line_1"));assertNull(local.get("registered_address_source"));assertNull(original.get("incorporation_country_code"));
   var manual=command();manual.put("version",Json.object(ops.editor("corporate",id)).get("version"));manual.put("changes",List.of(Json.map("entity","account_profile","id",id.toString(),"action","update","values",Map.of(),"overrides",Json.map("registered_address_line_1","Synthetic verified manual address","registered_postal_code",null))));ops.save("corporate",id,manual,actor);
   assertEquals("Synthetic verified manual address",effective(read,id).get("registered_address_line_1"));assertEquals("MANUAL",effective(read,id).get("registered_address_source"));assertNull(effective(read,id).get("registered_postal_code"));
   var clear=command();clear.put("version",Json.object(ops.editor("corporate",id)).get("version"));clear.put("changes",List.of(Json.map("entity","account_profile","id",id.toString(),"action","update","values",Map.of(),"overrides",Collections.singletonMap("registered_address_line_1",null))));ops.save("corporate",id,clear,actor);assertNull(effective(read,id).get("registered_address_line_1"));assertEquals("MANUAL",effective(read,id).get("registered_address_source"));
   var reset=command();reset.put("version",Json.object(ops.editor("corporate",id)).get("version"));reset.put("changes",List.of(Json.map("entity","account_profile","id",id.toString(),"action","update","values",Map.of(),"useGold",List.of("registered_address"))));ops.save("corporate",id,reset,actor);
   assertEquals(original,effective(read,id));assertNull(stored(read,id).get("registered_address_line_1"));
   var root=read.read(s->s.rows("SELECT to_jsonb(a)::text FROM shared.account a WHERE account_id=?",List.of(id)).getFirst());assertEquals(929001,((Number)root.get("gold_account_id")).intValue());
   for(var body:List.of(create,manual,clear,reset)){
    var events=read.read(s->s.rows("SELECT json_build_object('account',a.account_id,'before',a.before_values,'after',a.after_values,'actor',a.actor_subject)::text FROM audit.all_history a WHERE a.operation_id=?",List.of(CdbQuery.id(Json.text(body.get("commandId"))))));assertFalse(events.isEmpty());assertTrue(events.stream().allMatch(e->id.toString().equals(e.get("account"))&&actor.ownerKey().equals(e.get("actor"))));assertTrue(events.stream().anyMatch(e->e.get("after")!=null));
   }
   var fallback=read.read(s->s.rows("SELECT shared.effective_static(?::jsonb,?::jsonb,'mailing')::text",List.of(Json.encode(Json.map("registered_address_line_1","Synthetic legacy address","registered_address_source","LEGACY")),"{}" )).getFirst());assertEquals("Synthetic legacy address",fallback.get("registered_address_line_1"));assertEquals("LEGACY",fallback.get("registered_address_source"));
  }finally{read.close();write.close();}
 }
 static Map<String,Object> command(){return Json.map("commandId",UUID.randomUUID().toString(),"auditNote","Synthetic registered-address verification","changes",List.of());}
 static Map<String,Object> effective(ReadDatabase read,UUID id){return read.read(s->s.rows("SELECT static_values::text FROM corporate.company_static WHERE account_id=?",List.of(id)).getFirst());}
 static Map<String,Object> stored(ReadDatabase read,UUID id){return read.read(s->s.rows("SELECT to_jsonb(p)::text FROM corporate.account_profile p WHERE account_id=?",List.of(id)).getFirst());}
}
