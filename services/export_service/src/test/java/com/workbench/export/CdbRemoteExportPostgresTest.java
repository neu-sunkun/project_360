package com.workbench.export;

import static org.junit.jupiter.api.Assertions.*;
import com.nimbusds.jose.crypto.ECDSAVerifier;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpServer;
import com.workbench.configuration.Database;
import com.workbench.security.User;
import com.workbench.servicebridge.*;
import com.workbench.shared.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.sql.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.core.env.*;
import org.springframework.mock.web.*;

/** Real queue/leases/CSV/downloads, isolated PostgreSQL, synthetic signed CDB report source. */
@EnabledIfEnvironmentVariable(named="JAVA_TEST_DATABASE_URL",matches=".+")
class CdbRemoteExportPostgresTest {
 @TempDir Path output;
 @Test void cdbUsesTheReusableWorkerForAllRowsWithOwnedDownloadsAndNoDelegatedActor()throws Exception{
  URI uri=URI.create(System.getenv("JAVA_TEST_DATABASE_URL"));String[] login=uri.getUserInfo().split(":",2);String name="wb_cdb_export_"+UUID.randomUUID().toString().replace("-","");
  String jdbc="jdbc:postgresql://"+uri.getHost()+":"+uri.getPort()+"/",url="postgresql://"+uri.getRawUserInfo()+"@"+uri.getHost()+":"+uri.getPort()+"/"+name;
  var keys=new FeatureTestCredentials(output.resolve("keys"));var incomplete=new AtomicBoolean();var callbackFails=new AtomicBoolean(true);var callbacks=new java.util.concurrent.atomic.AtomicInteger();
  var server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
  server.createContext("/internal/reports/",exchange->{try{
   var jwt=SignedJWT.parse(exchange.getRequestHeaders().getFirst(ServiceChannel.AUTHORIZATION).substring(7));assertTrue(jwt.verify(new ECDSAVerifier(keys.keys.get("export").toPublicJWK())));assertEquals(List.of("cdb"),jwt.getJWTClaimsSet().getAudience());assertEquals("POST",jwt.getJWTClaimsSet().getStringClaim("method"));assertEquals(exchange.getRequestURI().getRawPath(),jwt.getJWTClaimsSet().getStringClaim("target"));assertNull(jwt.getJWTClaimsSet().getClaim("actor"));
   var body=Json.object(Json.decode(new String(exchange.getRequestBody().readAllBytes(),StandardCharsets.UTF_8)));assertEquals("cdb-history",body.get("reportType"));var spec=Json.object(body.get("parameters"));assertEquals("2026-01-31T16:00:00Z",spec.get("cutoff"));String action=exchange.getRequestURI().getPath().substring("/internal/reports/".length());
   if(action.equals("rows")){assertEquals(spec.get("cutoff"),body.get("cutoff"));exchange.sendResponseHeaders(200,0);try(var out=exchange.getResponseBody()){for(int n=0;n<2103;n++)out.write((Json.encode(Json.map("row",workbookRow(n)))+"\n").getBytes(StandardCharsets.UTF_8));if(!incomplete.get())out.write("{\"complete\":true}\n".getBytes(StandardCharsets.UTF_8));}return;}
   Object value=switch(action){case "validate"->spec;case "columns"->List.of(Json.map("key","accountNumber","label","Account number"),Json.map("key","actor","label","Updated by"),Json.map("key","auditId","label","Audit reference"));case "count"->2103;case "cutoff"->spec.get("cutoff");default->throw new IllegalArgumentException();};byte[] answer=Json.encode(Json.map("value",value)).getBytes(StandardCharsets.UTF_8);exchange.sendResponseHeaders(200,answer.length);exchange.getResponseBody().write(answer);
  }catch(Exception failure){throw new RuntimeException(failure);}finally{exchange.close();}});
  server.createContext("/internal/features/export-notification",exchange->{try{
   var jwt=SignedJWT.parse(exchange.getRequestHeaders().getFirst(ServiceChannel.AUTHORIZATION).substring(7));assertTrue(jwt.verify(new ECDSAVerifier(keys.keys.get("export").toPublicJWK())));assertEquals(List.of("gateway"),jwt.getJWTClaimsSet().getAudience());assertNull(jwt.getJWTClaimsSet().getClaim("actor"));var job=Json.object(Json.decode(new String(exchange.getRequestBody().readAllBytes(),StandardCharsets.UTF_8)));assertEquals("cdb-history",job.get("report_key"));assertEquals("cdb-export-owner",Json.object(job.get("principal")).get("oid"));callbacks.incrementAndGet();byte[] response="{\"value\":true}".getBytes(StandardCharsets.UTF_8);exchange.sendResponseHeaders(callbackFails.get()?503:200,response.length);exchange.getResponseBody().write(response);
  }catch(Exception failure){throw new RuntimeException(failure);}finally{exchange.close();}});server.start();
  Database db=null;ExportWorker worker=null;
  try(var admin=DriverManager.getConnection(jdbc+"postgres",login[0],login[1])){
   admin.createStatement().execute("CREATE DATABASE \""+name+"\"");
   try{
    var source=new StandardEnvironment();source.getPropertySources().addFirst(new MapPropertySource("fixture",keys.settings("export",Json.map("EXPORT_STORE_URL",url,"EXPORT_OUTPUT_DIR",output.resolve("csv").toString(),"CDB_SERVICE_URL","http://127.0.0.1:"+server.getAddress().getPort(),"WORKBENCH_GATEWAY_URL","http://127.0.0.1:"+server.getAddress().getPort(),"EXPORT_WORKER_DISABLED","true"))));
    var env=new Env(source);db=new Database(env);var http=new FeatureHttp(new ServiceChannel(env));var reports=new ReportAdapters(http,env,new StaticListableBeanFactory().getBeanProvider(ReportDefinition.class));var store=new ExportStore(db);worker=new ExportWorker(store,reports,new ExportNotifications(http,env),env);
    var owner=new User("fixture","cdb-export-owner","Synthetic owner",null,List.of("reviewer"),Map.of(),"");var other=new User("fixture","other","Other",null,List.of("reviewer"),Map.of(),"");
    var parameters=Json.map("type","individual","subject","all","event","amended","from","2026-01-01","to","2026-01-31","cutoff","2026-01-31T16:00:00Z");var spec=reports.validate("cdb-history",parameters,owner);var job=store.enqueue(owner,"cdb-history",reports.version("cdb-history"),spec);String id=Json.text(job.get("id"));assertNull(store.get(other,id));
    worker.process(store.claim());var complete=store.get(owner,id);assertEquals("completed",complete.get("status"));assertEquals(2103,((Number)complete.get("row_count")).intValue());assertEquals(1,store.pending().size());worker.deliver();assertEquals(1,store.pending().size(),"Failed notifications must retry");callbackFails.set(false);worker.deliver();assertTrue(store.pending().isEmpty());worker.deliver();assertEquals(2,callbacks.get(),"Delivered exports must not trigger another callback");byte[] bytes=Files.readAllBytes(worker.output().resolve(Json.text(complete.get("file_name"))));assertTrue(Json.text(complete.get("file_name")).endsWith(".xlsx"));
    try(var excel=new org.apache.poi.xssf.usermodel.XSSFWorkbook(new java.io.ByteArrayInputStream(bytes))){
      assertEquals(2,excel.getNumberOfSheets());
      assertEquals("Accounts",excel.getSheetName(0));
      assertEquals("Field changes",excel.getSheetName(1));
      var accounts=excel.getSheetAt(0);
      assertEquals(2106,accounts.getLastRowNum());
      assertEquals("00000000",accounts.getRow(4).getCell(0).getStringCellValue());
      assertEquals("=SUM(1)",accounts.getRow(4).getCell(6).getStringCellValue());
      assertEquals("'Field changes'!A2107",accounts.getRow(2106).getCell(0).getHyperlink().getAddress());
      assertEquals("synthetic-audit-2102",excel.getSheetAt(1).getRow(2106).getCell(6).getStringCellValue());
    }
    var request=new MockHttpServletRequest("GET","/api/exports/"+id+"/download");request.setAttribute("user",owner);var response=new MockHttpServletResponse();new ExportController(store,reports,worker).download(id,request,response);assertArrayEquals(bytes,response.getContentAsByteArray());assertEquals("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",response.getContentType());assertTrue(response.getHeader("Content-Disposition").endsWith(".xlsx\""));request.setAttribute("user",other);var controller=new ExportController(store,reports,worker);assertEquals(404,assertThrows(ApiException.class,()->controller.download(id,request,new MockHttpServletResponse())).status);
    var queued=store.enqueue(owner,"cdb-history",spec);assertEquals("failed",store.cancel(owner,Json.text(queued.get("id"))).get("status"));assertNull(store.claim());
    incomplete.set(true);var broken=store.enqueue(owner,"cdb-history",spec);worker.process(store.claim());assertEquals("failed",store.get(owner,Json.text(broken.get("id"))).get("status"));
   }finally{if(worker!=null)worker.stop();if(db!=null)db.close();admin.createStatement().execute("DROP DATABASE \""+name+"\"");}
  }finally{server.stop(0);}
 }
 static Map<String,Object> workbookRow(int n){var row=CdbWorkbookTest.account();row.put("accountNumber",String.format(Locale.ROOT,"%08d",n));var event=new LinkedHashMap<>(Json.objects(row.get("auditEvents")).getFirst());event.put("id","synthetic-audit-"+n);row.put("auditEvents",List.of(event));return row;}

}
