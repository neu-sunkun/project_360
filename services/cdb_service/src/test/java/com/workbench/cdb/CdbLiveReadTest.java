package com.workbench.cdb;
import static org.junit.jupiter.api.Assertions.*;
import com.workbench.shared.*;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.mock.env.MockEnvironment;

/** Opt-in SELECT-only acceptance using the service login. No fixture DDL or data writes. */
@EnabledIfEnvironmentVariable(named="CDB_LIVE_READ_TEST",matches="true")
class CdbLiveReadTest {
 ReadDatabase db;
 CdbRepository repository;
 @BeforeEach void setup(){var env=new MockEnvironment().withProperty("CDB_DATABASE_URL",System.getenv("CDB_DATABASE_URL"));db=new ReadDatabase(new Env(env));repository=new CdbRepository(db);}
 @AfterEach void close(){db.close();}
 @Test void accountListsReturnLatestUpdatesAcrossPagesForEveryType(){
  for (String type : CdbQuery.SCHEMAS.keySet()) {
   var firstPage = Json.objects(Json.object(repository.accounts(type,"","all","all","all",10,0)).get("items"));
   var secondPage = Json.objects(Json.object(repository.accounts(type,"","all","all","all",10,10)).get("items"));
   assertFalse(firstPage.isEmpty(), type);
   var seen = new HashSet<>();
   Instant preceding = Instant.MAX;
   for (var page : List.of(firstPage,secondPage)) {
    for (var item : page) {
     var updated = OffsetDateTime.parse(Json.text(item.get("updatedAt"))).toInstant();
     assertFalse(updated.isAfter(preceding), type + " is out of date order across pages");
     assertTrue(seen.add(item.get("id")), type + " returned a duplicate across pages");
     preceding = updated;
    }
   }
  }
 }
 @Test void groupedReportsReadRealAuditSnapshotsWithoutChangingThem(){
  long before=db.read(s->s.scalar("SELECT count(*) FROM audit.all_history",List.of()));var history=new CdbHistory(db);var report=new CdbReport(db);
  for(String type:List.of("individual","joint","corporate","third-party","estate-trustee","da-sub")){
   var newest=db.read(s->s.rows("SELECT json_build_object('at',max(occurred_at))::text FROM audit.all_history WHERE domain_schema=?",List.of(CdbQuery.SCHEMAS.get(type)))).getFirst();assertNotNull(newest.get("at"));String date=OffsetDateTime.parse(Json.text(newest.get("at"))).atZoneSameInstant(ZoneId.of("Asia/Singapore")).toLocalDate().toString();
   var preview=Json.object(history.read(type,null,"all","all",date,date,2,0,true));assertTrue(((Number)preview.get("total")).longValue()>0);var items=Json.objects(preview.get("items"));assertFalse(items.isEmpty());assertEquals(items.size(),items.stream().map(r->r.get("id")).distinct().count());
   var item=items.getFirst();String id=Json.text(item.get(type.equals("da-sub")?"daId":"accountId"));var scoped=new LinkedHashMap<>(Json.object(preview.get("parameters")));scoped.put("accountId",id);var exported=new ArrayList<Map<String,Object>>();report.rows(scoped,exported::add,()->false);assertEquals(1,report.count(scoped));assertEquals(1,exported.size());assertEquals(item.get("eventCount"),exported.getFirst().get("eventCount"));assertEquals(Json.array(item.get("auditReferences")).size(),Json.array(item.get("changes")).size());assertFalse(Json.text(exported.getFirst().get("changeDetails")).isBlank());
   System.out.println("CDB grouped report live read: "+type+", groups="+preview.get("total")+", first-account events="+item.get("eventCount"));
   long started=System.nanoTime();var log=Json.object(history.grouped(type,null,"all","all",null,null,2,0,null));var first=Json.objects(log.get("items")).getFirst();var original=Json.objects(first.get("changes")).getFirst();assertTrue(original.containsKey("before"));assertTrue(original.containsKey("after"));assertNotNull(log.get("cutoff"));String key=Json.text(first.get(type.equals("da-sub")?"daId":"accountId"));var raw=Json.object(history.read(type,CdbQuery.id(key),"all","all",null,null,100,0,false));var nativeIds=Json.objects(raw.get("items")).stream().map(r->r.get("id")).collect(java.util.stream.Collectors.toSet());assertEquals(nativeIds,Json.objects(first.get("changes")).stream().map(r->r.get("id")).collect(java.util.stream.Collectors.toSet()));System.out.println("CDB grouped history live read: "+type+", ms="+((System.nanoTime()-started)/1_000_000));
  }
  long after=db.read(s->s.scalar("SELECT count(*) FROM audit.all_history",List.of()));assertEquals(before,after);
 }
 @Test void corporateSample1129884PreviewsTheCompleteGoldMailingBlock(){
  var samples=db.read(s->s.rows("SELECT json_build_object('gold',a.account_id,'address',c.mailing_address,'postal',c.mailing_postal_code,'state',c.mailing_state,'country',c.mailing_country)::text FROM gold.dim_account a JOIN gold.dim_customer c ON c.customer_id=a.customer_id WHERE a.account_number=?",List.of("1129884")));
  assertEquals(1,samples.size());var sample=samples.getFirst();assertTrue(sample.get("address") instanceof String text&&!text.isBlank(),"Expected GOLD mailing data for the supplied sample");
  var preview=Json.object(new CdbOperations(db,null).goldPreview(((Number)sample.get("gold")).intValue(),"corporate"));var values=Json.object(Json.object(preview.get("rootStatic")).get("account_profile"));
  for(var field:Map.of("registered_address_line_1","address","registered_postal_code","postal","registered_state","state","registered_country","country").entrySet())assertTrue(Objects.equals(sample.get(field.getValue()),values.get(field.getKey())),"Registered field must match its corresponding GOLD mailing field: "+field.getKey());
  assertEquals("GOLD",values.get("registered_address_source"));assertNull(values.get("registered_address_line_2"));assertNull(values.get("registered_address_line_3"));assertNull(values.get("registered_address_line_4"));
 }
 @Test void registeredAddressMailingMappingIsAvailableToTheRestrictedLiveReader(){
  String local="{\"registered_address_line_1\":null,\"registered_postal_code\":null,\"registered_state\":null,\"registered_country\":null,\"registered_address_line_2\":null,\"registered_address_source\":null}";
  String gold="{\"company_address\":\"Different synthetic company address\",\"company_postal_code\":\"001234\",\"company_state\":\"Different company state\",\"company_country\":\"SINGAPORE\",\"mailing_address\":\"Synthetic mailing address\",\"mailing_postal_code\":\"009876\",\"mailing_state\":\"Synthetic mailing state\",\"mailing_country\":\"MALAYSIA\"}";
  var mapped=db.read(s->s.rows("SELECT shared.effective_static(?::jsonb,?::jsonb,'mailing')::text",List.of(local,gold)).getFirst());
  assertEquals("Synthetic mailing address",mapped.get("registered_address_line_1"));assertEquals("009876",mapped.get("registered_postal_code"));assertEquals("Synthetic mailing state",mapped.get("registered_state"));assertEquals("MALAYSIA",mapped.get("registered_country"));assertEquals("GOLD",mapped.get("registered_address_source"));assertNull(mapped.get("registered_address_line_2"));assertNull(mapped.get("incorporation_country_code"));
  var cleared=db.read(s->s.rows("SELECT shared.effective_static(?::jsonb,?::jsonb,'mailing')::text",List.of("{\"registered_address_line_1\":null,\"registered_address_source\":\"MANUAL\"}",gold)).getFirst());assertNull(cleared.get("registered_address_line_1"));assertEquals("MANUAL",cleared.get("registered_address_source"));
 }
 @Test void creationLookupsAreTypedAndPreviewDetailsStayGoldFirst(){
  var ops=new CdbOperations(db,null);
  for(var entry:Map.of("individual","INDIVIDUAL","joint","JOINT","corporate","CORPORATION").entrySet()){
   var sample=db.read(s->s.rows("SELECT json_build_object('id',account_id,'prefix',left(account_number,3))::text FROM gold.dim_account a WHERE "+CdbOperations.GOLD_CATEGORY+"=? AND length(account_number)>=3 ORDER BY account_id LIMIT 1",List.of(entry.getValue())));assertFalse(sample.isEmpty());
   var suggestions=Json.objects(ops.lookup("accounts",Json.text(sample.getFirst().get("prefix")),entry.getKey()));assertFalse(suggestions.isEmpty());
   var ids=suggestions.stream().map(r->((Number)r.get("id")).intValue()).toList();var categories=db.read(s->s.rows("SELECT json_build_object('category',"+CdbOperations.GOLD_CATEGORY+")::text FROM gold.dim_account a WHERE account_id IN ("+CdbRepository.markers(ids.size())+")",ids));assertTrue(categories.stream().allMatch(r->entry.getValue().equals(r.get("category"))),"Creation lookup returned another account category");
   var preview=Json.object(ops.goldPreview(((Number)sample.getFirst().get("id")).intValue(),entry.getKey()));assertFalse(Json.array(preview.get("members")).isEmpty());
   if(entry.getKey().equals("corporate")){var values=Json.object(Json.object(preview.get("rootStatic")).get("account_profile"));assertTrue(values.containsKey("registered_address_line_1"));assertNull(values.get("incorporation_country_code"));}
  }
 }
 @Test void client360ComplianceKeepsExactGoldMembershipAndNativeRiskLinks(){
  var compliance=new CdbCompliance(db);
  for(String type:CdbCompliance.TYPES){
   var nativeRows=db.read(s->s.rows("SELECT json_build_object('gold',r.gold_account_id)::text FROM ("+CdbQuery.root(type)+") r WHERE r.gold_account_id>0 ORDER BY r.gold_account_id LIMIT 1",List.of()));assertFalse(nativeRows.isEmpty());
   var clients=db.read(s->s.rows("SELECT json_build_object('client',customer_id)::text FROM gold.dim_account WHERE account_id=? AND customer_id>0",List.of(((Number)nativeRows.getFirst().get("gold")).intValue())));
   assertFalse(clients.isEmpty(),"Expected linked source records for "+type);
   String client=Json.text(clients.getFirst().get("client"));long started=System.nanoTime();var data=Json.object(compliance.accounts(client,0));System.out.println("CDB Client 360 "+type+" projection: "+((System.nanoTime()-started)/1_000_000)+"ms");assertFalse(Json.array(data.get("items")).isEmpty());
   var gold=db.read(s->s.rows("SELECT json_build_object('id',account_id)::text FROM gold.dim_account WHERE customer_id=?",List.of(Integer.parseInt(client))));
   var goldIds=gold.stream().map(r->Json.text(r.get("id"))).collect(java.util.stream.Collectors.toSet());
   for(var item:Json.objects(data.get("items"))){assertTrue(goldIds.contains(Json.text(item.get("goldAccountId"))),"CDB record escaped native GOLD client membership");var risks=db.read(s->CdbRepository.risks(s,Json.text(item.get("type")),CdbQuery.id(Json.text(item.get("id")))));assertTrue(risks.equals(item.get("risks")),"Summary must preserve every native risk assignment");}
   for(var available:Json.objects(data.get("availableAccounts")))assertTrue(goldIds.contains(Json.text(available.get("goldAccountId"))),"Create candidate escaped client membership");
  }
 }
 @Test void loginAndCurrentRoleHaveNoBusinessWriteRights(){
  db.read(s->{var row=s.rows("SELECT json_build_object('session',session_user,'role',current_user,'readonly',current_setting('transaction_read_only'))::text",List.of()).getFirst();assertEquals("cdb_service_reader",row.get("session"));assertEquals(row.get("session"),row.get("role"));assertEquals("on",row.get("readonly"));assertEquals(0,s.scalar("SELECT count(*) FROM information_schema.role_table_grants WHERE grantee=current_user AND privilege_type IN ('INSERT','UPDATE','DELETE','TRUNCATE')",List.of()));return null;});
 }
 @Test void storedRiskAssignmentsReachTheMatchingProfileSubject(){
  var rows=db.read(s->s.rows("SELECT json_build_object('id',p.account_id)::text FROM individual.account_profile p WHERE EXISTS(SELECT 1 FROM individual.risk_assessment r WHERE r.account_id=p.account_id) AND EXISTS(SELECT 1 FROM individual.tax_risk_assessment r WHERE r.account_id=p.account_id) ORDER BY p.account_id LIMIT 1",List.of()));
  assertFalse(rows.isEmpty(),"Expected a source profile with both assignment families");
  UUID id=UUID.fromString(Json.text(rows.getFirst().get("id")));
  var expected=db.read(s->s.rows("SELECT json_build_object('id',risk_assignment_id,'area','AML')::text FROM individual.risk_assessment WHERE account_id=? UNION ALL SELECT json_build_object('id',risk_assignment_id,'area','TAX')::text FROM individual.tax_risk_assessment WHERE account_id=?",List.of(id,id)));
  var detail=Json.object(repository.detail("individual",id));
  var subjects=Json.objects(detail.get("riskSubjects"));assertEquals(1,subjects.size());
  assertEquals(id.toString(),subjects.getFirst().get("id"));assertEquals("ACCOUNT",subjects.getFirst().get("scope"));
  for(String area:List.of("AML","TAX")){
   var nativeIds=expected.stream().filter(row->area.equals(row.get("area"))).map(row->row.get("id")).collect(java.util.stream.Collectors.toSet());
   var shown=Json.objects(subjects.getFirst().get(area.equals("AML")?"amlRisks":"taxRisks"));
   assertEquals(nativeIds,shown.stream().map(row->row.get("id")).collect(java.util.stream.Collectors.toSet()),"Display must preserve every native "+area+" assignment");
   assertTrue(shown.stream().allMatch(row->!Json.text(row.get("label")).isBlank()),"Risk catalogue labels must be populated");
  }
 }
 @Test void everyAccountFamilySupportsLivePageDetailRelatedAndHistory(){
  var history=new CdbHistory(db);
  for(String type:List.of("individual","joint","corporate","third-party","estate-trustee","da-sub")){
   var page=Json.object(repository.accounts(type,"","all","all","all",2,0));assertTrue(((Number)page.get("total")).longValue()>0,"Expected imported records for "+type);
   var rows=Json.objects(page.get("items"));assertFalse(rows.isEmpty());
   for(var item:rows){UUID id=UUID.fromString(Json.text(item.get("id")));var detail=Json.object(repository.detail(type,id));assertEquals(type,detail.get("type"));assertEquals(id.toString(),detail.get("id"));
    var linkedClient=db.read(s->s.rows("SELECT json_build_object('id',c.customer_id)::text FROM ("+CdbQuery.root(type)+") r LEFT JOIN gold.dim_account a ON a.account_id=r.gold_account_id LEFT JOIN gold.dim_customer c ON c.customer_id=a.customer_id WHERE r.id=?",List.of(id)).getFirst().get("id"));
    assertEquals(linkedClient,detail.get("goldClientId"),"Link must follow the account's GOLD client");
    var owners=Json.objects(detail.get("owners"));assertFalse(owners.isEmpty(),"Native holder/applicant link missing for "+type);
    var related=Json.object(repository.related(type,id,UUID.fromString(Json.text(owners.getFirst().get("id"))),2,0));
    for(var other:Json.objects(related.get("items"))){assertNotEquals(id.toString(),other.get("id"));assertEquals(CdbQuery.identity(owners.getFirst().get("idNumber")),CdbQuery.identity(other.get("matchedIdNumber")));}
    if(type.equals("joint"))assertTrue(Json.objects(detail.get("riskSubjects")).stream().anyMatch(subject->"ACCOUNT".equals(subject.get("scope"))));
   }
   var events=Json.object(history.read(type,null,"all","all",null,null,2,0,false));assertTrue(((Number)events.get("total")).longValue()>0,"Imported audit baseline missing for "+type);
   var event=Json.objects(events.get("items")).getFirst();String date=OffsetDateTime.parse(Json.text(event.get("occurredAt"))).atZoneSameInstant(ZoneId.of("Asia/Singapore")).toLocalDate().toString();
   var report=Json.object(history.read(type,null,"all","all",date,date,2,0,true));assertTrue(((Number)report.get("total")).longValue()>0,"Singapore report day excluded its own event");
   var business=Json.object(history.read(type,null,"business","all",null,null,2,0,false));
   assertTrue(Json.objects(business.get("items")).stream().noneMatch(row->List.of("MIGRATION","MAINTENANCE").contains(row.get("operationKind"))),"Controlled changes must not become business events");
  }
  var daIds=db.read(s->s.rows("SELECT json_build_object('id',da_id)::text FROM da_sub.account WHERE da_kind_code='INDIVIDUAL' ORDER BY da_id LIMIT 1",List.of()));
  assertFalse(daIds.isEmpty());var da=Json.object(repository.detail("da-sub",UUID.fromString(Json.text(daIds.getFirst().get("id")))));
  assertTrue(Json.objects(da.get("owners")).stream().allMatch(owner->"DA_APPLICANT".equals(owner.get("scope"))));
 }
}
