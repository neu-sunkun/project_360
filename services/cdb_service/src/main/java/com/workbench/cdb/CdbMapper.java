package com.workbench.cdb;

import com.workbench.shared.Json;
import java.util.*;

/** Explicit display contract. Static values use existing provenance-aware views, including manual clears. */
public final class CdbMapper {
  public static String str(Object value){return value==null?"":String.valueOf(value);}
  public static Object pick(Map<String,Object> map,String... keys){for(String key:keys){Object value=map.get(key);if(value!=null&&!str(value).isBlank())return value;}return null;}
  static Object field(Map<String,Object> effective,String key,Map<String,Object> gold,String... goldKeys){return effective.containsKey(key)?effective.get(key):pick(gold,goldKeys);}
  private static Object source(Map<String,Object> effective,String field,String group){
    return effective.containsKey(field)?effective.get(group+"_source"):"GOLD";
  }
  private static void tag(Map<String,Object> sources,String key,Object value,Object source){
    boolean present=value instanceof Collection<?> values?!values.isEmpty():value!=null&&!str(value).isBlank();
    if(source!=null&&(present||"MANUAL".equals(source)))sources.put(key,source);
  }
  private static String identitySource(Map<String,Object> raw,Map<String,Object> gold){
    String recorded=str(raw.get("id_number_source"));
    if(List.of("MANUAL","LEGACY").contains(recorded))return recorded;
    String saved=CdbQuery.identity(raw.get("id_number"));
    String verified=CdbQuery.identity(gold.get("id_number"));
    if(verified.isEmpty())verified=CdbQuery.identity(raw.get("_gold_account_id_number"));
    return !saved.isEmpty()&&saved.equals(verified)?"GOLD":"CDB";
  }
  public static Map<String,Object> declarations(Map<String,Object> raw){return Json.map("exDelinquent",raw.get("is_ex_delinquent"),"exBankrupt",raw.get("is_ex_bankrupt"),"delinquent",raw.get("is_delinquent"),"bankrupt",raw.get("is_bankrupt"));}
  public static Map<String,Object> person(Map<String,Object> raw,Map<String,Object> gold,String key,String role,String kind){
    var effective=Json.object(raw.get("_static"));boolean organisation="ORGANISATION".equals(kind);
    var result=Json.map("id",str(raw.get(key)),"name",field(effective,"full_name",gold,"name"),"idNumber",raw.get("id_number"),"role",role,"kind",kind,"goldLinked",!gold.isEmpty(),
      "birthDate",field(effective,"date_of_birth",gold,"date_of_birth"),"gender",field(effective,"gender_code",gold,"gender"),"nationality",field(effective,"nationality",gold,"nationality"),
      "birthCountry",field(effective,"country_of_birth_code",gold,"country_of_birth"),"residenceCountry",field(effective,"country_of_residence_code",gold,"residence_country"),
      "telephoneCountry",field(effective,"telephone_country_code",gold,"telephone_country_code"),"telephone",field(effective,"contact_number",gold,"mobile_phone","home_phone","office_phone"),
      "email",field(effective,"email_address",gold,"email"),"idExpiry",field(effective,"id_expiry_date",gold,"id_expiry_date"),"expiryStatus",raw.get("id_expiry_status_code"),
      "prStatus",field(effective,"pr_status",gold,"pr_status"),"occupation",field(effective,"occupation",gold,"occupation"),"employer",field(effective,"employer_name",gold,"employer_name"),
      "incorporationDate",field(effective,"date_of_incorporation",gold,"date_incorporated"),"incorporationCountry",field(effective,"incorporation_country_code",gold,"incorporation_country"),
      "declarations",declarations(raw),"remarks",raw.get("remarks"),"appointments",List.of(),"fundSources",List.of(),"formerNames",List.of(),"emailAddresses",List.of(),"amlRisks",new ArrayList<>(),"taxRisks",new ArrayList<>());
    var sources=new LinkedHashMap<String,Object>();
    for(String[] field:new String[][]{{"name","full_name"},{"telephone","contact_number"},
        {"birthDate","date_of_birth"},{"email","email_address"},{"nationality","nationality"},
        {"gender","gender_code"},{"birthCountry","country_of_birth_code"},{"residenceCountry","country_of_residence_code"},
        {"telephoneCountry","telephone_country_code"},{"idExpiry","id_expiry_date"},{"prStatus","pr_status"},
        {"occupation","occupation"},{"employer","employer_name"},{"incorporationDate","date_of_incorporation"},
        {"incorporationCountry","incorporation_country_code"}}){
      tag(sources,field[1],result.get(field[0]),source(effective,field[1],field[1]));
    }
    tag(sources,"id_number",result.get("idNumber"),identitySource(raw,gold));
    String addressKind=role.startsWith("DA ")?"mailing":"residential";
    var lines=new ArrayList<Object>();
    if(effective.containsKey("address_line_1")){for(int i=1;i<=4;i++){Object value=effective.get("address_line_"+i);if(value!=null&&!str(value).isBlank())lines.add(value);}}
    else if(pick(gold,addressKind+"_address")!=null)lines.add(gold.get(addressKind+"_address"));
    result.put("address",lines);result.put("postalCode",effective.containsKey("address_postal_code")?effective.get("address_postal_code"):gold.get(addressKind+"_postal_code"));
    result.put("addressCountry",effective.containsKey("address_country")?effective.get("address_country"):gold.get(addressKind+"_country"));result.put("addressType",effective.get("address_type_code"));
    tag(sources,"address",lines,source(effective,"address_line_1","address"));
    var employerLines=new ArrayList<String>();for(int i=1;i<=4;i++){Object value=effective.get("employer_address_line_"+i);if(value!=null&&!str(value).isBlank())employerLines.add(str(value));}
    if(!effective.containsKey("employer_address_line_1")&&gold.get("company_address")!=null)employerLines.add(str(gold.get("company_address")));
    result.put("employerAddress",String.join(" · ",employerLines));result.put("employerCountry",effective.containsKey("employer_address_country")?effective.get("employer_address_country"):gold.get("company_country"));
    result.put("registeredAddress",List.of());if(organisation){var registered=new ArrayList<Object>();for(int i=1;i<=4;i++){Object value=effective.get("registered_address_line_"+i);if(value!=null&&!str(value).isBlank())registered.add(value);}result.put("registeredAddress",registered);result.put("registeredCountry",effective.get("registered_country"));tag(sources,"registered_address",registered,effective.get("registered_address_source"));}
    result.put("addressState",effective.containsKey("address_state")?effective.get("address_state"):gold.get(addressKind+"_state"));
    result.put("employerPostalCode",effective.containsKey("employer_postal_code")?effective.get("employer_postal_code"):gold.get("company_postal_code"));result.put("employerState",effective.containsKey("employer_state")?effective.get("employer_state"):gold.get("company_state"));
    result.put("registeredPostalCode",effective.get("registered_postal_code"));result.put("registeredState",effective.get("registered_state"));result.put("natureOfBusiness",pick(gold,"nature_of_business","principal_business"));
    for(String[] field:new String[][]{{"postalCode","address_postal_code","address"},
        {"addressCountry","address_country","address"},{"addressState","address_state","address"},
        {"employerAddress","employer_address","employer_address","employer_address_line_1"},
        {"employerCountry","employer_address_country","employer_address"},
        {"employerPostalCode","employer_postal_code","employer_address"},{"employerState","employer_state","employer_address"}}){
      tag(sources,field[1],result.get(field[0]),source(effective,field.length==4?field[3]:field[1],field[2]));
    }
    if(organisation){
      Object registeredSource=effective.get("registered_address_source");
      tag(sources,"registered_country",result.get("registeredCountry"),registeredSource);
      tag(sources,"registered_postal_code",result.get("registeredPostalCode"),registeredSource);
      tag(sources,"registered_state",result.get("registeredState"),registeredSource);
      tag(sources,"nature_of_business",result.get("natureOfBusiness"),"GOLD");
    }
    result.put("sources",sources);result.put("source",gold.isEmpty()?"UNAVAILABLE":sources.values().stream().anyMatch(value->!"GOLD".equals(value))?"MIXED":"GOLD");
    return result;
  }
}
