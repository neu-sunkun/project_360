package com.workbench.cdb;

import com.workbench.shared.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.function.*;
import org.springframework.stereotype.Component;

/** Owning-service report reader. CSV, queue, leases and downloads belong to export-service. */
@Component public class CdbReport {
  final ReadDatabase db;
  public CdbReport(ReadDatabase db){this.db=db;}
  static final Set<String> KEYS=Set.of("type","accountId","subject","event","from","to","cutoff");
  static final DateTimeFormatter TIME=DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm:ss XXX").withZone(ZoneId.of("Asia/Singapore"));
  static String day(Object value){String text=Json.text(value);try{if(!text.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}")||LocalDate.parse(text).getYear()<1||LocalDate.parse(text).getYear()>9998)throw new IllegalArgumentException();return text;}catch(Exception bad){throw ApiException.bad("Enter a valid report date");}}
  static Map<String,Object> spec(Map<String,Object> input){
    if(!KEYS.containsAll(input.keySet()))throw ApiException.bad("Unexpected CDB report parameter");
    String type=CdbQuery.type(Json.text(input.get("type"))),event=Json.text(input.get("event")),subject=Json.text(input.get("subject")),from=day(input.get("from")),to=day(input.get("to"));
    String cutoff;try{var at=Instant.parse(Json.text(input.get("cutoff")));if(at.isAfter(Instant.now().plusSeconds(5)))throw new IllegalArgumentException();cutoff=at.toString();}catch(Exception bad){throw ApiException.bad("Preview the report before exporting; its cutoff is required");}
    UUID account=input.get("accountId")==null?null:CdbQuery.id(Json.text(input.get("accountId")));
    CdbHistory.selection(type,account,event,subject,from,to,true,cutoff);
    var result=Json.map("type",type,"event",event,"subject",subject,"from",from,"to",to,"cutoff",cutoff);if(account!=null)result.put("accountId",account.toString());return result;
  }
  static CdbHistory.Selection filter(Map<String,Object> spec){return CdbHistory.selection(Json.text(spec.get("type")),spec.get("accountId")==null?null:CdbQuery.id(Json.text(spec.get("accountId"))),Json.text(spec.get("event")),Json.text(spec.get("subject")),Json.text(spec.get("from")),Json.text(spec.get("to")),true,Json.text(spec.get("cutoff")));}
  public List<Map<String,Object>> columns(){
    var result=new ArrayList<Map<String,Object>>();
    for(var field:new String[][]{{"accountNumber","Account number"},{"accountType","Account type"},{"eventCount","Audit events"},{"operationCount","Saved changes"},{"firstOccurredAt","First change (GMT+8)"},{"lastOccurredAt","Latest change (GMT+8)"},{"actors","Updated by"},{"changeDetails","Changes, before/after values and audit notes"},{"auditReferences","Audit references"},{"operationReferences","Operation references"}})result.add(Json.map("key",field[0],"label",field[1]));
    return result;
  }
  static String selected(CdbHistory.Selection filter){return "WITH selected AS (SELECT a.*,o.operation_kind report_operation_kind,o.reason report_reason,coalesce(a.account_id::text,a.da_id::text,'unlinked:'||a.audit_id::text) report_key FROM audit.all_history a LEFT JOIN audit.operation o USING(operation_id)"+filter.where()+"), groups AS (SELECT report_key,max(occurred_at) latest_at FROM selected GROUP BY report_key) ";}
  static String grouped(CdbHistory.Selection filter,boolean paged){
    String payload=CdbHistory.payload().replace("o.operation_kind","a.report_operation_kind").replace("o.reason","a.report_reason");
    return selected(filter)+", page AS (SELECT * FROM groups ORDER BY latest_at DESC,report_key"+(paged?" LIMIT ? OFFSET ?":"")+") SELECT json_build_object('id',g.report_key,'events',json_agg("+payload+" ORDER BY a.occurred_at DESC,a.audit_id DESC))::text FROM page g JOIN selected a USING(report_key) GROUP BY g.report_key,g.latest_at ORDER BY g.latest_at DESC,g.report_key";
  }
  static Map<String,Object> preview(ReadDatabase.Session s,Map<String,Object> spec,int limit,int offset)throws Exception{
    var result=groupedPage(s,Json.text(spec.get("type")),filter(spec),limit,offset,false);result.put("parameters",spec);return result;
  }
  static Map<String,Object> groupedPage(ReadDatabase.Session s,String type,CdbHistory.Selection filter,int limit,int offset,boolean retainSnapshots)throws Exception{
    long total=s.scalar(selected(filter)+"SELECT count(*) FROM groups",filter.values());
    var values=new ArrayList<Object>(filter.values());values.add(limit);values.add(offset);var details=new CdbReportDetails(s,type,retainSnapshots);var items=new ArrayList<Map<String,Object>>();
    for(var raw:s.rows(grouped(filter,true),values))items.add(details.account(raw));
    return Json.map("items",items,"total",total,"limit",limit,"offset",offset,"timeZone","Asia/Singapore","grouping","account");
  }
  public long count(Map<String,Object> input){var filter=filter(spec(input));return db.read(s->s.scalar(selected(filter)+"SELECT count(*) FROM groups",filter.values()));}
  static String time(Object value){return value==null?"":TIME.format(Instant.parse(Json.text(value)));}
  static Map<String,Object> exportRow(Map<String,Object> account){
    var row=new LinkedHashMap<>(account);row.put("firstOccurredAt",time(account.get("firstOccurredAt")));row.put("lastOccurredAt",time(account.get("lastOccurredAt")));row.put("actors",String.join("; ",Json.array(account.get("actors")).stream().map(Json::text).toList()));
    var lines=new ArrayList<String>();for(var change:Json.objects(account.get("changes"))){
      lines.add(time(change.get("occurredAt"))+" · "+Json.text(change.get("actor"))+" · "+Json.text(change.get("title")));
      for(var field:Json.objects(change.get("fields")))lines.add("  "+field.get("label")+": "+field.get("before")+" → "+field.get("after"));
      if(!Json.text(change.get("reason")).isBlank())lines.add("  Audit note: "+change.get("reason"));
      if(change.get("sourceCreatedAt")!=null||change.get("sourceUpdatedAt")!=null)lines.add("  Legacy source dates (unconverted): created "+CdbReportDetails.present(change.get("sourceCreatedAt"))+"; updated "+CdbReportDetails.present(change.get("sourceUpdatedAt")));
      lines.add("  Audit: "+change.get("id")+" · Operation: "+change.get("operationId"));
    }
    row.put("changeDetails",String.join("\n",lines));row.put("auditEvents",account.get("changes"));for(String key:List.of("auditReferences","operationReferences"))row.put(key,String.join("; ",Json.array(account.get(key)).stream().map(Json::text).toList()));row.remove("changes");return row;
  }
  public void rows(Map<String,Object> input,Consumer<Map<String,Object>> sink,BooleanSupplier cancelled){
    var spec=spec(input);var filter=filter(spec);
    db.read(s->{
      if(cancelled.getAsBoolean())throw new IllegalStateException("Export interrupted");
      var details=new CdbReportDetails(s,Json.text(spec.get("type")));
      try(var declare=s.prepare("DECLARE cdb_report_cursor NO SCROLL CURSOR FOR "+grouped(filter,false),filter.values())){declare.execute();}
      while(true){
        if(cancelled.getAsBoolean())throw new IllegalStateException("Export interrupted");
        var batch=s.rows("FETCH FORWARD 25 FROM cdb_report_cursor",List.of());
        for(var raw:batch){if(cancelled.getAsBoolean())throw new IllegalStateException("Export interrupted");sink.accept(exportRow(details.account(raw)));}
        if(batch.size()<25)break;
      }
      try(var close=s.prepare("CLOSE cdb_report_cursor",List.of())){close.execute();}return null;
    });
  }
}
