package com.workbench.security;

import com.workbench.shared.*;
import jakarta.servlet.http.*;
import java.net.*;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.*;
import org.springframework.stereotype.Component;

/** Private identity backchannel. Tokens are injected into the verified server request, never browser responses. */
@Component
public class EntraServiceClient {
  private final Env env;
  private final HttpClient http=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).followRedirects(HttpClient.Redirect.NEVER).build();
  public EntraServiceClient(Env env){this.env=env;if(!Set.of("bearer","service").contains(env.get("ENTRA_AUTH_MODE","bearer")))throw new IllegalStateException("Invalid Entra authentication mode");}
  public boolean enabled(){return "service".equals(env.get("ENTRA_AUTH_MODE","bearer"));}
  public boolean configured(){return !env.get("ENTRA_SERVICE_URL").isBlank();}
  String application(){String app=env.get("ENTRA_SERVICE_APP_ID","workbench");if(!app.matches("[a-z][a-z0-9-]{0,39}"))throw new ApiException(503,"Invalid identity application configuration");return app;}
  String cookieName(){return "ENTRA_"+application().toUpperCase(Locale.ROOT).replace('-','_');}
  String cookie(HttpServletRequest request) {
    if(request.getCookies()==null)return "";
    return Arrays.stream(request.getCookies()).filter(c->c.getName().equals(cookieName()))
      .filter(c->c.getValue().matches("[a-zA-Z0-9_-]{20,100}")).map(c->c.getName()+"="+c.getValue()).findFirst().orElse("");
  }
  record Reply(int status,Map<String,List<String>> headers,String body){}
  Reply exchange(String method,String path,HttpServletRequest request,HttpServletResponse response,String body) {
    if(!configured())throw new ApiException(404,"Backend Entra authentication is not configured");
    try {
      URI base=URI.create(env.get("ENTRA_SERVICE_URL"));
      if(base.getHost()==null || base.getUserInfo()!=null || base.getQuery()!=null || base.getFragment()!=null
          || !("https".equals(base.getScheme()) || (env.flag("ENTRA_SERVICE_ALLOW_HTTP")&&"http".equals(base.getScheme()))))
        throw new ApiException(503,"Secure Entra service configuration is required");
      String key=Files.readString(Path.of(env.get("ENTRA_SERVICE_KEY_FILE"))).trim();
      if(key.length()<32)throw new ApiException(503,"Entra service credential is not configured");
      var builder=HttpRequest.newBuilder(URI.create(base.toString().replaceAll("/+$","")+path)).timeout(Duration.ofSeconds(45))
        .header("X-Entra-Service-Key",key).header("Accept","application/json");
      String cookies=cookie(request);if(!cookies.isEmpty())builder.header("Cookie",cookies);
      if(body!=null)builder.header("Content-Type","application/json");
      var result=http.send(builder.method(method,body==null?HttpRequest.BodyPublishers.noBody():HttpRequest.BodyPublishers.ofString(body)).build(),HttpResponse.BodyHandlers.ofInputStream());
      try(var stream=result.body()) {
        byte[] bytes=stream.readNBytes(5_000_001);if(bytes.length>5_000_000)throw new ApiException(502,"Entra service response exceeded its limit");
        if(response!=null) for(String value:result.headers().allValues("set-cookie")) {
          if(value.startsWith(cookieName()+"=") && value.toLowerCase(Locale.ROOT).contains("httponly"))response.addHeader("Set-Cookie",value);
        }
        return new Reply(result.statusCode(),result.headers().map(),new String(bytes,StandardCharsets.UTF_8));
      }
    }catch(ApiException failure){throw failure;}
    catch(Exception failure){org.slf4j.LoggerFactory.getLogger(EntraServiceClient.class).warn("Identity backchannel failed: type={}",failure.getClass().getSimpleName());throw new ApiException(503,"Entra identity service is temporarily unavailable");}
  }
  public record Identity(String accessToken,String bindingId,String csrf){@Override public String toString(){return "[Entra session redacted]";}}
  public Identity resolve(HttpServletRequest request,HttpServletResponse response) {
    var reply=exchange("GET","/internal/session/"+application(),request,response,null);
    if(reply.status()==401)throw new ApiException(401,"Workbench sign-in is required");
    if(reply.status()!=200){org.slf4j.LoggerFactory.getLogger(EntraServiceClient.class).warn("Identity session lookup failed: upstreamStatus={}",reply.status());throw new ApiException(503,"Entra identity service is temporarily unavailable");}
    var value=Json.object(Json.decode(reply.body()));
    String binding=Json.text(value.get("bindingId")),csrf=Json.text(value.get("csrf")),token=Json.text(value.get("accessToken"));
    if(!application().equals(value.get("application")) || !binding.matches("[a-f0-9-]{36}") || csrf.length()<32 || token.isBlank())
      throw new ApiException(503,"Entra identity service returned an invalid session");
    if(!Set.of("GET","HEAD","OPTIONS").contains(request.getMethod())) {
      String supplied=request.getHeader("X-CSRF-Token"),origin=request.getHeader("Origin");
      if(origin==null || !env.list("CORS_ORIGIN","http://localhost:5173").contains(origin) || supplied==null
          || !MessageDigest.isEqual(csrf.getBytes(StandardCharsets.UTF_8),supplied.getBytes(StandardCharsets.UTF_8)))
        throw new ApiException(403,"A valid request verification token is required");
    }
    return new Identity(token,binding,csrf);
  }
  public static HttpServletRequest authorized(HttpServletRequest request,String token) {
    return new HttpServletRequestWrapper(request) {
      @Override public String getHeader(String name){return "Authorization".equalsIgnoreCase(name)?"Bearer "+token:super.getHeader(name);}
      @Override public Enumeration<String> getHeaders(String name){return "Authorization".equalsIgnoreCase(name)?Collections.enumeration(List.of("Bearer "+token)):super.getHeaders(name);}
      @Override public Enumeration<String> getHeaderNames(){var names=Collections.list(super.getHeaderNames());names.removeIf(n->n.equalsIgnoreCase("Authorization"));names.add("Authorization");return Collections.enumeration(names);}
    };
  }
  public Map<String,Object> privateJson(String method,String operation,HttpServletRequest request,HttpServletResponse response) {
    return privateQuery(method,operation,"",request,response);
  }
  public Map<String,Object> privateQuery(String method,String operation,String query,HttpServletRequest request,HttpServletResponse response) {
    var reply=exchange(method,"/internal/"+operation+"/"+application()+query,request,response,null);
    if(reply.status()!=200)throw new ApiException(reply.status()==404?404:503,"Entra operation is temporarily unavailable");
    return Json.object(Json.decode(reply.body()));
  }
  public void login(HttpServletRequest request,HttpServletResponse response,boolean callback)throws Exception {
    String path=callback?"/login/oauth2/code/":"/oauth2/authorization/";
    String query;
    if(callback) {
      var encoded=new ArrayList<String>();
      for(String field:List.of("code","state","error","error_description","session_state")) {
        String value=request.getParameter(field);if(value!=null) {if(value.length()>20000)throw ApiException.bad("Invalid sign-in response");encoded.add(field+"="+URLEncoder.encode(value,StandardCharsets.UTF_8));}
      }
      query=String.join("&",encoded);
    }else query="returnTo="+URLEncoder.encode(Objects.toString(request.getParameter("returnTo"),"/"),StandardCharsets.UTF_8);
    var reply=exchange("GET",path+application()+"?"+query,request,response,null);
    String location=reply.headers().getOrDefault("location",List.of("")).getFirst();
    // Redirect destinations come only from the registered service, never the caller's Host/returnTo.
    if(reply.status()==302 && !location.isBlank()) {response.setStatus(302);response.setHeader("Location",location);}
    else throw new ApiException(503,"Entra sign-in could not be started or completed");
  }
  public void webhook(String tenant,HttpServletRequest request,HttpServletResponse response)throws Exception {
    if(!UUID.fromString(tenant).toString().equalsIgnoreCase(env.get("ENTRA_TENANT_ID")))throw ApiException.bad("Tenant not permitted");
    String token=request.getParameter("validationToken");
    String path="/webhooks/graph/"+tenant+(token==null?"":"?validationToken="+URLEncoder.encode(token,StandardCharsets.UTF_8));
    byte[] bytes=request.getInputStream().readNBytes(1_000_001);if(bytes.length>1_000_000)throw ApiException.bad("Notification too large");
    var reply=exchange("POST",path,request,response,new String(bytes,StandardCharsets.UTF_8));
    response.setStatus(reply.status());response.setContentType(token==null?"application/json":"text/plain");response.getWriter().write(reply.body());
  }
}
