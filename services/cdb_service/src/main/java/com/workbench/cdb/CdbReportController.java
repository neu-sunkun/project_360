package com.workbench.cdb;

import com.workbench.shared.*;
import java.io.UncheckedIOException;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

/** Private, service-only protocol. Only the pinned export peer can reach these routes. */
@RestController @RequestMapping("/internal/reports") public class CdbReportController {
  final CdbReport report;
  public CdbReportController(CdbReport report){this.report=report;}
  static Map<String,Object> parameters(Map<String,Object> body){
    if(!Set.of("reportType","parameters","cutoff").containsAll(body.keySet())||!"cdb-history".equals(body.get("reportType"))||!(body.get("parameters") instanceof Map))throw ApiException.bad("Unsupported CDB report request");
    var spec=CdbReport.spec(Json.object(body.get("parameters")));
    if(body.get("cutoff")!=null&&!spec.get("cutoff").equals(body.get("cutoff")))throw ApiException.bad("CDB report cutoff changed after preview");return spec;
  }
  @PostMapping("/{action}") public Object call(@PathVariable String action,@RequestBody Map<String,Object> body){
    var spec=parameters(body);Object value=switch(action){case "validate"->spec;case "columns"->report.columns();case "cutoff"->spec.get("cutoff");case "count"->report.count(spec);default->throw ApiException.bad("Unknown CDB report operation");};return Json.map("value",value);
  }
  @PostMapping("/rows") public ResponseEntity<StreamingResponseBody> rows(@RequestBody Map<String,Object> body){
    var spec=parameters(body);StreamingResponseBody stream=out->{var cancelled=new AtomicBoolean();report.rows(spec,row->{try{out.write((Json.encode(Json.map("row",row))+"\n").getBytes(java.nio.charset.StandardCharsets.UTF_8));out.flush();}catch(java.io.IOException closed){cancelled.set(true);throw new UncheckedIOException(closed);}},cancelled::get);out.write("{\"complete\":true}\n".getBytes(java.nio.charset.StandardCharsets.UTF_8));out.flush();};
    return ResponseEntity.ok().contentType(MediaType.parseMediaType("application/x-ndjson")).body(stream);
  }
}
