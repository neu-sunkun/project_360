package com.workbench.cdb;
import static org.junit.jupiter.api.Assertions.*;
import com.workbench.shared.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.mock.env.MockEnvironment;

@EnabledIfEnvironmentVariable(named="CDB_OPERATIONS_TEST",matches="true")
class CdbGoldPreviewTest {
 @Test void typedPrefixSuggestionsAndPreviewsUseAuthoritativeGoldFields(){
  String url=System.getenv("CDB_DATABASE_URL");assertTrue(url.matches(".*?/cdb_ops_test_[a-z0-9_]+$"));
  var env=new Env(new MockEnvironment().withProperty("CDB_DATABASE_URL",url).withProperty("CDB_ALLOW_DISPOSABLE_TEST_DATABASE","true"));var read=new ReadDatabase(env);
  try{
   var ops=new CdbOperations(read,null);
   for(var entry:Map.of("individual",Set.of(920001,920004,920006),"joint",Set.of(920002),"corporate",Set.of(920003)).entrySet()){
    var rows=Json.objects(ops.lookup("accounts","011",entry.getKey()));assertEquals(entry.getValue(),rows.stream().map(r->((Number)r.get("id")).intValue()).collect(java.util.stream.Collectors.toSet()));assertTrue(rows.stream().allMatch(r->Json.text(r.get("number")).startsWith("011")));
   }
   for(String type:List.of("third-party","estate-trustee","da-sub"))assertEquals(6,Json.array(ops.lookup("accounts","011",type)).size());
   assertEquals(6,Json.array(ops.lookup("accounts","011")).size());assertThrows(ApiException.class,()->ops.lookup("accounts","011","invalid"));
   var typed=Json.objects(ops.lookup("accounts","013","individual"));
   assertEquals(List.of("0130001"),typed.stream().map(row->row.get("number")).toList(),
       "Typed lookup uses customer category and excludes commission, collateral and unsupported categories");
   assertThrows(ApiException.class,()->ops.goldPreview(920001,"corporate"));assertThrows(ApiException.class,()->ops.goldPreview(920003,"individual"));
   var preview=Json.object(ops.goldPreview(920003,"corporate"));assertEquals(920003,((Number)preview.get("id")).intValue());assertEquals(1,Json.array(preview.get("members")).size());
   var details=Json.object(Json.objects(preview.get("members")).getFirst().get("details"));assertEquals("mailing",details.get("addressKind"));assertEquals("Synthetic company mailing address",details.get("address"));assertEquals("654321",details.get("postalCode"));
   var fields=Json.object(Json.object(preview.get("rootStatic")).get("account_profile"));assertTrue(fields.containsKey("registered_address_line_1"));assertNull(fields.get("incorporation_country_code"),"ID issuing country must not become incorporation country");assertFalse(fields.containsKey("date_of_birth"),"Preview exposes only fields in the editable section contract");
   assertEquals("Synthetic company mailing address",fields.get("registered_address_line_1"));assertEquals("654321",fields.get("registered_postal_code"));assertEquals("Synthetic mailing state",fields.get("registered_state"));assertEquals("SINGAPORE",fields.get("registered_country"));assertEquals("GOLD",fields.get("registered_address_source"));assertNull(fields.get("registered_address_line_2"));assertNull(fields.get("registered_address_type_code"));
   var person=Json.object(ops.customerPreview("corporate","corporate_person",920002));var values=Json.object(person.get("values"));assertEquals("Synthetic residential address",values.get("address_line_1"));assertEquals("GOLD",values.get("address_source"));assertEquals("synthetic-company@example.invalid",values.get("email_address"));assertEquals("2000-01-02",values.get("date_of_incorporation"));
  }finally{read.close();}
 }
}
