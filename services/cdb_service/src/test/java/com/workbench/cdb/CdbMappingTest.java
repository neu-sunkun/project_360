package com.workbench.cdb;
import static org.junit.jupiter.api.Assertions.*;
import com.workbench.shared.*;
import java.util.*;
import org.junit.jupiter.api.Test;

class CdbMappingTest {
 @Test void exactIdsPreserveLeadingZeroesAndNeverGroupMaskedValues(){
   assertEquals("001ABC",CdbQuery.identity(" 001abc "));assertNotEquals(CdbQuery.identity("0012"),CdbQuery.identity("12"));
   for(Object invalid:Arrays.asList(null,123," ","NIL","N/A","UNKNOWN","****123","REDACTED"))assertEquals("",CdbQuery.identity(invalid));
 }
 @Test void querySelectorsCannotChooseSqlTablesOrUnboundedPages(){
   assertThrows(ApiException.class,()->CdbQuery.type("individual; drop table shared.account"));assertThrows(ApiException.class,()->CdbQuery.limit(101));assertThrows(ApiException.class,()->CdbQuery.offset(-1));
   assertThrows(ApiException.class,()->CdbQuery.id("not-a-uuid"));assertEquals("%a\\%b\\_c%",CdbQuery.contains("a%b_c"));
   assertEquals("1123%",CdbQuery.startsWith("1123"));assertEquals("a\\%b\\_c%",CdbQuery.startsWith("a%b_c"));
 }
 @Test void ordinaryStaticFieldsComeOnlyFromGold(){
   var local=Json.map("account_id","native","id_number","001ID","full_name","Do not use local ordinary name");
   var dto=CdbMapper.person(local,Json.map("name","Gold name","email","gold@example.invalid"),"account_id","Account holder","PERSON");
   assertEquals("Gold name",dto.get("name"));assertEquals("gold@example.invalid",dto.get("email"));assertEquals("001ID",dto.get("idNumber"));
 }
 @Test void holderBadgesFollowActualValuesAndVerifyTheStoredId(){
   var raw=Json.map("account_id","native","id_number","001ID");
   var gold=Json.map("id_number"," 001id ","gender","", "pr_status", false,
       "residential_postal_code","001123","residential_country","Singapore","company_address","Synthetic office",
       "company_postal_code","001234","company_country","Singapore","company_state","Singapore","employer_name","Synthetic employer");
   var dto=CdbMapper.person(raw,gold,"account_id","Account holder","PERSON");
   var sources=Json.object(dto.get("sources"));
   for(String field:List.of("id_number","pr_status","address_postal_code","address_country","employer_name",
       "employer_address","employer_postal_code","employer_address_country","employer_state"))assertEquals("GOLD",sources.get(field),field);
   for(String empty:List.of("gender_code","address","address_state","telephone_country_code"))assertFalse(sources.containsKey(empty),empty);
   gold.put("id_number","01ID");raw.put("_gold_account_id_number","001ID");
   assertEquals("CDB",Json.object(CdbMapper.person(raw,gold,"account_id","Account holder","PERSON").get("sources")).get("id_number"));
   gold.put("id_number",null);
   assertEquals("GOLD",Json.object(CdbMapper.person(raw,gold,"account_id","Account holder","PERSON").get("sources")).get("id_number"));
 }
 @Test void localAddressAndIdentityProvenanceStaySeparateFromGold(){
   var raw=Json.map("authorisation_id","native","id_number","001ID","id_number_source","LEGACY",
       "_static",Json.map("employer_address_line_1","Local office","employer_address_source","MANUAL",
       "employer_postal_code",null,"address_postal_code","000888","address_source","LEGACY",
       "registered_address_line_1","Gold business address","registered_country","Singapore","registered_address_source","GOLD"));
   var dto=CdbMapper.person(raw,Json.map("id_number","001ID","company_address","Different office",
       "company_postal_code","111111","principal_business","Synthetic trade"),"authorisation_id","Authorised third party","ORGANISATION");
   var sources=Json.object(dto.get("sources"));
   assertEquals("LEGACY",sources.get("id_number"));assertEquals("LEGACY",sources.get("address_postal_code"));
   assertEquals("MANUAL",sources.get("employer_address"));assertEquals("Local office",dto.get("employerAddress"));
   assertEquals("MANUAL",sources.get("employer_postal_code"));assertNull(dto.get("employerPostalCode"));
   assertEquals("GOLD",sources.get("registered_country"));assertEquals("GOLD",sources.get("nature_of_business"));
   assertFalse(sources.containsKey("registered_postal_code"));assertFalse(sources.containsKey("expiryStatus"));
 }
 @Test void effectiveManualClearNeverFallsBackToGold(){
   var raw=Json.map("authorisation_id","native","id_number","001ID","_static",Json.map("full_name","Local fallback","full_name_source","LEGACY","email_address",null,"email_address_source","MANUAL","address_line_1",null,"address_source","MANUAL"));
   var dto=CdbMapper.person(raw,Json.map("name","Gold name","email","gold@example.invalid","residential_address","Gold address"),"authorisation_id","Authorised third party","PERSON");
   assertEquals("Local fallback",dto.get("name"));assertNull(dto.get("email"));assertTrue(Json.array(dto.get("address")).isEmpty());assertEquals("MANUAL",Json.object(dto.get("sources")).get("email_address"));
 }
 @Test void singaporeReportDaysAreInclusiveWithoutUtcDateDrift(){
   assertEquals("2026-11-12T16:00:00Z",CdbQuery.date("2026-11-13",false).toString());assertEquals("2026-11-13T16:00:00Z",CdbQuery.date("2026-11-13",true).toString());assertThrows(ApiException.class,()->CdbQuery.date("2026-02-30",false));
 }
}
