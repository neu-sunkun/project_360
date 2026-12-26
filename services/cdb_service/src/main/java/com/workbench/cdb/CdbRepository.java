package com.workbench.cdb;

import com.workbench.shared.*;
import java.util.*;
import org.springframework.stereotype.Component;
import static com.workbench.cdb.CdbMapper.*;

@Component
public class CdbRepository {
  final ReadDatabase db;
  public CdbRepository(ReadDatabase db){this.db=db;}
  static String markers(int size){return String.join(",",Collections.nCopies(size,"?"));}
  static Map<String,Map<String,Object>> gold(ReadDatabase.Session s,String table,String column,Collection<?> ids)throws Exception{
    var result=new LinkedHashMap<String,Map<String,Object>>();var values=ids.stream().filter(Objects::nonNull).map(value->Integer.valueOf(str(value))).distinct().toList();
    if(!values.isEmpty())for(var row:s.rows("SELECT to_jsonb(g)::text FROM gold."+table+" g WHERE "+column+" IN ("+markers(values.size())+")",values))result.put(str(row.get(column)),row);
    return result;
  }
  static List<Map<String,Object>> headers(ReadDatabase.Session s,List<Map<String,Object>> rows)throws Exception{
    var accounts=gold(s,"dim_account","account_id",rows.stream().map(row->row.get("gold_account_id")).toList());var result=new ArrayList<Map<String,Object>>();var counts=new HashMap<String,Object>();
    for(String type:List.of("corporate","third-party","estate-trustee","da-sub")){var selected=rows.stream().filter(row->type.equals(row.get("type"))).map(row->UUID.fromString(str(row.get("id")))).toList();if(selected.isEmpty())continue;
      String table=switch(type){case "corporate"->"corporate.corporate_person";case "third-party"->"third_party.authorisation";case "estate-trustee"->"estate_trustee.trustee_assignment";default->"da_sub.corporate_person";},parent=type.equals("da-sub")?"da_id":"account_id";
      for(var count:s.rows("SELECT json_build_object('id',"+parent+",'count',count(*))::text FROM "+table+" WHERE "+parent+" IN ("+markers(selected.size())+") GROUP BY "+parent,selected))counts.put(type+":"+count.get("id"),count.get("count"));
    }
    for(var row:rows){String type=str(row.get("type"));var profile=Json.object(row.get("profile"));var account=accounts.getOrDefault(str(row.get("gold_account_id")),Map.of());Object name=account.get("account_name");
      if(type.equals("da-sub")){var owners=peopleRows(s,type,UUID.fromString(str(row.get("id"))),true);if(!owners.isEmpty())name=Json.object(owners.getFirst().get("_static")).get("full_name");}
      result.add(Json.map("id",row.get("id"),"type",type,"number",row.get("account_number"),"name",name,"idNumbers",row.get("id_numbers"),"peopleCount",Json.array(row.get("id_numbers")).size()+((Number)counts.getOrDefault(type+":"+row.get("id"),0)).intValue(),"status",row.get("record_status"),"amlHigh",profile.get("is_high_aml_risk"),"taxHigh",profile.get("is_high_tax_aml_risk"),"updatedAt",profile.get("updated_at"),"updatedBy",profile.get("updated_by"),"goldAccount",account,"daKind",profile.get("da_kind_code")));
    }return result;
  }
  public Object accounts(String type,String query,String aml,String tax,String status,int limit,int offset){
    return accounts(type,query,aml,tax,status,limit,offset,"",false);
  }
  public Object accounts(String type,String query,String aml,String tax,String status,int limit,int offset,
      String riskTags,boolean includeRiskTags){
    CdbQuery.type(type);CdbQuery.limit(limit);CdbQuery.offset(offset);String search=CdbQuery.search(query);
    var requested=CdbRiskTags.requestedIds(riskTags);
    return db.read(s->{
      var catalogue=includeRiskTags||!requested.isEmpty()?CdbRiskTags.catalogue(s,type):List.<CdbRiskTags.Tag>of();
      var selection=CdbRiskTags.select(requested,catalogue);
      var values=new ArrayList<Object>();var where=new StringBuilder(" WHERE true");
      if(!search.isBlank()){String pattern=CdbQuery.contains(search);where.append(" AND (account_number ILIKE ? OR EXISTS(SELECT 1 FROM unnest(id_numbers) i WHERE i ILIKE ?) OR search_name ILIKE ? OR gold_account_id IN(SELECT account_id FROM gold.dim_account WHERE account_name ILIKE ?))");for(int i=0;i<4;i++)values.add(pattern);}
      CdbQuery.classification(aml,"is_high_aml_risk",where,values);CdbQuery.classification(tax,"is_high_tax_aml_risk",where,values);
      if(!status.equals("all")){if(!List.of("ACTIVE","ARCHIVED").contains(status))throw ApiException.bad("Unknown record status");where.append(" AND record_status=?");values.add(status);}
      CdbRiskTags.restrict(type,selection,where,values);
      String cte="WITH root AS ("+CdbQuery.root(type)+") ";long total=s.scalar(cte+"SELECT count(*) FROM root r"+where,values);
      var page=new ArrayList<Object>(values);page.add(limit);page.add(offset);
      var rows=s.rows(cte+"SELECT (to_jsonb(r)||jsonb_build_object('type','"+type+"'))::text FROM root r"+where
          +" ORDER BY last_updated_at DESC NULLS LAST,account_number NULLS LAST,id LIMIT ? OFFSET ?",page);
      var items=headers(s,rows);
      var matches=requested.isEmpty()?Map.<String,List<Map<String,Object>>>of():CdbRiskTags.matches(s,type,selection,
          rows.stream().map(row->CdbQuery.id(str(row.get("id")))).toList());
      for(int i=0;i<items.size();i++){
        var item=items.get(i);
        item.remove("goldAccount");
        if(!requested.isEmpty())item.put("riskTagMatches",matches.getOrDefault(str(item.get("id")),List.of()));
        if(item.get("updatedAt")==null){
          var row=rows.get(i);
          item.put("updatedAt",row.get("last_updated_at"));
          item.put("updatedBy",Json.object(row.get("profile")).get("created_by"));
        }
      }
      var response=Json.map("items",items,"total",total,"limit",limit,"offset",offset);
      if(includeRiskTags)response.put("riskTags",catalogue.stream().map(CdbRiskTags.Tag::option).toList());
      return response;
    });
  }
  static Map<String,Object> root(ReadDatabase.Session s,String type,UUID id)throws Exception{
    var rows=s.rows("SELECT (to_jsonb(r)||jsonb_build_object('type','"+type+"'))::text FROM ("+CdbQuery.root(type)+") r WHERE id=?",List.of(id));
    if(rows.isEmpty())throw new ApiException(404,"CDB account not found");return rows.getFirst();
  }
  static List<Map<String,Object>> peopleRows(ReadDatabase.Session s,String type,UUID id,boolean owners)throws Exception{
    String table,key,view=null,parent="account_id",order="";
    if(owners&&type.equals("joint")){table="joint.holder";key="holder_id";order="holder_sequence,";}
    else if(owners&&type.equals("da-sub")){
      var applicants=s.rows("SELECT (to_jsonb(p)||jsonb_build_object('_static',v.static_values,'_key','applicant_id','_role','DA applicant '||p.applicant_sequence,'_scope','DA_APPLICANT'))::text FROM da_sub.individual_applicant p LEFT JOIN da_sub.individual_static v USING(applicant_id) WHERE p.da_id=? ORDER BY applicant_sequence,applicant_id",List.of(id));
      if(!applicants.isEmpty())return applicants;
      return s.rows("SELECT (to_jsonb(p)||jsonb_build_object('_static',v.static_values,'_key','da_id','_role','DA corporate applicant','_scope','DA_COMPANY'))::text FROM da_sub.corporate_profile p LEFT JOIN da_sub.company_static v USING(da_id) WHERE p.da_id=?",List.of(id));
    }else if(!owners&&type.equals("corporate")){table="corporate.corporate_person";key="corporate_person_id";view="corporate.person_static";}
    else if(!owners&&type.equals("third-party")){table="third_party.authorisation";key="authorisation_id";view="third_party.person_static";}
    else if(!owners&&type.equals("estate-trustee")){table="estate_trustee.trustee_assignment";key="trustee_assignment_id";view="estate_trustee.person_static";}
    else if(!owners&&type.equals("da-sub")){table="da_sub.corporate_person";key="corporate_person_id";view="da_sub.person_static";parent="da_id";}
    else return new ArrayList<>();
    return s.rows("SELECT (to_jsonb(p)||jsonb_build_object('_key','"+key+"')"+(view==null?"":"||jsonb_build_object('_static',v.static_values)")+")::text FROM "+table+" p "+(view==null?"":"LEFT JOIN "+view+" v USING("+key+") ")+"WHERE p."+parent+"=? ORDER BY "+order+"p."+key,List.of(id));
  }
  public Object detail(String type,UUID id){CdbQuery.type(type);return db.read(s->detail(s,type,id));}
  Map<String,Object> detail(ReadDatabase.Session s,String type,UUID id)throws Exception{
    var row=root(s,type,id);var result=headers(s,List.of(row)).getFirst();var profile=Json.object(row.get("profile"));var account=Json.object(result.remove("goldAccount"));
    var ownerRows=peopleRows(s,type,id,true);var peopleRows=peopleRows(s,type,id,false);
    if(ownerRows.isEmpty()&&!type.equals("da-sub")){var owner=type.equals("third-party")?new LinkedHashMap<String,Object>():new LinkedHashMap<>(profile);owner.put("account_id",id.toString());owner.put("_key","account_id");owner.put("id_number",type.equals("third-party")?Json.array(row.get("id_numbers")).stream().findFirst().orElse(null):profile.get("id_number"));owner.put("gold_customer_id",account.get("customer_id"));
      if(!type.equals("joint"))owner.put("_gold_account_id_number",account.get("id_number"));
      if(type.equals("corporate")){var view=s.rows("SELECT to_jsonb(v)::text FROM corporate.company_static v WHERE account_id=?",List.of(id));if(!view.isEmpty())owner.put("_static",view.getFirst().get("static_values"));}ownerRows.add(owner);
    }
    var goldClientId=account.get("customer_id");
    var ids=new ArrayList<Object>();ids.add(goldClientId);ownerRows.forEach(p->ids.add(p.get("gold_customer_id")));peopleRows.forEach(p->ids.add(p.get("gold_customer_id")));
    var customers=gold(s,"dim_customer","customer_id",ids);var owners=new ArrayList<Map<String,Object>>();var people=new ArrayList<Map<String,Object>>();
    result.put("goldClientId",goldClientId!=null&&customers.containsKey(str(goldClientId))?goldClientId:null);
    for(var raw:ownerRows){String role=type.equals("joint")?"Holder "+str(raw.get("holder_sequence")):type.equals("corporate")?"Corporate applicant":type.equals("estate-trustee")?"Estate account subject":type.equals("da-sub")?str(raw.get("_role")):"Account holder";
      String kind=type.equals("corporate")||(type.equals("da-sub")&&str(raw.get("_scope")).equals("DA_COMPANY"))?"ORGANISATION":"PERSON";
      var person=person(raw,customers.getOrDefault(str(raw.get("gold_customer_id")),Map.of()),str(raw.get("_key")),role,kind);person.put("scope",type.equals("joint")?"HOLDER":type.equals("da-sub")?raw.get("_scope"):"ACCOUNT");owners.add(person);
    }
    for(var raw:peopleRows){String role=switch(type){case "corporate","da-sub"->"Corporate person";case "third-party"->"Authorised third party";default->"Trustee / administrator";};
      var person=person(raw,customers.getOrDefault(str(raw.get("gold_customer_id")),Map.of()),str(raw.get("_key")),role,"ORGANISATION".equals(raw.get("subject_kind_code"))?"ORGANISATION":"PERSON");
      person.put("scope",type.equals("da-sub")?"DA_PERSON":type.equals("corporate")?"CORPORATE_PERSON":type.equals("third-party")?"AUTHORISATION":"TRUSTEE");
      person.put("authorisationStatus",raw.get("authorisation_status"));person.put("pershingReference",raw.get("pershing_account_number"));person.put("powerOfAttorney",raw.get("is_power_of_attorney"));people.add(person);
    }
    result.put("owners",owners);result.put("people",people);result.put("declarations",declarations(profile));result.put("remarks",profile.get("remarks"));
    if(profile.containsKey("is_young_investor"))result.put("youngInvestor",profile.get("is_young_investor"));
    if(List.of("joint","corporate","third-party","estate-trustee").contains(type)){
      String schema=CdbQuery.SCHEMAS.get(type),personTable=type.equals("joint")?"holder":type.equals("corporate")?"corporate_person":type.equals("third-party")?"authorisation":"trustee_assignment",personId=type.equals("joint")?"holder_id":type.equals("corporate")?"corporate_person_id":type.equals("third-party")?"authorisation_id":"trustee_assignment_id";
      var access=s.rows("SELECT (to_jsonb(g)||jsonb_build_object('label',t.description))::text FROM "+schema+".access_grant g JOIN "+schema+"."+personTable+" p USING("+personId+") JOIN ref.access_type t USING(access_type_id) WHERE p.account_id=?",List.of(id));
      var subjects=new ArrayList<Map<String,Object>>(owners);subjects.addAll(people);for(var person:subjects)person.put("access",access.stream().filter(g->str(g.get(personId)).equals(str(person.get("id")))).toList());
    }
    result.put("dealerCode",account.get("dealer_code"));result.put("openedDate",account.get("date_account_open"));result.put("suspensionDate",account.get("date_suspended"));result.put("lastTradeDate",account.get("last_trade_date"));result.put("goldStatus",account.get("account_status"));
    result.put("specialIndicators",Arrays.asList(account.get("special_indicator_1"),account.get("special_indicator_2")));result.put("mailingAddress",account.get("correspondence_address"));result.put("mailingCountry",account.get("correspondence_country"));result.put("mailingPostalCode",account.get("correspondence_postal_code"));result.put("poaExpiryDate",profile.get("poa_expiry_date"));
    if(type.equals("third-party")){result.put("declarations",declarations(Map.of()));result.put("remarks",null);}
    if(account.get("dealer_code")!=null){var dealers=s.rows("SELECT to_jsonb(d)::text FROM gold.dim_dealer d WHERE dealer_code=? ORDER BY dealer_id LIMIT 2",List.of(account.get("dealer_code")));if(dealers.size()==1){result.put("dealerName",dealers.getFirst().get("name"));result.put("edInCharge",dealers.getFirst().get("ed_name"));}}
    var riskSubjects=new ArrayList<Map<String,Object>>();
    if(type.equals("joint"))riskSubjects.add(Json.map("id",id.toString(),"name",result.get("name"),"role","Joint account assessment","scope","ACCOUNT","amlRisks",new ArrayList<>(),"taxRisks",new ArrayList<>()));
    if(!List.of("third-party","estate-trustee").contains(type))riskSubjects.addAll(owners);riskSubjects.addAll(people);
    for(var risk:risks(s,type,id))for(var subject:riskSubjects)if(str(subject.get("id")).equals(str(risk.get("subjectId")))&&str(subject.get("scope")).equals(str(risk.get("subjectKind"))))Json.array(subject.get(risk.get("area").equals("TAX")?"taxRisks":"amlRisks")).add(risk);
    result.put("riskSubjects",riskSubjects);enrich(s,type,id,result,people);
    if(type.equals("da-sub"))result.put("numberParts",Arrays.asList(profile.get("number_part_1"),profile.get("number_part_2"),profile.get("number_part_3")));
    return result;
  }
  static List<Map<String,Object>> risks(ReadDatabase.Session s,String type,UUID id)throws Exception{
    var result=new ArrayList<Map<String,Object>>();
    for(var scope:CdbRiskTags.scopes(type))for(String area:List.of("AML","TAX")){
      result.addAll(s.rows("SELECT json_build_object('id',a.risk_assignment_id,'riskTypeId',a.risk_type_id,'subjectId',a."
          +scope.subjectKey()+",'subjectKind','"+scope.kind()+"','area','"+area
          +"','code',coalesce(t.risk_code,t.item_code),'label',t.description,'remarks',a.remarks,'sourceCatalogue',t.source_catalogue,"
          +"'legacyRiskTypeId',t.legacy_risk_type_id)::text FROM "+scope.table(area)
          +" a JOIN ref.risk_type t USING(risk_type_id) WHERE a."+scope.parentKey()+"=? ORDER BY t.display_order,a.risk_assignment_id",List.of(id)));
    }
    return result;
  }
  static void enrich(ReadDatabase.Session s,String type,UUID id,Map<String,Object> account,List<Map<String,Object>> people)throws Exception{
    account.put("businessCountries",List.of());account.put("vulnerableBusinesses",List.of());account.put("formerNames",List.of());account.put("shareholdings",List.of());account.put("relationships",List.of());account.put("linkedAccounts",List.of());
    if(type.equals("corporate")||type.equals("da-sub")){
      String schema=type.equals("corporate")?"corporate":"da_sub",parent=type.equals("corporate")?"account_id":"da_id";
      account.put("businessCountries",s.rows("SELECT to_jsonb(b)::text FROM "+schema+".business_country b WHERE "+parent+"=?",List.of(id)));
      account.put("vulnerableBusinesses",s.rows("SELECT (to_jsonb(b)||jsonb_build_object('label',t.description))::text FROM "+schema+".vulnerable_business b JOIN ref.vulnerable_business_type t USING(vulnerable_business_type_id) WHERE b."+parent+"=?",List.of(id)));
      var appointments=s.rows("SELECT (to_jsonb(a)||jsonb_build_object('label',t.description))::text FROM "+schema+".appointment a JOIN "+schema+".corporate_person p USING(corporate_person_id) JOIN ref.appointment_type t USING(appointment_type_id) WHERE p."+parent+"=?",List.of(id));
      for(var person:people)person.put("appointments",appointments.stream().filter(a->str(a.get("corporate_person_id")).equals(str(person.get("id")))).toList());
      if(type.equals("corporate")){
        account.put("formerNames",s.rows("SELECT to_jsonb(n)::text FROM corporate.account_former_name n WHERE account_id=? ORDER BY name_sequence,former_name_id",List.of(id)));
        var shares=s.rows("SELECT (to_jsonb(h)||jsonb_build_object('label',t.description,'ownerName',p.static_values->>'full_name'))::text FROM corporate.shareholding h LEFT JOIN ref.shareholding_type t USING(shareholding_type_id) LEFT JOIN corporate.person_static p ON p.corporate_person_id=h.owner_corporate_person_id WHERE source_account_id=? OR owned_corporate_account_id=? ORDER BY shareholding_id",List.of(id,id));
        var shareCustomers=new ArrayList<Object>();for(var share:shares){shareCustomers.add(share.get("owner_gold_customer_id"));shareCustomers.add(share.get("owned_gold_customer_id"));}var shareGold=gold(s,"dim_customer","customer_id",shareCustomers);
        for(var share:shares){if(share.get("ownerName")==null&&share.get("owner_corporate_person_id")==null)share.put("ownerName",shareGold.getOrDefault(str(share.get("owner_gold_customer_id")),Map.of()).get("name"));share.put("ownedName",id.toString().equals(str(share.get("owned_corporate_account_id")))?account.get("name"):shareGold.getOrDefault(str(share.get("owned_gold_customer_id")),Map.of()).get("name"));}account.put("shareholdings",shares);
        var funds=s.rows("SELECT (to_jsonb(f)||jsonb_build_object('label',t.description))::text FROM corporate.fund_source f JOIN corporate.corporate_person p USING(corporate_person_id) JOIN ref.fund_source_type t USING(fund_source_type_id) WHERE p.account_id=?",List.of(id));
        var names=s.rows("SELECT to_jsonb(n)::text FROM corporate.person_former_name n JOIN corporate.corporate_person p USING(corporate_person_id) WHERE p.account_id=? ORDER BY name_sequence",List.of(id));
        for(var person:people){person.put("fundSources",funds.stream().filter(f->str(f.get("corporate_person_id")).equals(str(person.get("id")))).toList());person.put("formerNames",names.stream().filter(n->str(n.get("corporate_person_id")).equals(str(person.get("id")))).toList());}
      }
    }
    if(type.equals("third-party")||type.equals("estate-trustee")){
      String schema=CdbQuery.SCHEMAS.get(type),key=type.equals("third-party")?"authorisation_id":"trustee_assignment_id",table=type.equals("third-party")?"authorisation":"trustee_assignment",lookup=type.equals("third-party")?"third_party_type":"trustee_type",lookupId=lookup+"_id";
      var types=s.rows("SELECT (to_jsonb(t)||jsonb_build_object('label',r.description))::text FROM "+schema+".type_assignment t JOIN "+schema+"."+table+" p USING("+key+") JOIN ref."+lookup+" r USING("+lookupId+") WHERE p.account_id=?",List.of(id));
      var emails=s.rows("SELECT to_jsonb(e)::text FROM "+schema+".email_address e WHERE e.account_id=? ORDER BY is_primary DESC,email_id",List.of(id));
      for(var person:people){person.put("appointments",types.stream().filter(t->str(t.get(key)).equals(str(person.get("id")))).toList());person.put("emailAddresses",emails.stream().filter(e->str(e.get(key)).equals(str(person.get("id")))).toList());}
      if(type.equals("third-party")){
        var relationships=s.rows("SELECT (to_jsonb(r)||jsonb_build_object('label',t.description,'holderGoldId',h.gold_customer_id))::text FROM third_party.relationship r LEFT JOIN ref.relationship_type t USING(relationship_type_id) LEFT JOIN joint.holder h ON h.holder_id=r.related_holder_id WHERE r.account_id=? ORDER BY relationship_id",List.of(id));
        var relatedCustomers=new ArrayList<Object>();for(var relation:relationships){relatedCustomers.add(relation.get("related_gold_customer_id"));relatedCustomers.add(relation.get("holderGoldId"));}var relatedGold=gold(s,"dim_customer","customer_id",relatedCustomers);
        var dealers=gold(s,"dim_dealer","dealer_id",relationships.stream().map(r->r.get("related_gold_dealer_id")).toList());
        for(var relation:relationships){relation.put("relatedName",relatedGold.getOrDefault(str(pick(relation,"related_gold_customer_id","holderGoldId")),Map.of()).get("name"));relation.put("relatedDealerName",dealers.getOrDefault(str(relation.get("related_gold_dealer_id")),Map.of()).get("name"));}account.put("relationships",relationships);
        account.put("linkedAccounts",s.rows("SELECT (to_jsonb(l)||jsonb_build_object('accountNumber',coalesce(a.account_number,g.account_number)))::text FROM third_party.linked_account l JOIN third_party.authorisation p USING(authorisation_id) LEFT JOIN shared.account a ON a.account_id=l.linked_account_id_ref LEFT JOIN gold.dim_account g ON g.account_id=l.linked_gold_account_id WHERE p.account_id=? ORDER BY linked_account_id",List.of(id)));
      }
    }
  }
  public Object related(String type,UUID id,UUID ownerId,int limit,int offset){CdbQuery.type(type);CdbQuery.limit(limit);CdbQuery.offset(offset);return db.read(s->{
    var detail=detail(s,type,id);var owner=Json.objects(detail.get("owners")).stream().filter(p->ownerId.toString().equals(str(p.get("id")))).findFirst().orElseThrow(()->ApiException.bad("Select an account holder or applicant"));String identity=CdbQuery.identity(owner.get("idNumber"));
    if(identity.isEmpty())return Json.map("items",List.of(),"total",0,"limit",limit,"offset",offset);
    var branches=new ArrayList<String>();for(String branch:List.of("individual","joint","corporate","estate-trustee","third-party","da-sub"))branches.add("SELECT r.*,'"+branch+"'::text type,'"+(branch.equals("da-sub")?"DA":"SHARED")+"'::text family FROM ("+CdbQuery.root(branch)+") r");
    String cte="WITH roots AS ("+String.join(" UNION ALL ",branches)+"), root AS (SELECT DISTINCT ON(family,id) * FROM roots WHERE NOT(id=? AND family=?) AND EXISTS(SELECT 1 FROM unnest(id_numbers) n WHERE upper(btrim(n))=?) ORDER BY family,id,type) ";var values=new ArrayList<Object>(List.of(id,type.equals("da-sub")?"DA":"SHARED",identity));
    long total=s.scalar(cte+"SELECT count(*) FROM root",values);values.add(limit);values.add(offset);
    var rows=s.rows(cte+"SELECT to_jsonb(r)::text FROM root r ORDER BY account_number NULLS LAST,id LIMIT ? OFFSET ?",values);var items=headers(s,rows);items.forEach(item->{item.remove("goldAccount");item.put("matchedIdNumber",owner.get("idNumber"));});return Json.map("items",items,"total",total,"limit",limit,"offset",offset);
  });}
}
