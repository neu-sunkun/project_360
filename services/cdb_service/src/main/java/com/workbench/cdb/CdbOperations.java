package com.workbench.cdb;

import static com.workbench.cdb.CdbMapper.*;
import static com.workbench.cdb.OperationModel.*;
import com.workbench.security.User;
import com.workbench.shared.*;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.*;
import org.springframework.stereotype.Component;

/** CDB aggregate commands. Every identifier is fixed by OperationModel; every value is bound. */
@Component public class CdbOperations {
  final ReadDatabase reads;final WriteDatabase writes;
  public CdbOperations(ReadDatabase reads,WriteDatabase writes){this.reads=reads;this.writes=writes;}
  static Map<String,Object> one(ReadDatabase.Session s,String sql,List<?> args)throws Exception{var rows=s.rows(sql,args);return rows.isEmpty()?new LinkedHashMap<>():rows.getFirst();}
  static void keys(Map<String,Object> value,Set<String> allowed){for(String key:value.keySet())if(!allowed.contains(key))throw ApiException.bad("Unexpected request field: "+key);}
  static UUID uuid(Object value){return CdbQuery.id(str(value));}
  static Object canonical(Object value){if(value instanceof Map<?,?> m){var sorted=new TreeMap<String,Object>();m.forEach((k,v)->sorted.put(str(k),canonical(v)));return sorted;}if(value instanceof List<?> list)return list.stream().map(CdbOperations::canonical).toList();return value;}
  static String version(Object value){return Json.hash(canonical(value));}
  static String rootTable(String type){return type.equals("da-sub")?"da_sub.account":"shared.account";}
  static String rootKey(String type){return type.equals("da-sub")?"da_id":"account_id";}
  static Map<String,Object> root(ReadDatabase.Session s,String type,UUID id)throws Exception{
    CdbRepository.root(s,type,id);return one(s,"SELECT to_jsonb(t)::text FROM "+rootTable(type)+" t WHERE "+rootKey(type)+"=?",List.of(id));
  }
  static List<Map<String,Object>> rows(ReadDatabase.Session s,Entity e,UUID id)throws Exception{
    String where;
    if(Set.of("account_id","da_id","source_account_id").contains(e.parent()))where="t."+q(e.parent())+"=?";
    else where="t."+q(e.parent())+" IN (SELECT "+q(e.parent())+" FROM "+parentTable(e)+" WHERE account_id=?)";
    return s.rows("SELECT to_jsonb(t)::text FROM "+table(e.table())+" t WHERE "+where+" ORDER BY t."+q(e.primaryKey()),List.of(id));
  }
  static Map<String,List<Map<String,Object>>> snapshot(ReadDatabase.Session s,String type,UUID id)throws Exception{
    var result=new LinkedHashMap<String,List<Map<String,Object>>>();for(var e:entities(type))result.put(e.key(),rows(s,e,id));return result;
  }
  static Object publication(ReadDatabase.Session s)throws Exception{return one(s,"SELECT json_build_object('at',completed_at)::text FROM gold.source_publication WHERE source='gold'",List.of()).get("at");}
  static String revision(Map<String,Object> header,Map<String,List<Map<String,Object>>> data,Object publication){return version(Json.map("header",header,"rows",data,"goldPublication",publication));}
  public Object editor(String type,UUID id){CdbQuery.type(type);return reads.read(s->{
    var header=id==null?new LinkedHashMap<String,Object>():root(s,type,id);
    var data=id==null?new LinkedHashMap<String,List<Map<String,Object>>>():snapshot(s,type,id);
    var options=new LinkedHashMap<String,Object>();var contracts=new ArrayList<Map<String,Object>>();
    for(var e:entities(type)){
      var contract=e.contract();var fields=new ArrayList<Map<String,Object>>();
      for(var original:e.fields()){
        var f=new LinkedHashMap<>(original);var ref=Json.object(f.get("reference"));
        if("ref".equals(ref.get("schema"))){String key=f.get("name").equals("risk_type_id")?e.key()+":risk":str(ref.get("table"));f.put("lookupKey",key);if(!options.containsKey(key))options.put(key,referenceOptions(s,e,ref));}
        fields.add(f);
      }
      contract.put("fields",fields);var items=new ArrayList<Map<String,Object>>();
      for(var raw:data.getOrDefault(e.key(),List.of())){
        var values=new LinkedHashMap<String,Object>();for(var f:e.fields())values.put(str(f.get("name")),raw.get(str(f.get("name"))));
        var staticValues=effective(s,e,raw);var item=Json.map("id",raw.get(e.primaryKey()),"revision",raw.get("revision"),"idNumber",raw.get("id_number"),"goldCustomerId",raw.get("gold_customer_id"),"values",values,"effective",staticValues,"label",rowLabel(e,raw,staticValues),"sources",sources(raw));
        if(raw.get("risk_type_id")!=null){var recorded=one(s,"SELECT json_build_object('value',risk_type_id,'label',description,'active',is_active)::text FROM ref.risk_type WHERE risk_type_id=? AND is_active IS FALSE",List.of(uuid(raw.get("risk_type_id"))));if(!recorded.isEmpty())item.put("recordedReferences",Json.map("risk_type_id",recorded));}
        items.add(item);
      }
      contract.put("rows",items);contracts.add(contract);
    }
    return Json.map("type",type,"accountId",id,"accountNumber",header.get("account_number"),"daKind",header.get("da_kind_code"),"version",id==null?null:revision(header,data,publication(s)),"sections",contracts,"lookups",options,"operationalFeatures",writes.configured());
  });}
  static Map<String,Object> sources(Map<String,Object> raw){var result=new LinkedHashMap<String,Object>();raw.forEach((k,v)->{if(k.endsWith("_source"))result.put(k.substring(0,k.length()-7),v);});return result;}
  static String rowLabel(Entity e,Map<String,Object> raw,Map<String,Object> effective){Object name=pick(effective,"full_name");return str(name!=null?name:pick(raw,"full_name","id_number","email_address","former_name","remarks","account_number",e.primaryKey()));}
  static Map<String,Object> effective(ReadDatabase.Session s,Entity e,Map<String,Object> raw)throws Exception{
    if(!e.staticData())return Map.of();String view=switch(e.table()){
      case "corporate.account_profile"->"corporate.company_static";case "corporate.corporate_person"->"corporate.person_static";case "third_party.authorisation"->"third_party.person_static";case "estate_trustee.trustee_assignment"->"estate_trustee.person_static";case "da_sub.corporate_profile"->"da_sub.company_static";case "da_sub.individual_applicant"->"da_sub.individual_static";case "da_sub.corporate_person"->"da_sub.person_static";default->null;};
    if(view==null)return Map.of();return Json.object(one(s,"SELECT json_build_object('values',static_values)::text FROM "+view+" WHERE "+q(e.primaryKey())+"=?",List.of(uuid(raw.get(e.primaryKey())))).get("values"));
  }
  static List<Map<String,Object>> referenceOptions(ReadDatabase.Session s,Entity e,Map<String,Object> ref)throws Exception{
    String t=str(ref.get("table")),key=str(ref.get("key"));var args=new ArrayList<Object>();String condition="";
    if(t.equals("risk_type")){condition=" WHERE t.is_active IS TRUE AND EXISTS(SELECT 1 FROM ref.risk_type_scope z WHERE z.risk_type_id=t.risk_type_id AND z.domain_schema=? AND z.subject_kind=?) AND t.risk_area=?";args.add(e.table().split("\\.")[0]);args.add(subject(e));args.add(e.key().contains("tax_risk")?"TAX":"AML");}
    return s.rows("SELECT json_build_object('value',t."+q(key)+",'label',coalesce(to_jsonb(t)->>'description',to_jsonb(t)->>'country_name',to_jsonb(t)->>'name',to_jsonb(t)->>'country_code',t."+q(key)+"::text),'active',coalesce((to_jsonb(t)->>'is_active')::boolean,true))::text FROM ref."+q(t)+" t"+condition+" ORDER BY coalesce(to_jsonb(t)->>'display_order',''),t."+q(key)+" LIMIT 1000",args);
  }
  static final String GOLD_CATEGORY = goldCategorySql();

  private static String goldCategorySql() {
    try (var resource = CdbOperations.class.getResourceAsStream("/gold-account-category.sql")) {
      if (resource == null) throw new IllegalStateException("Missing GOLD category SQL");
      return new String(resource.readAllBytes(), StandardCharsets.UTF_8).strip();
    } catch (IOException error) {
      throw new IllegalStateException("Cannot read GOLD category SQL", error);
    }
  }

  static String accountCategory(String type){if(type==null||type.isBlank())return null;CdbQuery.type(type);return switch(type){case "individual"->"INDIVIDUAL";case "joint"->"JOINT";case "corporate"->"CORPORATION";default->null;};}
  public Object lookup(String kind,String query){return lookup(kind,query,null);}
  public Object lookup(String kind,String query,String type){String search=CdbQuery.search(query);if(search.length()<3)throw ApiException.bad("Enter at least three characters");String category=accountCategory(type),pattern=CdbQuery.startsWith(search);return reads.read(s->{
    return switch(kind){
      case "accounts"->{var args=new ArrayList<Object>(search.matches("[0-9]+")?List.of(pattern):List.of(pattern,pattern,pattern));if(category!=null)args.add(category);yield s.rows("SELECT json_build_object('id',account_id,'number',account_number,'name',account_name,'idNumber',id_number)::text FROM gold.dim_account a WHERE ("+(search.matches("[0-9]+")?"account_number ILIKE ?":"account_number ILIKE ? OR id_number ILIKE ? OR account_name ILIKE ?")+")"+(category==null?"":" AND "+GOLD_CATEGORY+"=?")+" ORDER BY account_number,account_id LIMIT 25",args);}
      case "customers"->s.rows("SELECT json_build_object('id',customer_id,'name',name,'idNumber',id_number)::text FROM gold.dim_customer WHERE id_number ILIKE ? OR name ILIKE ? ORDER BY name,customer_id LIMIT 25",List.of(pattern,pattern));
      case "dealers"->s.rows("SELECT json_build_object('id',dealer_id,'name',name,'idNumber',dealer_code)::text FROM gold.dim_dealer WHERE dealer_code ILIKE ? OR name ILIKE ? ORDER BY dealer_id LIMIT 25",List.of(pattern,pattern));
      case "cdb-accounts"->s.rows("SELECT json_build_object('id',account_id,'number',account_number,'idNumber',id_number)::text FROM shared.account WHERE "+(search.matches("[0-9]+")?"account_number ILIKE ?":"account_number ILIKE ? OR id_number ILIKE ?")+" ORDER BY account_number,account_id LIMIT 25",search.matches("[0-9]+")?List.of(pattern):List.of(pattern,pattern));
      default->throw ApiException.bad("Unknown lookup");
    };
  });}
  static Map<String,Object> goldAccount(ReadDatabase.Session s,int id)throws Exception{var a=one(s,"SELECT (to_jsonb(a) || jsonb_build_object('gold_category', "+GOLD_CATEGORY+"))::text FROM gold.dim_account a WHERE account_id=?",List.of(id));if(a.isEmpty())throw ApiException.bad("Select an existing GOLD account");return a;}
  static Map<String,Object> customer(ReadDatabase.Session s,int id)throws Exception{var p=one(s,"SELECT to_jsonb(c)::text FROM gold.dim_customer c WHERE customer_id=?",List.of(id));if(p.isEmpty()||CdbQuery.identity(p.get("id_number")).isEmpty())throw ApiException.bad("The selected GOLD person has no usable ID");return p;}
  static List<Integer> memberIds(Map<String,Object> account){var ids=new ArrayList<Integer>();for(String key:List.of("customer_id","joint_account_customer_id_linkage_1","joint_account_customer_id_linkage_2")){Object v=account.get(key);if(v instanceof Number n&&n.intValue()>0&&!ids.contains(n.intValue()))ids.add(n.intValue());}return ids;}
  public Object goldPreview(int id){return goldPreview(id,null);}
  public Object goldPreview(int id,String type){String category=accountCategory(type);return reads.read(s->{
    var a=goldAccount(s,id);if(category!=null&&!category.equals(a.get("gold_category")))throw ApiException.bad("The selected GOLD account does not match this CDB account type");
    var members=new ArrayList<Object>();for(int n:memberIds(a)){var c=customer(s,n);String addressKind="2".equals(str(c.get("customer_account_type")))?"mailing":"residential";
      Object contact=one(s,"SELECT json_build_object('value',shared.gold_static_value(?::jsonb,'contact_number'))::text",List.of(Json.encode(c))).get("value");
      members.add(Json.map("id",n,"name",c.get("name"),"idNumber",c.get("id_number"),"kind",c.get("customer_account_type"),"details",Json.map("dateOfBirth",c.get("date_of_birth"),"dateOfIncorporation",c.get("date_incorporated"),"nationality",c.get("nationality"),"email",c.get("email"),"contactNumber",contact,"addressKind",addressKind,"address",c.get(addressKind+"_address"),"postalCode",c.get(addressKind+"_postal_code"),"state",c.get(addressKind+"_state"),"country",c.get(addressKind+"_country"))));}
    var rootStatic=new LinkedHashMap<String,Object>();if(type!=null&&!type.isBlank()&&!type.equals("da-sub"))for(var e:entities(type))if(e.root()&&e.staticData())rootStatic.put(e.key(),previewStatic(s,e,a.get("customer_id"),"mailing"));
    return Json.map("id",id,"number",a.get("account_number"),"name",a.get("account_name"),"idNumber",a.get("id_number"),"members",members,"rootStatic",rootStatic);
  });}
  static Map<String,Object> previewStatic(ReadDatabase.Session s,Entity e,Object customerId,String addressKind)throws Exception{
    var prototype=new LinkedHashMap<String,Object>();for(var f:e.fields())if(f.get("staticGroup")!=null){prototype.put(str(f.get("name")),null);prototype.put(str(f.get("staticGroup"))+"_source",null);}
    var effective=one(s,"SELECT shared.effective_static(?::jsonb,(SELECT to_jsonb(c) FROM gold.dim_customer c WHERE customer_id=?),?)::text",Arrays.asList(Json.encode(prototype),customerId,addressKind));
    var allowed=new LinkedHashMap<String,Object>();prototype.keySet().forEach(key->allowed.put(key,effective.get(key)));return allowed;
  }
  public Object customerPreview(String type,String section,int id){var e=entity(type,section);if(!e.person())throw ApiException.bad("Select a person section");return reads.read(s->{var p=customer(s,id);var prototype=new LinkedHashMap<String,Object>();for(var f:e.fields())if(f.get("staticGroup")!=null){prototype.put(str(f.get("name")),null);prototype.put(str(f.get("staticGroup"))+"_source",null);}var current=one(s,"SELECT shared.effective_static(?::jsonb,to_jsonb(c),?)::text FROM gold.dim_customer c WHERE customer_id=?",List.of(Json.encode(prototype),type.equals("da-sub")?"mailing":"residential",id));return Json.map("id",id,"idNumber",p.get("id_number"),"name",p.get("name"),"values",current);});}
  static Object value(Map<String,Object> f,Object raw){
    if(raw==null||raw instanceof String t&&t.isBlank())return null;String name=str(f.get("label")),type=str(f.get("type"));Object result;
    try{result=switch(type){case "bool"->{if(!(raw instanceof Boolean))throw new IllegalArgumentException();yield raw;}case "date"->{String d=str(raw);var day=LocalDate.parse(d);if(day.getYear()<1||day.getYear()>9999||!day.toString().equals(d))throw new IllegalArgumentException();yield d;}case "uuid"->uuid(raw).toString();case "int4"->{int n=new BigDecimal(str(raw)).intValueExact();yield n;}case "numeric"->{var n=new BigDecimal(str(raw));if(n.precision()>30||n.scale()>10)throw new IllegalArgumentException();yield n;}case "text"->{if(!(raw instanceof String)||str(raw).length()>20000)throw new IllegalArgumentException();yield str(raw);}default->throw new IllegalArgumentException();};}
    catch(Exception invalid){throw ApiException.bad("Invalid value for "+name);}
    if(!Json.array(f.get("choices")).isEmpty()&&!Json.array(f.get("choices")).contains(result))throw ApiException.bad("Select a valid "+name.toLowerCase());return result;
  }
  static Map<String,Object> insert(WriteDatabase.Session s,Entity e,Map<String,Object> values)throws Exception{return insert(s,e.table(),values);}
  static Map<String,Object> insert(WriteDatabase.Session s,String target,Map<String,Object> values)throws Exception{
    var columns=values.keySet().stream().map(OperationModel::q).toList();String names=String.join(",",columns);
    return one(s,"INSERT INTO "+table(target)+" ("+names+") SELECT "+names+" FROM jsonb_populate_record(NULL::"+table(target)+",?::jsonb) x RETURNING to_jsonb("+q(target.split("\\.")[1])+")::text",List.of(Json.encode(values)));
  }
  static void update(WriteDatabase.Session s,Entity e,UUID id,Map<String,Object> values)throws Exception{
    if(values.isEmpty())return;String sets=String.join(",",values.keySet().stream().map(k->q(k)+"=x."+q(k)).toList());
    int n=s.execute("UPDATE "+table(e.table())+" t SET "+sets+" FROM jsonb_populate_record(NULL::"+table(e.table())+",?::jsonb) x WHERE t."+q(e.primaryKey())+"=?",List.of(Json.encode(values),id));if(n!=1)throw new ApiException(409,"CDB_CONFLICT","The linked record changed. Reload before saving.");
  }
  static String receipt(User actor,String type,UUID id,String hash){return "CDB_V1|"+type+"|"+id+"|"+hash+"|"+version(List.of(actor.provider(),str(actor.claims().get("tid")),actor.oid()));}
  public Object commandStatus(UUID commandId,User actor){return writes.transaction(s->{s.lock("cdb-command:"+commandId);var op=one(s,"SELECT to_jsonb(o)::text FROM audit.operation o WHERE operation_id=? AND actor_subject=? AND actor_provider=? AND operation_kind='BUSINESS'",List.of(commandId,actor.ownerKey(),actor.provider()));String correlation=str(op.get("request_correlation_id"));if(!correlation.startsWith("CDB_V1|"))return Json.map("committed",false);var parts=correlation.split("\\|");if(parts.length!=5||!parts[4].equals(version(List.of(actor.provider(),str(actor.claims().get("tid")),actor.oid()))))throw new ApiException(403,"This command belongs to another user");return Json.map("committed",true,"type",parts[1],"accountId",parts[2],"operationId",commandId);});}
  public Object save(String type,UUID existingId,Map<String,Object> body,User actor){
    CdbQuery.type(type);keys(body,Set.of("commandId","auditNote","version","profile","goldAccountId","daKind","numberParts","changes"));
    UUID commandId=uuid(body.get("commandId"));String note=str(body.get("auditNote")).strip();if(note.length()<3||note.length()>2000)throw ApiException.bad("Enter an audit note between 3 and 2000 characters");
    if(body.get("profile")!=null&&!(body.get("profile") instanceof Map<?,?>))throw ApiException.bad("Invalid account details");
    if(Json.encode(body).length()>1_000_000||Json.array(body.get("changes")).size()>250)throw ApiException.bad("The change set is too large");
    if(!(body.get("changes") instanceof List<?>))throw ApiException.bad("Provide the changes to save");
    UUID proposedId=existingId==null?UUID.nameUUIDFromBytes((actor.ownerKey()+":"+str(actor.claims().get("tid"))+":"+commandId).getBytes(java.nio.charset.StandardCharsets.UTF_8)):existingId;
    String hash=version(body);
    return writes.transaction(s->{
      s.lock("cdb-command:"+commandId);var prior=one(s,"SELECT to_jsonb(o)::text FROM audit.operation o WHERE operation_id=?",List.of(commandId));
      if(!prior.isEmpty()){String[] parts=str(prior.get("request_correlation_id")).split("\\|");UUID target=parts.length==5?uuid(parts[2]):proposedId;if(!receipt(actor,type,target,hash).equals(prior.get("request_correlation_id"))||!actor.ownerKey().equals(prior.get("actor_subject"))||!actor.provider().equals(prior.get("actor_provider"))||existingId!=null&&!existingId.equals(target))throw new ApiException(409,"CDB_COMMAND_REUSED","This save identifier was already used for a different request");return Json.map("type",type,"accountId",target,"operationId",commandId,"replayed",true);}
      UUID targetId=proposedId;
      if(existingId==null&&!type.equals("da-sub")){int goldId=positiveId(body.get("goldAccountId"));s.lock("cdb-gold-account:"+goldId);var registry=one(s,"SELECT json_build_object('id',account_id)::text FROM shared.account WHERE gold_account_id=?",List.of(goldId));if(!registry.isEmpty())targetId=uuid(registry.get("id"));}
      UUID id=targetId;String expected=receipt(actor,type,id,hash);
      if(s.scalar("SELECT count(*) FROM app_meta.schema_migration WHERE version='012'",List.of())!=1)throw new ApiException(503,"CDB operational guards are not installed");
      Map<String,Object> header;Map<String,List<Map<String,Object>>> data;
      if(existingId!=null){s.lock("cdb-account:"+id);header=root(s,type,id);data=snapshot(s,type,id);if(!revision(header,data,publication(s)).equals(body.get("version")))throw new ApiException(409,"CDB_CONFLICT","This record changed after you opened it. Your changes were not saved. Reload and review.");if(!Json.object(body.get("profile")).isEmpty()||body.containsKey("goldAccountId")||body.containsKey("daKind")||body.containsKey("numberParts"))throw ApiException.bad("Account identity and GOLD links cannot be replaced by an ordinary edit");}
      else {header=new LinkedHashMap<>();data=new LinkedHashMap<>();}
      s.context("cdb.operation_id",commandId.toString());
      s.execute("INSERT INTO audit.operation(operation_id,request_correlation_id,operation_kind,actor_subject,actor_provider,actor_display_name,database_principal,reason) VALUES(?,?,'BUSINESS',?,?,?,session_user,?)",List.of(commandId,expected,actor.ownerKey(),actor.provider(),actor.actionName(),note));
      if(existingId==null){header=createRoot(s,type,id,body);if(!id.equals(uuid(header.get(rootKey(type)))))throw new IllegalStateException("Unexpected account identity");data=snapshot(s,type,id);}
      var changes=Json.objects(body.get("changes"));if(existingId!=null&&changes.isEmpty())throw ApiException.bad("There are no changes to save");
      var ordered=new ArrayList<>(changes);ordered.sort(Comparator.comparingInt(c->Boolean.FALSE.equals(Json.object(c.get("values")).get("is_primary"))?-1:0));
      boolean changed=existingId==null;for(var change:ordered)changed=apply(s,type,id,header,data,change)||changed;
      if(!changed)throw ApiException.bad("There are no changes to save");
      if(type.equals("third-party")&&s.scalar("SELECT count(*) FROM third_party.authorisation WHERE account_id=?",List.of(id))==0)throw ApiException.bad("Add at least one authorised person");
      if(type.equals("joint")&&s.scalar("SELECT count(*) FROM joint.holder WHERE account_id=?",List.of(id))<2)throw ApiException.bad("A joint account requires at least two verified GOLD holders");
      if(type.equals("da-sub")){String branch="CORPORATE".equals(header.get("da_kind_code"))?"corporate_profile":"individual_applicant";if(s.scalar("SELECT count(*) FROM da_sub."+branch+" WHERE da_id=?",List.of(id))==0)throw ApiException.bad("Add the DA company or at least one individual applicant");}
      referenceSnapshot(s,type,id,commandId);
      return Json.map("type",type,"accountId",id,"operationId",commandId,"replayed",false);
    });
  }
  Map<String,Object> createRoot(WriteDatabase.Session s,String type,UUID requestedId,Map<String,Object> body)throws Exception{
    Map<String,Object> header;
    if(type.equals("da-sub")){
      String kind=str(body.get("daKind"));if(!Set.of("INDIVIDUAL","CORPORATE").contains(kind))throw ApiException.bad("Select the DA account kind");var parts=Json.array(body.get("numberParts"));if(parts.size()!=3)throw ApiException.bad("Provide all three DA number components");var cleaned=new ArrayList<String>();for(Object part:parts){String text=str(part).strip();if(!text.matches("[A-Za-z0-9][A-Za-z0-9 /._-]{0,39}"))throw ApiException.bad("Provide valid DA number components, retaining leading zeros");cleaned.add(text);}
      var values=Json.map("da_id",requestedId,"account_number",String.join("-",cleaned),"da_kind_code",kind,"number_part_1",cleaned.get(0),"number_part_2",cleaned.get(1),"number_part_3",cleaned.get(2));
      values.put("record_status","ACTIVE");values.putAll(ordinaryFields(entity(type,"account"),Json.object(body.get("profile"))));header=insert(s,"da_sub.account",values);
    }else{
      int goldId=positiveId(body.get("goldAccountId"));s.lock("cdb-gold-account:"+goldId);var account=goldAccount(s,goldId);var ids=memberIds(account);var person=ids.isEmpty()?Map.<String,Object>of():customer(s,ids.getFirst());Object number=account.get("account_number"),identity=!CdbQuery.identity(person.get("id_number")).isEmpty()?person.get("id_number"):account.get("id_number");
      if(str(number).isBlank()||CdbQuery.identity(identity).isEmpty())throw ApiException.bad("GOLD must provide an account number and usable ID");
      String goldCategory = str(account.get("gold_category"));
      String requestedCategory = accountCategory(type);
      if (requestedCategory != null && !requestedCategory.equals(goldCategory))
        throw ApiException.bad("The selected GOLD account does not match this CDB account type");
      String subjectType=str(person.get("customer_account_type"));
      if(!Set.of("1","2").contains(subjectType))throw ApiException.bad("The GOLD subject type is not supported for CDB creation. Resolve its classification in GOLD first");
      if(type.equals("corporate")&&!subjectType.equals("2")||Set.of("individual","estate-trustee").contains(type)&&!subjectType.equals("1"))throw ApiException.bad("The selected GOLD subject type does not match this CDB account type");
      if(type.equals("individual")&&ids.size()>1)throw ApiException.bad("This GOLD account has multiple legal holders. Create it as a joint account");
      String accountType=switch(type){case "individual"->"INDIVIDUAL";case "joint"->"JOINT";case "corporate"->"CORPORATE";case "estate-trustee"->"ESTATE";default->goldCategory.equals("CORPORATION")?"CORPORATE":goldCategory;};
      if(type.equals("joint")&&ids.size()<2)throw ApiException.bad("The selected GOLD account has fewer than two linked holders");
      header=one(s,"SELECT to_jsonb(t)::text FROM shared.account t WHERE gold_account_id=? FOR UPDATE",List.of(goldId));
      if (header.isEmpty()) {
        if (accountType.isEmpty()) throw ApiException.bad("The selected GOLD account has no supported customer category");
        header=insert(s,"shared.account",Json.map("account_id",requestedId,"gold_account_id",goldId,"account_number",number,"id_number",identity,"account_type_code",accountType));
      }
      else if(!number.equals(header.get("account_number"))||!identity.equals(header.get("id_number"))||!type.equals("third-party")&&!accountType.equals(header.get("account_type_code")))throw new ApiException(409,"Existing CDB account identity/type differs from the selected GOLD account. Resolve it before creating another profile.");
      UUID id=uuid(header.get("account_id"));
      if(!type.equals("third-party")){
        String key=type.equals("estate-trustee")?"estate_profile":"account_profile";var e=entity(type,key);if(s.scalar("SELECT count(*) FROM "+e.table()+" WHERE account_id=?",List.of(id))!=0)throw new ApiException(409,"This GOLD account already has a CDB profile");
        var fields=Json.map("account_id",id,"account_number",number);if(e.identity())fields.put("id_number",identity);fields.putAll(ordinaryFields(e,Json.object(body.get("profile"))));insert(s,e,fields);
        if(type.equals("joint")){var holder=entity(type,"holder");for(int i=0;i<ids.size();i++){var p=customer(s,ids.get(i));insert(s,holder,Json.map("holder_id",UUID.randomUUID(),"account_id",id,"account_number",number,"gold_customer_id",ids.get(i),"id_number",p.get("id_number"),"holder_sequence",i+1));}}
      }else if(!Json.object(body.get("profile")).isEmpty())throw ApiException.bad("Third-party declarations belong to the authorised person");
    }
    return header;
  }
  static int positiveId(Object raw){try{int id=new BigDecimal(str(raw)).intValueExact();if(id<1)throw new IllegalArgumentException();return id;}catch(Exception bad){throw ApiException.bad("Select a valid GOLD reference");}}
  static Map<String,Object> ordinaryFields(Entity e,Map<String,Object> input){var result=new LinkedHashMap<String,Object>();for(var entry:input.entrySet()){var f=e.field(entry.getKey());if(f.get("staticGroup")!=null)throw ApiException.bad("Use an explicit static-data override");result.put(entry.getKey(),value(f,entry.getValue()));}return result;}
  boolean apply(WriteDatabase.Session s,String type,UUID id,Map<String,Object> header,Map<String,List<Map<String,Object>>> data,Map<String,Object> change)throws Exception{
    keys(change,Set.of("entity","id","action","values","overrides","useGold","idNumber","goldCustomerId"));String action=str(change.get("action"));if(!Set.of("add","update","remove").contains(action))throw ApiException.bad("Unknown edit action");Entity e=entity(type,str(change.get("entity")));UUID rowId=e.root()?id:uuid(change.get("id"));boolean add=action.equals("add");
    if(e.root()&&change.get("id")!=null&&!id.equals(uuid(change.get("id"))))throw ApiException.bad("The profile belongs to another account");
    for(String map:List.of("values","overrides"))if(change.get(map)!=null&&!(change.get(map) instanceof Map<?,?>))throw ApiException.bad("Invalid field changes");
    if(change.get("useGold")!=null&&!(change.get("useGold") instanceof List<?>))throw ApiException.bad("Invalid static-data action");
    if(type.equals("da-sub")){boolean corporate="CORPORATE".equals(header.get("da_kind_code"));if(corporate&&(e.key().startsWith("individual_"))||!corporate&&!Set.of("account","individual_applicant","individual_risk_assessment","individual_tax_risk_assessment").contains(e.key()))throw ApiException.bad("This section does not belong to the DA account kind");}
    if(e.root()&&add)throw ApiException.bad("The account profile already exists");if(e.table().equals("da_sub.corporate_profile"))rowId=id;
    UUID key=rowId;var old=data.getOrDefault(e.key(),List.of()).stream().filter(row->key.toString().equals(str(row.get(e.primaryKey())))).findFirst().orElse(null);
    if(!add&&old==null)throw ApiException.bad("The selected linked record does not belong to this account");if(add&&old!=null)throw new ApiException(409,"This linked record already exists");
    if(action.equals("remove")){if(!e.deletable())throw ApiException.bad("People and account profiles cannot be removed by an edit");s.execute("DELETE FROM "+table(e.table())+" WHERE "+q(e.primaryKey())+"=?",List.of(rowId));data.get(e.key()).remove(old);return true;}
    if(!add&&(change.containsKey("idNumber")||change.containsKey("goldCustomerId")))throw ApiException.bad("An existing person's identity and GOLD link cannot be replaced");
    var values=ordinaryFields(e,Json.object(change.get("values")));if(values.containsKey("holder_sequence")&&!add)throw ApiException.bad("Existing holder order is part of the account linkage");
    if(!add)for(String parent:List.of(e.parent(),"holder_id","corporate_person_id","authorisation_id","trustee_assignment_id","applicant_id","source_corporate_person_id"))if(values.containsKey(parent)&&!Objects.equals(values.get(parent),old.get(parent)))throw ApiException.bad("Existing account/person links cannot be moved by an ordinary edit. Add a new assignment instead");
    var manual=Json.object(change.get("overrides"));var reset=Json.array(change.get("useGold"));var manualGroups=new LinkedHashSet<String>();var goldGroups=new LinkedHashSet<String>();
    for(var field:manual.entrySet()){var f=e.field(field.getKey());if(f.get("staticGroup")==null)throw ApiException.bad("This static field is not an approved CDB fallback");manualGroups.add(str(f.get("staticGroup")));values.put(field.getKey(),value(f,field.getValue()));}
    for(Object group:reset){String g=str(group);if(e.fields().stream().noneMatch(f->g.equals(f.get("staticGroup"))))throw ApiException.bad("Unknown static-data group");if(manualGroups.contains(g))throw ApiException.bad("A field cannot use GOLD and a manual override together");goldGroups.add(g);for(var f:e.fields())if(g.equals(f.get("staticGroup")))values.put(str(f.get("name")),null);}
    if(add){values.put(e.primaryKey(),rowId);if(Set.of("account_id","da_id","source_account_id").contains(e.parent()))values.put(e.parent(),id);if(e.person())newPerson(s,type,e,id,header,change,values);if(e.required().contains("da_kind_code"))values.put("da_kind_code",header.get("da_kind_code"));if(e.required().contains("account_number"))values.put("account_number",header.get("account_number"));}
    if(!add&&manual.isEmpty()&&reset.isEmpty())values.entrySet().removeIf(entry->Objects.equals(old.get(entry.getKey()),entry.getValue()));
    if(values.isEmpty())return false;
    String sourceValue=e.key().equals("email_address")?"email_address":e.key().contains("former_name")?"former_name":"country_code";
    if(e.manualSource()&&(add||values.containsKey(sourceValue)&&!Objects.equals(values.get(sourceValue),old.get(sourceValue)))){values.put("source","MANUAL");if(e.sourcePublication())values.put("gold_publication_at",null);}
    if(add&&e.key().equals("shareholding")&&values.get("owner_corporate_person_id")!=null)values.put("source_corporate_person_id",values.get("owner_corporate_person_id"));
    if(!add)for(String group:manualGroups)if(Set.of("address","employer_address","registered_address").contains(group)){var current=effective(s,e,old);for(var f:e.fields())if(group.equals(f.get("staticGroup"))&&!values.containsKey(str(f.get("name"))))values.put(str(f.get("name")),current.get(str(f.get("name"))));}
    if(values.containsKey("id_expiry_date")&&!goldGroups.contains("id_expiry_date"))values.put("id_expiry_status_code",values.get("id_expiry_date")==null?"NOT_AVAILABLE":"DATE_PROVIDED");
    validateReferences(s,e,id,data,values,old);
    if(add&&e.required().contains("record_status"))values.put("record_status","ACTIVE");
    if(add)for(Object required:e.required())if(values.get(str(required))==null)throw ApiException.bad("Provide "+str(required).replace('_',' '));
    s.context("cdb.static_intent",Json.map("table",e.table(),"key",Json.map(e.primaryKey(),rowId),"manual",new ArrayList<>(manualGroups),"gold",new ArrayList<>(goldGroups)));
    if(add){var added=insert(s,e,values);data.computeIfAbsent(e.key(),k->new ArrayList<>()).add(added);}else{update(s,e,rowId,values);old.putAll(values);}
    s.context("cdb.static_intent","{}");
    return true;
  }
  static void newPerson(WriteDatabase.Session s,String type,Entity e,UUID accountId,Map<String,Object> header,Map<String,Object> change,Map<String,Object> values)throws Exception{
    Object requested=change.get("goldCustomerId");Map<String,Object> gold=Map.of();
    if(requested!=null)gold=customer(s,positiveId(requested));
    else{
      String identity=CdbQuery.identity(change.get("idNumber"));if(identity.isEmpty())throw ApiException.bad("Provide the person's ID number");
      if(!s.rows("SELECT json_build_object('id',customer_id)::text FROM gold.dim_customer WHERE upper(btrim(id_number))=? LIMIT 1",List.of(identity)).isEmpty())throw ApiException.bad("A GOLD person matches this ID. Select the GOLD result before entering overrides");
      if(e.table().equals("joint.holder"))throw ApiException.bad("Joint holders must be linked to GOLD");values.put("id_number",str(change.get("idNumber")).strip());
      if(str(values.get("full_name")).isBlank())throw ApiException.bad("Provide a full name for a person or company absent from GOLD");
    }
    if(!gold.isEmpty()){
      values.put("gold_customer_id",gold.get("customer_id"));values.put("id_number",gold.get("id_number"));
      if(e.table().equals("joint.holder")){var account=goldAccount(s,((Number)header.get("gold_account_id")).intValue());var members=memberIds(account);int sequence=members.indexOf(((Number)gold.get("customer_id")).intValue())+1;if(sequence<1)throw ApiException.bad("This person is not a GOLD member of the selected joint account");values.put("holder_sequence",sequence);}
    }
    if(e.staticGroups().contains("id_number"))values.put("id_number_source",gold.isEmpty()?"MANUAL":"GOLD");
  }
  static void validateReferences(WriteDatabase.Session s,Entity e,UUID accountId,Map<String,List<Map<String,Object>>> data,Map<String,Object> values,Map<String,Object> old)throws Exception{
    for(var f:e.fields()){
      String name=str(f.get("name"));Object v=values.get(name);if(v==null||old!=null&&Objects.equals(v,old.get(name)))continue;var ref=Json.object(f.get("reference"));if(ref.isEmpty())continue;
      if(ref.containsKey("gold")){String kind=str(ref.get("gold"));String target=kind.equals("dealers")?"dim_dealer":kind.equals("accounts")?"dim_account":"dim_customer",key=kind.equals("dealers")?"dealer_id":kind.equals("accounts")?"account_id":"customer_id";if(s.scalar("SELECT count(*) FROM gold."+target+" WHERE "+key+"=?",List.of(positiveId(v)))!=1)throw ApiException.bad("Select a valid GOLD reference");continue;}
      String schema=str(ref.get("schema")),target=str(ref.get("table")),key=str(ref.get("key"));
      if(schema.equals("ref")){var allowed=referenceOptions(s,e,ref);if(allowed.stream().noneMatch(r->str(r.get("value")).equals(str(v))&&Boolean.TRUE.equals(r.get("active"))))throw ApiException.bad("Select an active, correctly scoped "+str(f.get("label")));}
      else if(schema.equals("shared")&&target.equals("account")){if(s.scalar("SELECT count(*) FROM shared.account WHERE account_id=?",List.of(uuid(v)))!=1)throw ApiException.bad("Select an existing CDB account");}
      else {
        boolean own=data.getOrDefault(target,List.of()).stream().anyMatch(row->str(row.get(key)).equals(str(v)));
        if(!own&&schema.equals("joint")&&target.equals("holder"))own=s.scalar("SELECT count(*) FROM joint.holder WHERE holder_id=? AND account_id=?",List.of(uuid(v),accountId))==1;
        if(!own&&name.equals("owned_corporate_account_id"))own=accountId.toString().equals(str(v));
        if(!own)throw ApiException.bad("The selected linked person/reference must belong to this account");
      }
    }
  }
  static void referenceSnapshot(WriteDatabase.Session s,String type,UUID id,UUID operation)throws Exception{
    var refs=new ArrayList<Map<String,Object>>();if(!type.equals("da-sub")){var h=one(s,"SELECT json_build_object('gold',gold_account_id)::text FROM shared.account WHERE account_id=?",List.of(id));refs.add(goldAccount(s,((Number)h.get("gold")).intValue()));}
    for(var e:entities(type))if(e.person())for(var row:rows(s,e,id))if(row.get("gold_customer_id") instanceof Number n)refs.add(customer(s,n.intValue()));
    var ids=new ArrayList<Object>();for(var ref:refs)ids.add(Json.map("goldAccountId",ref.get("account_id"),"goldCustomerId",ref.get("customer_id")));
    s.execute("INSERT INTO audit.reference_snapshot(reference_snapshot_id,operation_id,account_id,da_id,gold_publication_marker,source_record_refs,consulted_fields,reference_fingerprint) VALUES(?,?,?, ?, (SELECT completed_at FROM gold.source_publication WHERE source='gold'),?::jsonb,ARRAY['account_number','id_number','customer_id','GOLD-first static fields'],?)",Arrays.asList(UUID.randomUUID(),operation,type.equals("da-sub")?null:id,type.equals("da-sub")?id:null,Json.encode(ids),version(refs)));
  }
}
