package com.workbench.cdb;

import com.workbench.shared.*;
import java.sql.Timestamp;
import java.util.*;
import org.springframework.stereotype.Component;

@Component
public class CdbHistory {
  final ReadDatabase db;
  public CdbHistory(ReadDatabase db){this.db=db;}
  static final String PERSON="(regexp_replace(a.entity_table,'^.*[.]','') IN ('holder','corporate_person','authorisation','trustee_assignment','individual_applicant') OR jsonb_exists_any(coalesce(a.after_values,a.before_values,'{}'::jsonb),ARRAY['holder_id','corporate_person_id','authorisation_id','trustee_assignment_id','applicant_id','owner_corporate_person_id']))";
  public Object read(String type,UUID accountId,String event,String subject,String from,String to,int limit,int offset,boolean report){
    return read(type,accountId,event,subject,from,to,limit,offset,report,null);
  }
  public Object read(String type,UUID accountId,String event,String subject,String from,String to,int limit,int offset,boolean report,String cutoff){
    CdbQuery.type(type);CdbQuery.limit(limit);CdbQuery.offset(offset);
    return db.read(s->{
      Map<String,Object> spec=null;
      if(report){
        String at=cutoff==null||cutoff.isBlank()?Json.text(s.rows("SELECT json_build_object('at',transaction_timestamp())::text",List.of()).getFirst().get("at")):cutoff;
        spec=CdbReport.spec(Json.map("type",type,"accountId",accountId==null?null:accountId.toString(),"event",event,"subject",subject,"from",from,"to",to,"cutoff",at));
      }
      var filter=selection(type,accountId,event,subject,from,to,report,spec==null?null:Json.text(spec.get("cutoff")));
      if(report)return CdbReport.preview(s,spec,limit,offset);
      var values=filter.values();String where=filter.where();
      long total=s.scalar("SELECT count(*) FROM audit.all_history a LEFT JOIN audit.operation o USING(operation_id)"+where,values);
      var page=new ArrayList<Object>(values);page.add(limit);page.add(offset);
      var items=s.rows(projection()+where+" ORDER BY a.occurred_at DESC,a.audit_id DESC LIMIT ? OFFSET ?",page);
      var result=Json.map("items",items,"total",total,"limit",limit,"offset",offset,"timeZone","Asia/Singapore");
      if(spec!=null)result.put("parameters",spec);
      return result;
    });
  }
  record Selection(String where,List<Object> values){}
  private static boolean lifecycleReport(String event){
    return List.of("created","amended","archived").contains(event);
  }
  private static String thirdPartyMembership(boolean after){
    String earlier="h.occurred_at<l.occurred_at AND h.operation_id<>l.operation_id";
    String time=after?"(("+earlier+") OR h.operation_id=l.operation_id)":earlier;
    return "NOT EXISTS(SELECT 1 FROM (SELECT DISTINCT ON (h.entity_id) h.action"
        +" FROM audit.all_history h WHERE h.domain_schema='third_party' AND h.account_id=l.account_id AND h.entity_table='authorisation'"
        +" AND h.action IN ('CREATE','MIGRATION_BASELINE','DELETE') AND "+time
        +" ORDER BY h.entity_id,h.occurred_at DESC,(h.action='DELETE') DESC,h.audit_id DESC) prior"
        +" WHERE prior.action<>'DELETE')";
  }
  private static String rootChange(String type,boolean creation){
    String schema=CdbQuery.SCHEMAS.get(type);
    String root=switch(type){case "da-sub"->"account";case "estate-trustee"->"estate_profile";case "third-party"->"authorisation";default->"account_profile";};
    String key=type.equals("da-sub")?"da_id":"account_id";
    String action=creation?"l.action='CREATE'":"l.action='DELETE'";
    if(type.equals("da-sub")&&!creation)action="("+action+" OR "+archivedRoot()+")";
    if(type.equals("third-party"))action+=" AND "+thirdPartyMembership(!creation);
    String accountRoot="EXISTS(SELECT 1 FROM audit.all_history l WHERE l.domain_schema='"+schema+"' AND l.operation_id=a.operation_id"
        +" AND l."+key+"=a."+key+" AND l.entity_table='"+root+"' AND "+action+")";
    if(creation||type.equals("da-sub"))return accountRoot;
    String registryRemoval="EXISTS(SELECT 1 FROM audit.all_history l WHERE l.domain_schema='shared' AND l.operation_id=a.operation_id"
        +" AND l.account_id=a.account_id AND l.entity_table='account' AND (l.action='DELETE' OR "+archivedRoot()+"))";
    return "("+accountRoot+" OR "+registryRemoval+")";
  }
  private static String archivedRoot(){
    return "(l.action='UPDATE' AND l.before_values->>'record_status' IS DISTINCT FROM 'ARCHIVED'"
        +" AND l.after_values->>'record_status'='ARCHIVED')";
  }
  private static String accountReportEvent(String type,String event){
    String match=switch(event){
      case "created"->rootChange(type,true);
      case "archived"->rootChange(type,false);
      default->"NOT "+rootChange(type,true)+" AND NOT "+rootChange(type,false);
    };
    return " AND a.action IN ('CREATE','UPDATE','DELETE')"
        +" AND coalesce(o.operation_kind,'') NOT IN ('MIGRATION','MAINTENANCE') AND "+match;
  }
  public Object grouped(String type,UUID accountId,String event,String subject,String from,String to,int limit,int offset,String cutoff){
    CdbQuery.type(type);CdbQuery.limit(limit);CdbQuery.offset(offset);
    return db.read(s->{
      String at=cutoff==null||cutoff.isBlank()?Json.text(s.rows("SELECT json_build_object('at',transaction_timestamp())::text",List.of()).getFirst().get("at")):cutoff;
      try{var parsed=java.time.Instant.parse(at);if(parsed.isAfter(java.time.Instant.now().plusSeconds(5)))throw new IllegalArgumentException();at=parsed.toString();}catch(Exception invalid){throw ApiException.bad("Invalid history cutoff");}
      var result=CdbReport.groupedPage(s,type,selection(type,accountId,event,subject,from,to,false,at),limit,offset,true);result.put("cutoff",at);return result;
    });
  }
  static Selection selection(String type,UUID accountId,String event,String subject,String from,String to,boolean report,String cutoff){
      CdbQuery.type(type);
      String schema=CdbQuery.SCHEMAS.get(type);var values=new ArrayList<Object>();
      StringBuilder where=new StringBuilder(" WHERE (a.domain_schema=?");values.add(schema);
      if(!type.equals("da-sub"))where.append(" OR (a.domain_schema='shared' AND EXISTS(SELECT 1 FROM ("+CdbQuery.root(type)+") r WHERE r.id=a.account_id))");
      if (type.equals("individual") && accountId != null && !report) {
        // The account UUID survives reclassification, so its former Corporate history is still relevant.
        where.append(" OR (a.domain_schema='corporate' AND EXISTS(SELECT 1 FROM individual.account_profile i WHERE i.account_id=a.account_id))");
      }
      where.append(')');
      if(accountId!=null){where.append(type.equals("da-sub")?" AND a.da_id=?":" AND a.account_id=?");values.add(accountId);}
      switch(subject){case "all"->{}case "account"->{if(!report||!List.of("created","archived").contains(event))where.append(" AND NOT "+PERSON);}case "person"->where.append(" AND "+PERSON);default->throw ApiException.bad("Unknown history subject");}
      if(report&&lifecycleReport(event))where.append(accountReportEvent(type,event));
      else switch(event){
        case "all"->{}case "business"->where.append(" AND coalesce(o.operation_kind,'') NOT IN ('MIGRATION','MAINTENANCE') AND a.action<>'MIGRATION_BASELINE'");
        case "migration"->where.append(" AND (o.operation_kind IN ('MIGRATION','MAINTENANCE') OR a.action='MIGRATION_BASELINE')");
        case "created"->where.append(" AND a.action='CREATE' AND coalesce(o.operation_kind,'') NOT IN ('MIGRATION','MAINTENANCE')");case "amended"->where.append(" AND a.action='UPDATE' AND coalesce(o.operation_kind,'') NOT IN ('MIGRATION','MAINTENANCE')");
        case "closed"->where.append(" AND a.action='UPDATE' AND coalesce(o.operation_kind,'') NOT IN ('MIGRATION','MAINTENANCE') AND (a.after_values->>'authorisation_status'='CLOSED' OR a.after_values->>'record_status'='CLOSED')");
        case "archived"->where.append(" AND coalesce(o.operation_kind,'') NOT IN ('MIGRATION','MAINTENANCE') AND (a.action='DELETE' OR (a.action='UPDATE' AND a.after_values->>'record_status'='ARCHIVED'))");
        case "baseline"->where.append(" AND a.action='MIGRATION_BASELINE'");case "maintenance"->where.append(" AND o.operation_kind='MAINTENANCE'");
        default->throw ApiException.bad("Unknown event filter");
      }
      if(report&&(from==null||to==null||from.isBlank()||to.isBlank()))throw ApiException.bad("Select the report date range");
      if(from!=null&&!from.isBlank()){where.append(" AND a.occurred_at>=?");values.add(Timestamp.from(CdbQuery.date(from,false)));}
      if(to!=null&&!to.isBlank()){where.append(" AND a.occurred_at<?");values.add(Timestamp.from(CdbQuery.date(to,true)));}
      if(from!=null&&!from.isBlank()&&to!=null&&!to.isBlank()&&!CdbQuery.date(to,true).isAfter(CdbQuery.date(from,false)))throw ApiException.bad("The to date must not precede the from date");
      if(cutoff!=null){where.append(" AND a.occurred_at<=?");values.add(Timestamp.from(java.time.Instant.parse(cutoff)));}
      return new Selection(where.toString(),values);
  }
  static String payload(){return "json_build_object('id',a.audit_id,'operationId',a.operation_id,'operationKind',o.operation_kind,'reason',o.reason,'type',a.domain_schema,'action',a.action,'entityTable',a.entity_table,'entityId',a.entity_id,'accountId',a.account_id,'daId',a.da_id,'accountNumber',coalesce(a.after_values->>'account_number',a.before_values->>'account_number',(SELECT account_number FROM shared.account WHERE account_id=a.account_id),(SELECT account_number FROM da_sub.account WHERE da_id=a.da_id)),'occurredAt',a.occurred_at,'actor',coalesce(a.actor_display_name,a.actor_subject),'changedFields',a.changed_fields,'before',a.before_values,'after',a.after_values,'sourceCreatedAt',a.source_created_at,'sourceUpdatedAt',a.source_updated_at)";}
  static String projection(){return "SELECT "+payload()+"::text FROM audit.all_history a LEFT JOIN audit.operation o USING(operation_id)";}
}
