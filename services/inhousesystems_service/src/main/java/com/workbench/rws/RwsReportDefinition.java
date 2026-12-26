package com.workbench.rws;

import com.workbench.configuration.Database;
import com.workbench.reports.AccountReportLifecycle;
import com.workbench.reports.ReportDefinition;
import com.workbench.security.User;
import com.workbench.shared.*;
import java.time.*;
import java.util.*;
import java.util.function.*;
import org.springframework.stereotype.Component;

/** RWS plugs into the shared leased export worker; it does not write CSV itself. */
@Component
public class RwsReportDefinition implements ReportDefinition {
  final Database db;
  static final ZoneId ZONE=ZoneId.of("Asia/Singapore");
  public RwsReportDefinition(Database db) { this.db=db; }
  public String key() { return "rws-accounts"; }

  static String day(Object input) {
    String value=Json.text(input);
    if(value.isBlank()) return "";
    try {
      if(!value.matches("\\d{4}-\\d{2}-\\d{2}")) throw new IllegalArgumentException();
      LocalDate parsed=LocalDate.parse(value);
      if(parsed.getYear()<1 || parsed.getYear()>9998) throw new IllegalArgumentException();
      return parsed.toString();
    } catch(Exception invalid) { throw ApiException.bad("Enter a valid report date"); }
  }
  public Map<String,Object> validate(Map<String,Object> input,User principal) {
    String action=Json.text(input.get("action"));
    if(!Set.of("action","startDate","endDate","cutoff").containsAll(input.keySet())
        || !List.of("OPENING","AMENDMENT","CLOSING").contains(action)) throw ApiException.bad("Select a valid RWS report type");
    String end=day(input.get("endDate")),start=day(input.get("startDate"));
    if(end.isEmpty()) throw ApiException.bad("End date is required");
    if(start.isEmpty()) start=end;
    if(start.compareTo(end)>0) throw ApiException.bad("Start date must not be after end date");
    var result=Json.map("action",action,"startDate",start,"endDate",end);
    if(input.containsKey("cutoff")) {
      try { result.put("cutoff",Instant.parse(Json.text(input.get("cutoff"))).toString()); }
      catch(Exception invalid) { throw ApiException.bad("Invalid RWS report cutoff"); }
    }
    return result;
  }
  public List<Map<String,Object>> columns(Map<String,Object> spec) {
    var columns=new ArrayList<Map<String,Object>>();
    for(String[] field:new String[][]{
      {"reportDate","Report date/time (GMT+8)"},{"accountNumber","Account number"},{"nric","NRIC/Passport no."},
      {"rwsDate","RWS date"},{"channelType","Channel code"},{"channelDescription","Channel"},
      {"blocked","Block indicator"},{"blockDate","Block date"},{"blockRemarks","Block remarks"},{"remarks","Remarks"},
      {"createdBy","Created by"},{"createdDate","Created date/time (GMT+8)"},
      {"updatedBy","Updated by"},{"updatedDate","Updated date/time (GMT+8)"}})
      columns.add(Json.map("key",field[0],"label",field[1]));
    if("CLOSING".equals(spec.get("action")))
      for(String[] field:new String[][]{{"deletedBy","Deleted by"},{"auditId","Audit event ID"},{"operationId","Operation ID"}})
        columns.add(Json.map("key",field[0],"label",field[1]));
    return columns;
  }
  record Query(String source,List<Object> parameters) {}
  Query query(Map<String,Object> input) {
    var spec=validate(input,null);
    var parameters=new ArrayList<Object>();
    parameters.add(LocalDate.parse(Json.text(spec.get("startDate"))).atStartOfDay(ZONE).toInstant().toString());
    parameters.add(LocalDate.parse(Json.text(spec.get("endDate"))).plusDays(1).atStartOfDay(ZONE).toInstant().toString());
    parameters.add(spec.getOrDefault("cutoff",Instant.now().toString()));
    String action = Json.text(spec.get("action"));
    String lifecycle = switch(action) { case "OPENING" -> "CREATE"; case "CLOSING" -> "DELETE"; default -> "UPDATE"; };
    String history = AccountReportLifecycle.classification(
        "select audit_id, operation_id, acctno as account_number, action, occurred_at as event_at"
            + " from rws.rws_audit_log where occurred_at >= $1::timestamptz",
        "select acctno as account_number, count(*) as records from rws.rws_clients group by acctno");
    String audited = """
        select case when e.action='DELETE' then e.before_values else e.after_values end as snapshot,
          e.occurred_at as report_at, %s as deleted_by, e.audit_id, e.operation_id, e.audit_id as sort_key
        from rws.rws_audit_log e join classified_events c using(audit_id)
        where c.report_action='%s' and %s and e.actor_provider is distinct from 'database-owner'
        """.formatted(action.equals("CLOSING")?"e.actor_username":"null::text",lifecycle,period("e.occurred_at"));
    if (action.equals("CLOSING")) return new Query(history+audited,parameters);

    // Older imported records have saved dates without corresponding business audit events.
    String date=action.equals("OPENING")?"r.created_date":"r.updated_date";
    String legacy= """
        union all select to_jsonb(r) as snapshot, %s as report_at, null::text as deleted_by,
          null::text as audit_id, null::text as operation_id, r.ctid::text as sort_key
        from rws.rws_clients r where %s and %s
          and not exists (select 1 from rws.rws_audit_log e where e.acctno=r.acctno
            and (e.after_values->>'%s')::timestamptz=%s and e.action='%s')
        """.formatted(date,period(date),action.equals("OPENING")
            ? "not exists (select 1 from rws.rws_clients older where older.acctno=r.acctno and older.created_date<r.created_date)"
            : "r.updated_date > r.created_date",action.equals("OPENING")?"created_date":"updated_date",
            date,action.equals("OPENING")?"CREATE":"UPDATE");
    return new Query(history+audited+legacy,parameters);
  }
  private static String period(String date){
    return date+" >= $1::timestamptz and "+date+" < $2::timestamptz and "+date+" <= $3::timestamptz";
  }
  String selection(Query query) {
    return "select q.*,m.channel_description from ("+query.source()+") q left join rws.channel_mapping m on m.channel_type=q.snapshot->>'channel_type' order by q.report_at,q.snapshot->>'acctno',q.sort_key";
  }
  public Long estimate(Map<String,Object> spec) {
    Query query=query(spec);
    return ((Number)db.queryValues("rws","select count(*) as total from ("+query.source()+") q",query.parameters()).getFirst().get("total")).longValue();
  }
  static Map<String,Object> row(Map<String,Object> source) {
    var snapshot=Json.object(source.get("snapshot"));
    return Json.map("reportDate",BusinessTime.timestamp(source.get("report_at")),
      "accountNumber",snapshot.get("acctno"),"nric",snapshot.get("nric"),"rwsDate",snapshot.get("rws_date"),
      "channelType",snapshot.get("channel_type"),"channelDescription",source.get("channel_description"),
      "blocked",Boolean.TRUE.equals(snapshot.get("block_ind"))?"Yes":"No",
      "blockDate",snapshot.get("block_date"),"blockRemarks",snapshot.get("block_remarks"),"remarks",snapshot.get("remarks"),
      "createdBy",snapshot.get("created_by"),"createdDate",BusinessTime.timestamp(snapshot.get("created_date")),
      "updatedBy",snapshot.get("updated_by"),"updatedDate",BusinessTime.timestamp(snapshot.get("updated_date")),
      "deletedBy",source.get("deleted_by"),"auditId",source.get("audit_id"),"operationId",source.get("operation_id"));
  }
  public Object preview(Map<String,Object> input,User user) {
    var spec=validate(input,user);
    spec.putIfAbsent("cutoff",Instant.now().toString());
    Query query=query(spec);
    return db.transaction("rws",true,session->{
      long count=((Number)session.queryValues("select count(*) as total from ("+query.source()+") q",query.parameters()).getFirst().get("total")).longValue();
      var rows=session.queryValues(selection(query)+" limit 50",query.parameters()).stream().map(RwsReportDefinition::row).toList();
      return Json.map("parameters",spec,"columns",columns(spec),"items",rows,"totalCount",count,"limit",50);
    });
  }
  public void rows(Map<String,Object> spec,Map<String,Object> principal,Consumer<Map<String,Object>> sink,BooleanSupplier cancelled) {
    Query query=query(spec);
    db.transaction("rws",true,session->{
      if(cancelled.getAsBoolean()) throw new IllegalStateException("Export interrupted");
      session.updateValues("declare rws_report_cursor no scroll cursor for "+selection(query),query.parameters());
      while(true) {
        if(cancelled.getAsBoolean()) throw new IllegalStateException("Export interrupted");
        var batch=session.query("fetch forward 1000 from rws_report_cursor");
        for(var source:batch) {
          if(cancelled.getAsBoolean()) throw new IllegalStateException("Export interrupted");
          sink.accept(row(source));
        }
        if(batch.size()<1000) break;
      }
      session.update("close rws_report_cursor");
      return null;
    });
  }
}
