package com.workbench.servicebridge;

import com.workbench.security.User;
import com.workbench.shared.*;
import java.io.*;
import java.net.*;
import java.net.http.*;
import java.time.Duration;
import java.util.*;
import java.util.function.*;
import org.springframework.stereotype.Component;

/** Fixed server-configured destinations only; never accepts a browser-selected URL. */
@Component
public class FeatureHttp {
  final ServiceChannel channel;
  public final HttpClient client=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).followRedirects(HttpClient.Redirect.NEVER).build();
  public FeatureHttp(ServiceChannel channel) { this.channel=channel; }
  public HttpRequest.Builder request(String url, String method, User user) {
    return request(url, method, user, destination(URI.create(url).getPath()));
  }
  public HttpRequest.Builder processing(String url, String audience) {
    return request(url.replaceAll("/+$", "") + "/internal/daily-processing", "POST", null, audience);
  }
  private HttpRequest.Builder request(String url, String method, User user, String audience) {
    URI uri=URI.create(url);
    if(!List.of("http","https").contains(uri.getScheme()) || uri.getHost()==null || uri.getUserInfo()!=null || uri.getFragment()!=null)
      throw new ApiException(503,"Invalid private service destination");
    String target=uri.getRawPath()+(uri.getRawQuery()==null?"":"?"+uri.getRawQuery());
    return HttpRequest.newBuilder(uri).timeout(Duration.ofMinutes(120))
        .header(ServiceChannel.AUTHORIZATION,"Bearer "+channel.token(audience,method,target,user));
  }
  private static String destination(String path) {
    if(path.equals("/api/cdb") || path.startsWith("/api/cdb/"))return "cdb";
    if(path.startsWith("/api/client-information"))return "client360";
    if(path.startsWith("/api/master-search"))return "mastersearch";
    if(path.startsWith("/api/inhouse-systems/"))return "inhousesystems";
    if(path.startsWith("/api/exports"))return "export";
    if(path.startsWith("/api/portal/"))return "pif-service";
    if(path.startsWith("/internal/features/"))return "gateway";
    if(path.equals("/internal/account-scope") || path.equals("/internal/business-date"))return "client360";
    throw new ApiException(503,"Unknown feature destination");
  }
  private HttpRequest.Builder jsonRequest(String url,Object body,User user) {
    if(URI.create(url).getPath().startsWith("/internal/reports/")) {
      String report=Json.text(Json.object(body).get("reportType"));
      String audience=switch(report){case "master-search"->"mastersearch";case "pdpa-audit","rws-accounts"->"inhousesystems";default->throw ApiException.bad("Unknown report destination");};
      // Report reading is a worker permission, never a delegated user/role assertion.
      return request(url,"POST",null,audience);
    }
    return request(url,"POST",user);
  }
  public Object call(String url,Object body,User user) {
    try {
      var response=client.send(jsonRequest(url,body,user).header("Content-Type","application/json")
          .POST(HttpRequest.BodyPublishers.ofString(Json.encode(body))).build(),HttpResponse.BodyHandlers.ofString());
      if(response.statusCode()>=400) {
        String message=response.statusCode()<500?Json.text(Json.object(Json.decode(response.body())).get("error")):"Feature service unavailable";
        throw new ApiException(response.statusCode(),message.isBlank()?"Feature request rejected":message);
      }
      return Json.object(Json.decode(response.body())).get("value");
    } catch(ApiException rejected) { throw rejected; }
    catch(Exception failure) { if(failure instanceof InterruptedException)Thread.currentThread().interrupt(); throw new ApiException(503,"Feature service unavailable"); }
  }
  public void rows(String url,Object body,User user,Consumer<Map<String,Object>> sink,BooleanSupplier cancelled) {
    try {
      var response=client.send(jsonRequest(url,body,user).header("Content-Type","application/json")
          .POST(HttpRequest.BodyPublishers.ofString(Json.encode(body))).build(),HttpResponse.BodyHandlers.ofInputStream());
      try(var stream=response.body();var reader=new BufferedReader(new InputStreamReader(stream,java.nio.charset.StandardCharsets.UTF_8))) {
        if(response.statusCode()!=200)throw new ApiException(503,"Report data service unavailable");
        String line; boolean complete=false;
        while((line=reader.readLine())!=null) {
          if(cancelled.getAsBoolean())throw new IllegalStateException("Export interrupted");
          if(line.length()>4_194_304)throw new IllegalStateException("Report row limit exceeded");
          var frame=Json.object(Json.decode(line));
          if(Boolean.TRUE.equals(frame.get("complete"))) { complete=true;break; }
          if(!(frame.get("row") instanceof Map))throw new IllegalStateException("Invalid report stream");
          sink.accept(Json.object(frame.get("row")));
        }
        if(!complete)throw new IllegalStateException("Report stream was interrupted");
      }
    } catch(RuntimeException failure) { throw failure; }
    catch(Exception failure) { if(failure instanceof InterruptedException)Thread.currentThread().interrupt();throw new IllegalStateException("Report stream unavailable"); }
  }
}
