package com.workbench.export;

import static org.junit.jupiter.api.Assertions.*;
import com.sun.net.httpserver.HttpServer;
import com.workbench.configuration.Database;
import com.workbench.security.User;
import com.workbench.servicebridge.*;
import com.workbench.shared.*;
import java.net.*;
import java.nio.file.*;
import java.sql.*;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.core.env.*;
import org.springframework.mock.web.*;

/** Exercises the leased worker over HTTP; only a disposable database contains fixture jobs. */
@EnabledIfEnvironmentVariable(named="JAVA_TEST_DATABASE_URL",matches=".+")
class RemoteExportPostgresTest {
  @TempDir Path output;
  @Test void remoteRowsQueueOwnershipCancellationDownloadAndNotificationRetry() throws Exception {
    URI uri=URI.create(System.getenv("JAVA_TEST_DATABASE_URL"));String[] credentials=uri.getUserInfo().split(":",2);
    String name="wb_remote_export_"+UUID.randomUUID().toString().replace("-","");
    String jdbc="jdbc:postgresql://"+uri.getHost()+":"+uri.getPort()+"/";
    String url="postgresql://"+uri.getRawUserInfo()+"@"+uri.getHost()+":"+uri.getPort()+"/"+name;
    var featureCredentials=new FeatureTestCredentials(output.resolve("credentials"));
    var deliveries=new AtomicInteger();var mode=new AtomicInteger();
    var server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
    server.createContext("/internal/",exchange->{
      var incoming=new MockHttpServletRequest(exchange.getRequestMethod(),exchange.getRequestURI().getRawPath());
      incoming.addHeader(ServiceChannel.AUTHORIZATION,exchange.getRequestHeaders().getFirst(ServiceChannel.AUTHORIZATION));
      String receiver=exchange.getRequestURI().getPath().endsWith("export-notification")?"gateway":"mastersearch";
      try{featureCredentials.channel(receiver).verify(incoming);}catch(ApiException denied){exchange.sendResponseHeaders(denied.status,-1);exchange.close();return;}
      String path=exchange.getRequestURI().getPath();var body=Json.object(Json.decode(new String(exchange.getRequestBody().readAllBytes())));
      if(path.endsWith("rows")) {
        exchange.sendResponseHeaders(200,0);
        try(var stream=exchange.getResponseBody()) {
          for(int n=0;n<2103;n++)stream.write((Json.encode(Json.map("row",Json.map("accountNumber","SYN"+n,"accountName","=SUM(1)")))+"\n").getBytes());
          if(mode.get()!=1)stream.write("{\"complete\":true}\n".getBytes());
        }return;
      }
      Object value;
      if(path.endsWith("export-notification")){deliveries.incrementAndGet();value=true;}
      else if(path.endsWith("validate"))value=body.get("parameters");
      else if(path.endsWith("columns"))value=List.of(Json.map("key","accountNumber","label","Account number"),Json.map("key","accountName","label","Account name"));
      else if(path.endsWith("count"))value=2103;
      else value=null;
      byte[] response=Json.encode(Json.map("value",value)).getBytes();exchange.sendResponseHeaders(200,response.length);exchange.getResponseBody().write(response);exchange.close();
    });server.start();
    Database db=null;ExportWorker worker=null;
    try(Connection admin=DriverManager.getConnection(jdbc+"postgres",credentials[0],credentials[1])) {
      admin.createStatement().execute("create database \""+name+"\"");
      try {
        String base="http://127.0.0.1:"+server.getAddress().getPort();var source=new StandardEnvironment();
        source.getPropertySources().addFirst(new MapPropertySource("fixture",featureCredentials.settings("export",Json.map("EXPORT_STORE_URL",url,"EXPORT_OUTPUT_DIR",output.toString(),"MASTERSEARCH_SERVICE_URL",base,"PDPA_SERVICE_URL",base,"WORKBENCH_GATEWAY_URL",base,"EXPORT_WORKER_DISABLED","false"))));
        var env=new Env(source);db=new Database(env);var http=new FeatureHttp(new ServiceChannel(env));
        var reports=new ReportAdapters(http,env,new StaticListableBeanFactory().getBeanProvider(ReportDefinition.class));
        var store=new ExportStore(db);worker=new ExportWorker(store,reports,new ExportNotifications(http,env),env);
        var user=new User("fixture","owner","Fixture",null,List.of("reviewer"),Map.of(),"");
        var other=new User("fixture","other","Other",null,List.of("reviewer"),Map.of(),"");
        var spec=Json.map("resultColumns",List.of("accountNumber","accountName"));
        var job=store.enqueue(user,"master-search",reports.validate("master-search",spec,user));String id=Json.text(job.get("id"));
        assertNull(store.get(other,id));worker.process(store.claim());var done=store.get(user,id);
        assertEquals("completed",done.get("status"));assertEquals(2103,((Number)done.get("row_count")).intValue());
        assertEquals(2103,((Number)done.get("processed_row_count")).intValue());
        assertTrue(Instant.parse(Json.text(done.get("expires_at"))).isAfter(Instant.now().plusSeconds(3500)));
        Path csv=output.resolve(Json.text(done.get("file_name")));String text=Files.readString(csv);
        assertEquals(2104,text.split("\r\n").length);assertTrue(text.contains("\"\t=SUM(1)\""));
        worker.deliver();worker.deliver();assertEquals(1,deliveries.get());assertTrue(store.pending().isEmpty());
        var queued=store.enqueue(user,"master-search",spec);store.cancel(user,Json.text(queued.get("id")));assertNull(store.claim());
        mode.set(1);var broken=store.enqueue(user,"master-search",spec);worker.process(store.claim());assertEquals("failed",store.get(user,Json.text(broken.get("id"))).get("status"));mode.set(0);
        // Only a complete GET, not HEAD/range, records a PDPA report download notification.
        var report=store.enqueue(user,"pdpa-audit",spec);var claim=store.claim();String reportId=Json.text(report.get("id"));
        String filename=reportId+"-"+UUID.randomUUID()+".csv";Files.writeString(output.resolve(filename),"\"Audit\"\r\n\"Fixture\"\r\n");
        assertTrue(store.complete(reportId,claim.get("lease_token"),filename,1,20));

        source.getPropertySources().addFirst(new MapPropertySource("pause",Map.of("EXPORT_WORKER_DISABLED","true")));
        var downloads=new ExportController(store,reports,worker);
        var request=new MockHttpServletRequest("HEAD","/api/exports/"+reportId+"/download");request.setAttribute("user",user);
        downloads.download(reportId,request,new MockHttpServletResponse());assertTrue(store.pending().isEmpty());
        request.setMethod("GET");request.addHeader("Range","bytes=0-9");var partial=new MockHttpServletResponse();downloads.download(reportId,request,partial);assertEquals(206,partial.getStatus());assertTrue(store.pending().isEmpty());
        request.removeHeader("Range");downloads.download(reportId,request,new MockHttpServletResponse());assertEquals(1,store.pending().size());worker.deliver();assertEquals(2,deliveries.get());
        downloads.download(reportId,request,new MockHttpServletResponse());assertTrue(store.pending().isEmpty());source.getPropertySources().remove("pause");
        db.update("exports","update export_jobs set expires_at=now()-interval '1 minute' where id=$1",id);worker.cleanup();assertFalse(Files.exists(csv));assertNull(store.get(user,id));
      } finally {if(worker!=null)worker.stop();if(db!=null)db.close();admin.createStatement().execute("drop database \""+name+"\"");}
    } finally {server.stop(0);}
  }
}
