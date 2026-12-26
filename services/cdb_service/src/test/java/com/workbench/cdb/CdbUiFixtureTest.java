package com.workbench.cdb;

import com.sun.net.httpserver.HttpServer;
import com.workbench.ServiceApplication;
import com.workbench.security.User;
import com.workbench.servicebridge.*;
import com.workbench.shared.*;
import java.net.*;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.web.server.context.WebServerApplicationContext;

/** Opt-in browser harness: synthetic database, synthetic actor/keys, gateway-mediated requests only. */
@EnabledIfEnvironmentVariable(named="CDB_UI_FIXTURE",matches="true")
class CdbUiFixtureTest {
 @TempDir Path keys;
 @Test void browserHarness() throws Exception {
  if(!System.getenv("CDB_DATABASE_URL").matches(".*?/cdb_ops_test_[a-z0-9_]+$"))throw new IllegalStateException("Synthetic database required");
  var fixture=new FeatureTestCredentials(keys);var application=new SpringApplication(ServiceApplication.class);
  application.setDefaultProperties(fixture.settings("cdb",Map.of("server.port",0)));
  try(var app=application.run()){
   int port=((WebServerApplicationContext)app).getWebServer().getPort();
   var channel=fixture.channel("gateway");var client=HttpClient.newHttpClient();
   var user=new User("entra","synthetic-browser-operator","Synthetic browser operator",null,List.of("reviewer"),Map.of("tid","synthetic-tenant"),"");
   Path assets=Path.of("/ui-assets");String entry=Json.text(Json.object(Json.decode(Files.readString(assets.resolve("manifest.json")))).get("entry"));
   var server=HttpServer.create(new InetSocketAddress("0.0.0.0",8817),0);server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
   server.createContext("/",exchange->{
    try{
     String path=exchange.getRequestURI().getPath();byte[] content;int status=200;String contentType="text/html; charset=utf-8";
     if(path.startsWith("/api/cdb/")){
      String target=exchange.getRequestURI().toString(),method=exchange.getRequestMethod();byte[] body=exchange.getRequestBody().readNBytes(1_000_001);
      var request=HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+target)).header(ServiceChannel.AUTHORIZATION,"Bearer "+channel.token("cdb",method,target,user)).header("Content-Type","application/json").method(method,HttpRequest.BodyPublishers.ofByteArray(body)).build();
      var response=client.send(request,HttpResponse.BodyHandlers.ofByteArray());status=response.statusCode();content=response.body();contentType="application/json";
      // Exercise a committed save with a lost acknowledgement; the receipt endpoint must recover it.
      if(method.equals("POST")&&status<300&&new String(body,StandardCharsets.UTF_8).contains("Synthetic uncertain acknowledgement")){status=502;content="{\"error\":\"Synthetic lost acknowledgement\"}".getBytes(StandardCharsets.UTF_8);}
     }else if(path.equals("/"))content=("""
      <!doctype html><html><head><meta name="viewport" content="width=device-width,initial-scale=1"><style>body{margin:24px;font-family:Arial,sans-serif;color:#1a3a5c}#fixture{background:#fff8e6;padding:10px;border-radius:8px;margin-bottom:16px}</style></head><body><div id="fixture">Synthetic CDB test workspace · isolated database · no customer writes</div><div id="root"></div><script type="module">
      import {mount} from '/assets/ENTRY';
      const client={};for(const method of ['get','post','put','patch','delete'])client[method]=async(path,...args)=>{const hasBody=['post','put','patch'].includes(method),config=args[hasBody?1:0]||{},url=new URL('/api'+path,location.origin);for(const[k,v]of Object.entries(config.params||{}))if(v!=null)url.searchParams.set(k,v);const r=await fetch(url,{method:method.toUpperCase(),signal:config.signal,headers:{'Content-Type':'application/json'},body:hasBody?JSON.stringify(args[0]):undefined});const data=await r.json();if(!r.ok){const e=new Error('Fixture request failed');e.response={status:r.status,data};throw e;}return {data,status:r.status};};
      mount(document.getElementById('root'),{apiClient:client,pathname:'/clients/inhouse-systems/cdb',roles:['reviewer'],navigate:()=>location.reload()});
      </script></body></html>
      """).replace("ENTRY",entry).getBytes(StandardCharsets.UTF_8);
     else if(path.startsWith("/assets/")&&path.substring(8).matches("[A-Za-z0-9_.-]+\\.js")){content=Files.readAllBytes(assets.resolve(path.substring(8)));contentType="text/javascript";}
     else{status=404;content=new byte[0];}
     exchange.getResponseHeaders().set("Content-Type",contentType);exchange.getResponseHeaders().set("Cache-Control","no-store");exchange.sendResponseHeaders(status,content.length);exchange.getResponseBody().write(content);
    }catch(Exception failed){exchange.sendResponseHeaders(500,-1);}finally{exchange.close();}
   });
   server.start();System.out.println("SYNTHETIC_UI_READY port=8817");
   try{long end=System.nanoTime()+TimeUnit.MINUTES.toNanos(40);while(!Files.exists(Path.of("target/stop-ui-fixture"))&&System.nanoTime()<end)Thread.sleep(1000);}finally{server.stop(0);}
  }
 }
}
