package com.workbench.servicebridge;

import static org.junit.jupiter.api.Assertions.*;
import com.sun.net.httpserver.HttpServer;
import com.workbench.shared.*;
import java.net.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.core.env.*;

class ReportStreamTest {
  @TempDir Path temp;
  @Test void requiresCompletionAndStopsOnCancellation() throws Exception {
    var fixture=new FeatureTestCredentials(temp);var http=new FeatureHttp(fixture.channel("export"));
    var server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
    server.createContext("/internal/reports/rows",exchange->{byte[] body="{\"row\":{\"n\":1}}\n{\"row\":{\"n\":2}}\n{\"complete\":true}\n".getBytes();exchange.sendResponseHeaders(200,body.length);exchange.getResponseBody().write(body);exchange.close();});
    server.createContext("/internal/reports/count",exchange->{byte[] body="{\"row\":{\"n\":1}}\n".getBytes();exchange.sendResponseHeaders(200,body.length);exchange.getResponseBody().write(body);exchange.close();});
    server.start();
    try {
      String base="http://127.0.0.1:"+server.getAddress().getPort();var count=new AtomicInteger();
      http.rows(base+"/internal/reports/rows",Map.of("reportType","master-search"),null,row->count.incrementAndGet(),()->false);assertEquals(2,count.get());
      assertThrows(IllegalStateException.class,()->http.rows(base+"/internal/reports/count",Map.of("reportType","master-search"),null,row->{},()->false));
      count.set(0);assertThrows(IllegalStateException.class,()->http.rows(base+"/internal/reports/rows",Map.of("reportType","master-search"),null,row->count.incrementAndGet(),()->count.get()==1));assertEquals(1,count.get());
    } finally {server.stop(0);}
  }
}
