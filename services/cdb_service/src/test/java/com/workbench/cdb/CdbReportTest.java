package com.workbench.cdb;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import com.workbench.shared.*;
import java.io.*;
import java.util.*;
import java.util.function.*;
import org.junit.jupiter.api.Test;

class CdbReportTest {
  static Map<String,Object> spec(){return Json.map("type","individual","event","amended","subject","all","from","2026-01-01","to","2026-01-31","cutoff","2026-02-01T00:00:00Z");}
  @Test void onlyValidatedPreviewCriteriaReachTheWorker(){
    assertEquals(spec(),CdbReport.spec(spec()));
    for(String key:List.of("from","to","cutoff","type","subject","event")){var value=spec();value.put(key,"invalid");assertThrows(ApiException.class,()->CdbReport.spec(value));}
    var missing=spec();missing.remove("cutoff");assertThrows(ApiException.class,()->CdbReport.spec(missing));
    var injected=spec();injected.put("offset",25);assertThrows(ApiException.class,()->CdbReport.spec(injected));
    var reversed=spec();reversed.put("to","2025-12-31");assertThrows(ApiException.class,()->CdbReport.spec(reversed));
    var filter=CdbReport.filter(CdbReport.spec(spec()));assertTrue(filter.where().contains("a.occurred_at<=?"));assertEquals(java.sql.Timestamp.from(java.time.Instant.parse("2026-02-01T00:00:00Z")),filter.values().getLast());
    assertTrue(filter.where().contains("a.action IN ('CREATE','UPDATE','DELETE')"));
    assertTrue(filter.where().contains("NOT EXISTS(SELECT 1 FROM audit.all_history l WHERE l.domain_schema='individual'"));
  }
  @Test void reportRowsKeepNativeIdsLeadingZeroesAndSingaporeTimes(){
    var row=CdbReport.exportRow(Json.map("accountNumber","0000123","id","native-account-id","firstOccurredAt","2026-01-01T00:00:00Z","lastOccurredAt","2026-01-01T00:00:00Z","actors",List.of("Synthetic reviewer"),"auditReferences",List.of("native-audit-id"),"operationReferences",List.of("native-operation"),"changes",List.of(Json.map("id","native-audit-id","operationId","native-operation","occurredAt","2026-01-01T00:00:00Z","title","Updated Account details","fields",List.of(Json.map("label","Remarks","before","=SUM(1)","after","New note")),"sourceCreatedAt","2010-01-01T12:00:00"))));
    assertEquals("0000123",row.get("accountNumber"));assertEquals("native-account-id",row.get("id"));assertEquals("native-operation",row.get("operationReferences"));assertEquals("2026-01-01 08:00:00 +08:00",row.get("lastOccurredAt"));assertTrue(Json.text(row.get("changeDetails")).contains("=SUM(1) → New note"));assertTrue(Json.text(row.get("changeDetails")).contains("2010-01-01T12:00:00"));assertEquals("native-audit-id",row.get("auditReferences"));
  }
  @Test void privateStreamingUsesTypedFramesAndACompletionMarker()throws Exception{
    var report=mock(CdbReport.class);doAnswer(call->{Consumer<Map<String,Object>> sink=call.getArgument(1);sink.accept(Json.map("accountNumber","0001"));sink.accept(Json.map("accountNumber","0002"));return null;}).when(report).rows(anyMap(),any(),any());
    var response=new CdbReportController(report).rows(Json.map("reportType","cdb-history","parameters",spec()));var out=new ByteArrayOutputStream();response.getBody().writeTo(out);String[] frames=out.toString(java.nio.charset.StandardCharsets.UTF_8).split("\n");assertEquals(3,frames.length);assertTrue(Json.object(Json.decode(frames[0])).containsKey("row"));assertEquals(Boolean.TRUE,Json.object(Json.decode(frames[2])).get("complete"));
    assertThrows(ApiException.class,()->CdbReportController.parameters(Json.map("reportType","other","parameters",spec())));
    assertThrows(ApiException.class,()->CdbReportController.parameters(Json.map("reportType","cdb-history","parameters",spec(),"cutoff","2026-03-01T00:00:00Z")));
  }
}
