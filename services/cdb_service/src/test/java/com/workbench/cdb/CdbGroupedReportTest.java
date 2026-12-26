package com.workbench.cdb;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import com.workbench.shared.*;
import java.util.*;
import org.junit.jupiter.api.Test;

class CdbGroupedReportTest {
 static final String ACCOUNT="00000000-0000-4000-8000-000000000001",RISK="00000000-0000-4000-8000-000000000002",PERSON="00000000-0000-4000-8000-000000000003";
 static Map<String,Object> event(String type,String table,String action,Object before,Object after){return Json.map("id",UUID.randomUUID().toString(),"operationId","synthetic-operation","type",CdbQuery.SCHEMAS.get(type),"entityTable",table,"action",action,"accountId",ACCOUNT,"daId",ACCOUNT,"accountNumber","0001123","occurredAt","2026-01-01T00:00:00Z","actor","Synthetic reviewer","reason","Synthetic audit note","before",before,"after",after,"changedFields",List.of());}
 @Test void allFamiliesDescribeRiskAdditionRemovalAndFieldChanges()throws Exception{
  var session=mock(ReadDatabase.Session.class);when(session.rows(anyString(),anyList())).thenAnswer(call->{String sql=call.getArgument(0);if(sql.contains("ref\".\"risk_type"))return List.of(Json.map("description","Special Interest Person (SIP)"));return List.of();});
  for(String type:CdbQuery.SCHEMAS.keySet()){
   var details=new CdbReportDetails(session,type);String table=switch(type){case "joint","corporate"->"account_risk_assessment";case "estate-trustee"->"trustee_risk_assessment";case "da-sub"->"corporate_risk_assessment";default->"risk_assessment";};
   var added=details.change(event(type,table,"CREATE",null,Json.map("risk_type_id",RISK,"remarks","Synthetic risk reason")));assertTrue(Json.text(added.get("title")).contains("Added AML/CFT risk: Special Interest Person (SIP)"));assertTrue(Json.objects(added.get("fields")).stream().anyMatch(f->"Synthetic risk reason".equals(f.get("after"))));
   var removed=details.change(event(type,table,"DELETE",Json.map("risk_type_id",RISK),null));assertTrue(Json.text(removed.get("title")).startsWith("Removed AML/CFT risk: Special Interest Person (SIP)"));
   var update=details.change(event(type,type.equals("da-sub")?"account":type.equals("estate-trustee")?"estate_profile":"account_profile","UPDATE",Json.map("remarks","Old note","updated_at","old"),Json.map("remarks","New note","updated_at","new")));var fields=Json.objects(update.get("fields"));assertEquals(1,fields.size());assertEquals("Old note",fields.getFirst().get("before"));assertEquals("New note",fields.getFirst().get("after"));
  }
 }
 @Test void deletedPersonSnapshotsAndNativeRiskSubjectSurviveWithoutCurrentRows()throws Exception{
  var session=mock(ReadDatabase.Session.class);when(session.rows(anyString(),anyList())).thenAnswer(call->{String sql=call.getArgument(0);if(sql.contains("audit.all_history"))return List.of(Json.map("full_name","Synthetic authorised person","id_number","SYNTH-PERSON"));if(sql.contains("ref\".\"risk_type"))return List.of(Json.map("description","Global Tax Obligation Countries"));return List.of();});
  var details=new CdbReportDetails(session,"third-party");var risk=event("third-party","tax_risk_assessment","DELETE",Json.map("authorisation_id",PERSON,"risk_type_id",RISK),null);var person=event("third-party","authorisation","DELETE",Json.map("full_name","Synthetic authorised person","id_number","SYNTH-PERSON","authorisation_status","ACTIVE"),null);
  var grouped=details.account(Json.map("id",ACCOUNT,"events",List.of(risk,person)));assertEquals(2,grouped.get("eventCount"));assertEquals(1,grouped.get("operationCount"));var changes=Json.objects(grouped.get("changes"));assertTrue(Json.text(changes.getFirst().get("title")).contains("Removed Tax risk: Global Tax Obligation Countries · Authorised person: Synthetic authorised person"));assertTrue(Json.text(changes.get(1).get("title")).contains("Removed Authorised person: Synthetic authorised person"));var exported=CdbReport.exportRow(grouped);assertEquals("0001123",exported.get("accountNumber"));assertTrue(Json.text(exported.get("changeDetails")).contains("Audit note: Synthetic audit note"));assertTrue(Json.text(exported.get("changeDetails")).contains("ACTIVE → Not recorded"));assertEquals(2,Json.array(grouped.get("auditReferences")).size());
 }
 @Test void groupsUseNativeIdsAndPaginationFollowsGrouping(){var filter=CdbReport.filter(CdbReportTest.spec());String sql=CdbReport.grouped(filter,true);assertTrue(sql.contains("coalesce(a.account_id::text,a.da_id::text,'unlinked:'||a.audit_id::text)"));assertFalse(sql.contains("GROUP BY account_number"));assertTrue(sql.indexOf("GROUP BY report_key")<sql.indexOf("LIMIT ? OFFSET ?"));assertTrue(sql.contains("json_agg("));}
 @Test void historyDescriptionsRetainOriginalSnapshotsAndEveryAuditIdentifier()throws Exception{
  var session=mock(ReadDatabase.Session.class);var raw=event("individual","account_profile","UPDATE",Json.map("remarks","Old"),Json.map("remarks","New"));var detailed=new CdbReportDetails(session,"individual",true).change(raw);assertEquals(raw.get("before"),detailed.get("before"));assertEquals(raw.get("after"),detailed.get("after"));assertEquals(raw.get("id"),detailed.get("id"));assertEquals(raw.get("operationId"),detailed.get("operationId"));assertEquals("New",Json.objects(detailed.get("fields")).getFirst().get("after"));assertFalse(new CdbReportDetails(session,"individual").change(raw).containsKey("before"));
 }
}
