package com.workbench.reports;
import com.workbench.shared.*;import com.workbench.security.User;import jakarta.servlet.http.HttpServletRequest;
import java.util.*;import java.util.concurrent.atomic.AtomicBoolean;import java.io.UncheckedIOException;
import org.springframework.http.*;import org.springframework.web.bind.annotation.*;import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;
@RestController @RequestMapping("/internal/reports") public class ReportController {
 final Map<String,DomainReport> reports;
 public ReportController(List<DomainReport> definitions){
   var registered=new LinkedHashMap<String,DomainReport>();
   for(var definition:definitions) {
     if(registered.putIfAbsent(definition.key(),definition)!=null)
       throw new IllegalStateException("Duplicate domain report");
   }
   reports=Map.copyOf(registered);
 }
 private DomainReport report(Map<String,Object> body) {
   String key=Json.text(body.get("reportType"));
   if(key.isBlank()) {
     // Older export workers have no discriminator. Existing action sets are disjoint.
     String action=Json.text(Json.object(body.get("parameters")).get("action"));
     if(List.of("CREATE","UPDATE","DELETE").contains(action)) key="pdpa-audit";
     else if(List.of("OPENING","AMENDMENT","CLOSING").contains(action)) key="rws-accounts";
   }
   DomainReport report=reports.get(key);
   if(report==null) throw ApiException.bad("Unsupported regulatory report type");
   return report;
 }
 // Spring must see the declared streaming body type to select its async streaming handler.
 @PostMapping("/rows")public ResponseEntity<StreamingResponseBody> rows(@RequestBody Map<String,Object> body,HttpServletRequest request){
   DomainReport report=report(body);
   var spec=Json.object(body.get("parameters"));String cutoff=Json.nullableText(body.get("cutoff"));User user=(User)request.getAttribute("user");
     StreamingResponseBody stream=out->{var cancelled=new AtomicBoolean();
       report.rows(spec,cutoff,user,row->{try{out.write((Json.encode(Json.map("row",row))+"\n").getBytes(java.nio.charset.StandardCharsets.UTF_8));out.flush();}
         catch(java.io.IOException closed){cancelled.set(true);throw new UncheckedIOException(closed);}},cancelled::get);
       out.write("{\"complete\":true}\n".getBytes(java.nio.charset.StandardCharsets.UTF_8));out.flush();};
     return ResponseEntity.ok().contentType(MediaType.parseMediaType("application/x-ndjson")).body(stream);
 }
 @PostMapping("/{action}")public ResponseEntity<?> call(@PathVariable String action,@RequestBody Map<String,Object> body,HttpServletRequest request){
   DomainReport report=report(body);
   var spec=Json.object(body.get("parameters"));String cutoff=Json.nullableText(body.get("cutoff"));User user=(User)request.getAttribute("user");
   Object value=switch(action){case "validate"->report.validate(spec,user);case "columns"->report.columns(spec);case "cutoff"->report.cutoff(spec);case "count"->report.count(spec,cutoff);default->throw ApiException.bad("Unknown report operation");};
   return ResponseEntity.ok(Json.map("value",value));
 }
}
