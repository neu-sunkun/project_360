package com.workbench.cdb;
import static org.junit.jupiter.api.Assertions.*;
import com.workbench.security.User;
import com.workbench.shared.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.mock.env.MockEnvironment;

/** Commits only in a separately provisioned synthetic database; its login cannot connect to real CDB. */
@EnabledIfEnvironmentVariable(named="CDB_OPERATIONS_TEST",matches="true")
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class CdbOperationsTest {
 static ReadDatabase reads;static WriteDatabase writes;static CdbOperations ops;
 static User user=new User("entra","synthetic-operator","Synthetic Operator",null,List.of("reviewer"),Map.of("tid","synthetic-tenant"),"");
 @BeforeAll static void setup(){
  String url=System.getenv("CDB_WRITER_DATABASE_URL");assertNotNull(url);assertTrue(url.matches(".*?/cdb_ops_test_[a-z0-9_]+$"));
  var env=new Env(new MockEnvironment().withProperty("CDB_DATABASE_URL",System.getenv("CDB_DATABASE_URL")).withProperty("CDB_WRITER_DATABASE_URL",url).withProperty("CDB_ALLOW_DISPOSABLE_TEST_DATABASE","true"));
  reads=new ReadDatabase(env);writes=new WriteDatabase(env);ops=new CdbOperations(reads,writes);
  reads.ready();
  writes.ready();
  long readerWritePermission=reads.read(s->s.scalar("SELECT has_table_privilege('shared.account','UPDATE')::int",List.of()));
  long writerGoldWritePermission=writes.transaction(s->s.scalar("SELECT has_table_privilege('gold.dim_account','UPDATE')::int",List.of()));
  assertEquals(0L,readerWritePermission);
  assertEquals(0L,writerGoldWritePermission);
 }
 @AfterAll static void close(){if(reads!=null)reads.close();if(writes!=null)writes.close();}
 static Map<String,Object> command(){return Json.map("commandId",UUID.randomUUID().toString(),"auditNote","Synthetic operational acceptance","changes",new ArrayList<>());}
 static UUID create(String type,int goldId){var body=command();body.put("goldAccountId",goldId);body.put("profile",Map.of());return UUID.fromString(Json.text(Json.object(ops.save(type,null,body,user)).get("accountId")));}
 static Map<String,Object> editor(String type,UUID id){return Json.object(ops.editor(type,id));}
 static Map<String,Object> patch(String type,UUID id,Map<String,Object> change){var body=command();body.put("version",editor(type,id).get("version"));body.put("changes",List.of(change));return body;}
 static long history(UUID operation){return reads.read(s->s.scalar("SELECT count(*) FROM audit.all_history WHERE operation_id=?",List.of(operation)));}
 static Map<String,Object> row(String entity,UUID id,Map<String,Object> values){return Json.map("entity",entity,"id",id.toString(),"action","update","values",values);}
 static Map<String,Object> add(String entity,UUID id,Map<String,Object> values){var r=row(entity,id,values);r.put("action","add");return r;}
 static UUID firstRisk(String type,String entity){var m=editor(type,null);var options=Json.objects(Json.object(m.get("lookups")).get(entity+":risk"));return UUID.fromString(Json.text(options.stream().filter(o->Boolean.TRUE.equals(o.get("active"))).findFirst().orElseThrow().get("value")));}

 @Test @Order(1) void allAccountKindsCreateEditAndAuditNativeRows(){
  for(var spec:List.of(List.of("individual",900001),List.of("joint",900002),List.of("corporate",900003),List.of("estate-trustee",900004))){
   String type=spec.get(0).toString();UUID id=create(type,((Number)spec.get(1)).intValue());String entity=type.equals("estate-trustee")?"estate_profile":"account_profile";
   var body=patch(type,id,row(entity,id,Map.of("remarks","Synthetic amended remarks")));var result=Json.object(ops.save(type,id,body,user));UUID operation=UUID.fromString(Json.text(result.get("operationId")));assertTrue(history(operation)>0);
   var detail=Json.object(new CdbRepository(reads).detail(type,id));assertEquals("Synthetic amended remarks",detail.get("remarks"));
   if(type.equals("joint"))assertEquals(2,Json.objects(detail.get("owners")).size());
  }
  var third=command();third.put("goldAccountId",900005);var person=add("authorisation",UUID.randomUUID(),Map.of("authorisation_status","ACTIVE"));person.put("idNumber","SYNTHETIC-UNMATCHED-TP");person.put("overrides",Map.of("full_name","Synthetic unmatched authorised person"));third.put("changes",List.of(person));UUID tp=UUID.fromString(Json.text(Json.object(ops.save("third-party",null,third,user)).get("accountId")));assertEquals(1,Json.objects(Json.object(new CdbRepository(reads).detail("third-party",tp)).get("people")).size());
  for(String kind:List.of("INDIVIDUAL","CORPORATE")){
   var body=command();body.put("daKind",kind);body.put("numberParts",List.of("SYNTH",kind,"00001"));body.put("profile",Map.of("is_high_aml_risk",true));String section=kind.equals("CORPORATE")?"corporate_profile":"individual_applicant";
   var applicant=add(section,UUID.randomUUID(),kind.equals("INDIVIDUAL")?Map.of("applicant_sequence",1):Map.of());applicant.put("idNumber","SYNTHETIC-DA-"+kind);applicant.put("overrides",Map.of("full_name","Synthetic DA "+kind));body.put("changes",List.of(applicant));
   var result=Json.object(ops.save("da-sub",null,body,user));UUID id=UUID.fromString(Json.text(result.get("accountId")));assertEquals(1,Json.objects(Json.object(new CdbRepository(reads).detail("da-sub",id)).get("owners")).size());
   ops.save("da-sub",id,patch("da-sub",id,row("account",id,Map.of("remarks","Synthetic DA edit"))),user);
  }
 }
 @Test @Order(2) void revisionsRetriesAndRollbackPreserveHistoryAndLinks(){
  UUID id=create("individual",900006);var original=editor("individual",id);UUID risk=firstRisk("individual","risk_assessment"),assignment=UUID.randomUUID();
  var change=add("risk_assessment",assignment,Map.of("risk_type_id",risk.toString(),"remarks","Synthetic risk reason"));var body=command();body.put("version",original.get("version"));body.put("changes",List.of(change));
  var saved=Json.object(ops.save("individual",id,body,user));UUID op=UUID.fromString(Json.text(saved.get("operationId")));assertEquals(1,history(op));
  assertEquals(true,Json.object(ops.save("individual",id,body,user)).get("replayed"));assertEquals(1,history(op));assertEquals(true,Json.object(ops.commandStatus(op,user)).get("committed"));
  var reused=new LinkedHashMap<>(body);reused.put("auditNote","Different command content");assertEquals(409,assertThrows(ApiException.class,()->ops.save("individual",id,reused,user)).status);
  var stale=command();stale.put("version",original.get("version"));stale.put("changes",List.of(row("account_profile",id,Map.of("remarks","Stale write"))));assertEquals(409,assertThrows(ApiException.class,()->ops.save("individual",id,stale,user)).status);
  var invalid=patch("individual",id,add("risk_assessment",UUID.randomUUID(),Map.of("risk_type_id",UUID.randomUUID().toString())));assertEquals(400,assertThrows(ApiException.class,()->ops.save("individual",id,invalid,user)).status);assertEquals(0,history(UUID.fromString(Json.text(invalid.get("commandId")))));
  var detail=Json.object(new CdbRepository(reads).detail("individual",id));var risks=Json.objects(Json.objects(detail.get("riskSubjects")).getFirst().get("amlRisks"));assertEquals(assignment.toString(),risks.getFirst().get("id"));
  var tag=reads.read(s->CdbRiskTags.catalogue(s,"individual")).stream()
      .filter(option->option.riskTypeIds().contains(risk)).findFirst().orElseThrow();
  var filtered=Json.object(new CdbRepository(reads).accounts(
      "individual","SYNTH-6","all","all","ACTIVE",10,0,tag.id().toString(),true));
  var matching=Json.objects(filtered.get("items"));
  assertEquals(1,matching.size());
  var matches=Json.objects(matching.getFirst().get("riskTagMatches"));
  assertEquals(1,matches.size());
  assertEquals(tag.id().toString(),matches.getFirst().get("id"));
  assertEquals("AML",matches.getFirst().get("area"));
  var event=reads.read(s->s.rows("SELECT json_build_object('before',before_values,'after',after_values,'actor',actor_subject)::text FROM audit.all_history WHERE operation_id=?",List.of(op)).getFirst());assertNull(event.get("before"));assertNotNull(event.get("after"));assertEquals(user.ownerKey(),event.get("actor"));
 }
 @Test @Order(3) void goldFirstManualClearAndExplicitResetDoNotRelinkPeople(){
  UUID account=create("corporate",900007),personId=UUID.randomUUID();var person=add("corporate_person",personId,Map.of());person.put("goldCustomerId",900001);
  ops.save("corporate",account,patch("corporate",account,person),user);
  assertEquals("person1@example.invalid",effectiveEmail(account,personId));
  var clear=row("corporate_person",personId,Map.of());clear.put("overrides",Collections.singletonMap("email_address",null));ops.save("corporate",account,patch("corporate",account,clear),user);
  assertNull(effectiveEmail(account,personId));
  var nativeRow=reads.read(s->s.rows("SELECT to_jsonb(p)::text FROM corporate.corporate_person p WHERE corporate_person_id=?",List.of(personId)).getFirst());assertEquals("MANUAL",nativeRow.get("email_address_source"));assertEquals(900001,((Number)nativeRow.get("gold_customer_id")).intValue());assertEquals("SYNTHETIC-ID-1",nativeRow.get("id_number"));
  var reset=row("corporate_person",personId,Map.of());reset.put("useGold",List.of("email_address"));ops.save("corporate",account,patch("corporate",account,reset),user);assertEquals("person1@example.invalid",effectiveEmail(account,personId));
  UUID second=UUID.randomUUID();var explicitEmpty=add("corporate_person",second,Map.of());explicitEmpty.put("goldCustomerId",900002);explicitEmpty.put("overrides",Collections.singletonMap("email_address",null));ops.save("corporate",account,patch("corporate",account,explicitEmpty),user);assertNull(effectiveEmail(account,second),"A new explicit manual clear must not repopulate from GOLD");
  var addressClear=row("corporate_person",personId,Map.of());addressClear.put("overrides",Collections.singletonMap("address_line_1",null));ops.save("corporate",account,patch("corporate",account,addressClear),user);
  var address=reads.read(s->s.rows("SELECT json_build_object('value',static_values->'address_line_1','source',static_values->'address_source','country',static_values->'address_country')::text FROM corporate.person_static WHERE corporate_person_id=?",List.of(personId)).getFirst());assertNull(address.get("value"));assertEquals("MANUAL",address.get("source"));assertEquals("SINGAPORE",address.get("country"));
  var forged=row("corporate_person",personId,Map.of("email_address_source","GOLD"));assertEquals(400,assertThrows(ApiException.class,()->ops.save("corporate",account,patch("corporate",account,forged),user)).status);
  var relink=row("corporate_person",personId,Map.of());relink.put("goldCustomerId",900002);assertEquals(400,assertThrows(ApiException.class,()->ops.save("corporate",account,patch("corporate",account,relink),user)).status);
  var cross=patch("corporate",account,row("corporate_person",UUID.randomUUID(),Map.of("remarks","Wrong parent")));assertEquals(400,assertThrows(ApiException.class,()->ops.save("corporate",account,cross,user)).status);
 }
 @Test @Order(4) void everyRiskFamilyKeepsItsNativeSubjectAndTaxScope(){
  for(String type:List.of("individual","joint","corporate","third-party","estate-trustee","da-sub")){
   var ids=reads.read(s->s.rows(type.equals("da-sub")?"SELECT json_build_object('id',da_id)::text FROM da_sub.account ORDER BY da_kind_code":"SELECT json_build_object('id',id)::text FROM ("+CdbQuery.root(type)+") r",List.of()));
   for(var selected:ids){UUID id=uuid(selected.get("id"));var current=editor(type,id);
    for(String personSection:type.equals("corporate")?List.of("corporate_person"):type.equals("estate-trustee")?List.of("trustee_assignment"):type.equals("da-sub")&&"CORPORATE".equals(current.get("daKind"))?List.of("corporate_person"):List.<String>of()){
     var person=add(personSection,UUID.randomUUID(),Map.of());person.put("idNumber","SYNTHETIC-SCOPE-"+UUID.randomUUID());person.put("overrides",Map.of("full_name","Synthetic risk subject"));ops.save(type,id,patch(type,id,person),user);
    }
    current=editor(type,id);var sections=Json.objects(current.get("sections"));
    for(var section:sections){String key=Json.text(section.get("key"));if(!key.endsWith("risk_assessment"))continue;
     boolean corporate="CORPORATE".equals(current.get("daKind"));if(type.equals("da-sub")&&(corporate&&key.startsWith("individual_")||!corporate&&!key.startsWith("individual_")))continue;
     var values=new LinkedHashMap<String,Object>();values.put("risk_type_id",firstRisk(type,key).toString());
     for(var field:Json.objects(section.get("fields"))){String name=Json.text(field.get("name"));if(!Set.of("holder_id","corporate_person_id","authorisation_id","trustee_assignment_id","applicant_id").contains(name))continue;String target=Json.text(Json.object(field.get("reference")).get("table"));var parent=sections.stream().filter(p->target.equals(p.get("key"))).findFirst().orElseThrow();values.put(name,Json.objects(parent.get("rows")).getFirst().get("id"));}
     if(Json.objects(section.get("rows")).stream().anyMatch(r->values.entrySet().stream().allMatch(v->Objects.equals(Json.object(r.get("values")).get(v.getKey()),v.getValue()))))continue;
     UUID assignment=UUID.randomUUID();ops.save(type,id,patch(type,id,add(key,assignment,values)),user);
     var model=editor(type,id);assertTrue(Json.objects(model.get("sections")).stream().filter(e->key.equals(e.get("key"))).flatMap(e->Json.objects(e.get("rows")).stream()).anyMatch(r->assignment.toString().equals(r.get("id"))));
    }
   }
  }
 }
 static UUID uuid(Object value){return UUID.fromString(value.toString());}
 static Object effectiveEmail(UUID account,UUID person){return reads.read(s->s.rows("SELECT json_build_object('email',static_values->'email_address')::text FROM corporate.person_static WHERE corporate_person_id=? AND account_id=?",List.of(person,account)).getFirst().get("email"));}
}

