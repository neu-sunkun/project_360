package com.workbench.cdb;

import com.workbench.shared.*;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.*;

/** Read-only descriptions from immutable audit values; native IDs define every account group. */
final class CdbReportDetails {
  final ReadDatabase.Session session;final String type;
  final boolean retainAuditSnapshots;
  final Map<String,OperationModel.Entity> entities=new HashMap<>();
  final Map<String,String> references=new HashMap<>(),people=new HashMap<>();
  static final Map<String,String> PERSON_KEYS=Map.of("holder_id","holder","corporate_person_id","corporate_person","authorisation_id","authorisation","trustee_assignment_id","trustee_assignment","applicant_id","individual_applicant");
  static final Set<String> EXTRA=Set.of("account_number","id_number","full_name","record_status","account_type_code","da_kind_code","gold_customer_id");
  static final Set<String> TECHNICAL=Set.of("revision","created_at","updated_at","created_by","updated_by","source_created_at","source_updated_at","imported_at","migrated_at","gold_publication_marker","source_record_refs","reference_fingerprint");
  CdbReportDetails(ReadDatabase.Session session,String type){this(session,type,false);}
  CdbReportDetails(ReadDatabase.Session session,String type,boolean retainAuditSnapshots){this.session=session;this.type=type;this.retainAuditSnapshots=retainAuditSnapshots;for(var e:OperationModel.entities(type))entities.put(e.table(),e);}
  static String human(String value){var words=value.replace('_',' ').strip();return words.isEmpty()?words:Character.toUpperCase(words.charAt(0))+words.substring(1);}
  static String present(Object value){if(value==null||"".equals(value))return "Not recorded";if(value instanceof Boolean b)return b?"Yes":"No";if(value instanceof Map||value instanceof List)return Json.encode(value);return Json.text(value);}
  static String entityLabel(String table){return switch(table){case "authorisation"->"Authorised person";case "trustee_assignment"->"Trustee / administrator";case "holder"->"Joint holder";case "corporate_person"->"Corporate person";case "individual_applicant"->"DA applicant";case "account_profile","estate_profile","corporate_profile"->"Account details";case "account"->"Account";default->human(table);};}
  String reference(Map<String,Object> ref,Object value)throws Exception{
    if(value==null)return "Not recorded";String schema=Json.text(ref.get("schema")),table=Json.text(ref.get("table")),key=Json.text(ref.get("key"));
    if(!schema.equals("ref"))return present(value);String cache=table+":"+value;if(references.containsKey(cache))return references.get(cache);
    // Identifiers come only from the packaged operation model, never from request/audit values.
    var rows=session.rows("SELECT to_jsonb(t)::text FROM "+OperationModel.table(schema+"."+table)+" t WHERE "+OperationModel.q(key)+"::text=?",List.of(Json.text(value)));
    String label=present(value);if(!rows.isEmpty())for(String name:List.of("description","name","label","code")){String found=Json.text(rows.getFirst().get(name));if(!found.isBlank()){label=found;break;}}
    references.put(cache,label);return label;
  }
  String risk(Object value)throws Exception{return reference(Json.map("schema","ref","table","risk_type","key","risk_type_id"),value);}
  String identity(Map<String,Object> snapshot)throws Exception{
    String name=Json.text(snapshot.get("full_name")),id=Json.text(snapshot.get("id_number"));
    if(name.isBlank()&&snapshot.get("gold_customer_id")!=null){
      String cache="gold:"+snapshot.get("gold_customer_id");name=people.get(cache);
      if(name==null){var rows=session.rows("SELECT json_build_object('name',name)::text FROM gold.dim_customer WHERE customer_id=?",List.of(Integer.valueOf(Json.text(snapshot.get("gold_customer_id")))));name=rows.isEmpty()?"":Json.text(rows.getFirst().get("name"));if(!name.isBlank())name+=" (current GOLD)";people.put(cache,name);}
    }
    return !name.isBlank()?name+(id.isBlank()?"":" · "+id):!id.isBlank()?id:"Identity not recorded";
  }
  String subject(Map<String,Object> event,Map<String,Object> snapshot)throws Exception{
    for(var entry:PERSON_KEYS.entrySet())if(snapshot.get(entry.getKey())!=null){
      String schema=Json.text(event.get("type")),table=entry.getValue(),id=Json.text(snapshot.get(entry.getKey()));
      String cache=schema+":"+table+":"+id+":"+event.get("occurredAt");if(people.containsKey(cache))return people.get(cache);
      String accountKey=type.equals("da-sub")?"da_id":"account_id";Object account=event.get(type.equals("da-sub")?"daId":"accountId");
      var values=Arrays.asList(CdbQuery.id(Json.text(account)),schema,table,schema+"."+table,entry.getKey(),id,entry.getKey(),id,Timestamp.from(Instant.parse(Json.text(event.get("occurredAt")))));
      var rows=session.rows("SELECT coalesce(after_values,before_values)::text FROM audit.all_history WHERE "+accountKey+"=? AND domain_schema=? AND entity_table IN (?,?) AND (after_values->>?=? OR before_values->>?=?) AND occurred_at<=? ORDER BY occurred_at DESC,audit_id DESC LIMIT 1",values);
      String label=entityLabel(table)+": "+(rows.isEmpty()?"Identity not recorded":identity(rows.getFirst()));people.put(cache,label);return label;
    }
    return type.equals("da-sub")?"DA account":"Account";
  }
  Map<String,Object> change(Map<String,Object> event)throws Exception{
    var before=Json.object(event.get("before"));var after=Json.object(event.get("after"));var snapshot=after.isEmpty()?before:after;
    String schema=Json.text(event.get("type")),shortTable=Json.text(event.get("entityTable")).replaceFirst("^.*[.]",""),action=Json.text(event.get("action"));
    var entity=entities.get(schema+"."+shortTable);var fields=new LinkedHashMap<String,Map<String,Object>>();if(entity!=null)for(var f:entity.fields())fields.put(Json.text(f.get("name")),f);
    boolean risk=shortTable.contains("risk_assessment"),person=PERSON_KEYS.containsValue(shortTable);
    String verb=switch(action){case "CREATE"->"Added";case "DELETE"->"Removed";case "MIGRATION_BASELINE"->"Imported baseline";default->"Updated";};
    String title;
    if(risk){String area=shortTable.contains("tax")?"Tax risk":"AML/CFT risk";title=verb+" "+area+": "+risk(snapshot.get("risk_type_id"));if(action.equals("UPDATE")&&!Objects.equals(before.get("risk_type_id"),after.get("risk_type_id")))title="Replaced "+area+": "+risk(before.get("risk_type_id"))+" → "+risk(after.get("risk_type_id"));title+=" · "+subject(event,snapshot);}
    else title=verb+" "+entityLabel(shortTable)+(person?": "+identity(snapshot):"");
    var changed=Json.array(event.get("changedFields"));var names=new LinkedHashSet<String>();names.addAll(before.keySet());names.addAll(after.keySet());var values=new ArrayList<Map<String,Object>>();
    for(String name:names){
      if(!fields.containsKey(name)&&!EXTRA.contains(name)&&(TECHNICAL.contains(name)||name.endsWith("_id")||name.startsWith("legacy_")))continue;
      Object old=before.get(name),next=after.get(name);if(action.equals("UPDATE")&&(!changed.isEmpty()&&!changed.contains(name)||Objects.equals(old,next)))continue;
      if(!action.equals("UPDATE")&&old==null&&next==null)continue;
      var field=fields.getOrDefault(name,Map.of());var ref=Json.object(field.get("reference"));
      String label=Json.text(field.get("label"));if(label.isBlank())label=human(name);
      String oldText=ref.isEmpty()?present(old):reference(ref,old),newText=ref.isEmpty()?present(next):reference(ref,next);
      values.add(Json.map("label",label,"before",oldText,"after",newText));
    }
    var result=new LinkedHashMap<>(event);if(!retainAuditSnapshots){result.remove("before");result.remove("after");}result.put("title",title);result.put("fields",values);return result;
  }
  Map<String,Object> account(Map<String,Object> raw)throws Exception{
    var events=Json.objects(raw.get("events"));var changes=new ArrayList<Map<String,Object>>();var actors=new LinkedHashSet<String>();var operations=new LinkedHashSet<String>();var audits=new ArrayList<String>();
    for(var event:events){changes.add(change(event));actors.add(Json.text(event.get("actor")));operations.add(Json.text(event.get("operationId")));audits.add(Json.text(event.get("id")));}
    var first=events.getFirst();String number=events.stream().map(e->Json.text(e.get("accountNumber"))).filter(n->!n.isBlank()).findFirst().orElse("");
    return Json.map("id",raw.get("id"),"accountId",first.get("accountId"),"daId",first.get("daId"),"accountType",type,"accountNumber",number,"eventCount",events.size(),"operationCount",operations.size(),"firstOccurredAt",events.getLast().get("occurredAt"),"lastOccurredAt",first.get("occurredAt"),"actors",new ArrayList<>(actors),"changes",changes,"auditReferences",audits,"operationReferences",new ArrayList<>(operations));
  }
}
