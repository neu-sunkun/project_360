package com.workbench.servicebridge;

import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.workbench.security.User;
import com.workbench.shared.ApiException;
import com.workbench.shared.Env;
import com.workbench.shared.Json;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/** Stable browser contracts; identity is obtained only after the existing gateway auth/RBAC filter. */
@RestController
public class FeatureProxyController {
  final Env env; final FeatureHttp http;
  public FeatureProxyController(Env env,FeatureHttp http) { this.env=env;this.http=http; }
  @RequestMapping({"/api/client-information","/api/client-information/**","/api/master-search","/api/master-search/**",
      "/api/inhouse-systems/pdpa","/api/inhouse-systems/pdpa/**","/api/inhouse-systems/rws","/api/inhouse-systems/rws/**","/api/exports","/api/exports/**",
      // Temporary: pif-service's Bedrock test and batch test for the pif-test and pif-batch-test modules (superadmin;
      // pif-service checks the role). The batch upload is a raw zip body, streamed through like any other.
      "/api/pif-test","/api/pif-test/**","/api/pif-batch-test","/api/pif-batch-test/**", "/api/cdb", "/api/cdb/**"})
  public void proxy(HttpServletRequest request,HttpServletResponse response) throws Exception {
    User user=User.from(request);
    String path=request.getRequestURI(),setting=path.startsWith("/api/client-information")?"CLIENT360_SERVICE_URL"
        :path.startsWith("/api/cdb")?"CDB_SERVICE_URL"
        :path.startsWith("/api/master-search")?"MASTERSEARCH_SERVICE_URL":path.startsWith("/api/inhouse-systems/pdpa")?"PDPA_SERVICE_URL"
        :path.startsWith("/api/inhouse-systems/rws")?"INHOUSESYSTEMS_SERVICE_URL"
        :(path.startsWith("/api/pif-test")||path.startsWith("/api/pif-batch-test")||path.startsWith("/api/portal/"))?"PIF_SERVICE_URL"
        :path.startsWith("/api/exports")?"EXPORT_SERVICE_URL":null;
    if(setting==null)throw new ApiException(404,"NOT_FOUND","Service route not found");
    String base="PDPA_SERVICE_URL".equals(setting)
        ?env.get("INHOUSESYSTEMS_SERVICE_URL",env.get(setting)):env.get(setting);
    if(base.isBlank())throw new ApiException(503,"Feature service is not configured");
    String target=path+(request.getQueryString()==null?"":"?"+request.getQueryString());
    String url=base.replaceAll("/+$","")+target;
    var outbound="PIF_SERVICE_URL".equals(setting) && !path.startsWith("/api/portal/")
        ?legacyPif(url,user):http.request(url,request.getMethod(),user);
    for(String header:new String[]{"Content-Type","Range","If-None-Match","If-Match"}) {
      String value=request.getHeader(header);if(value!=null)outbound.header(header,value);
    }
    if(WorkflowCommandRoutes.matches(request.getMethod(),path))
      outbound.header(ServiceChannel.USER_PROOF,"Bearer "+http.channel.userProof(request.getMethod(),target,user));
    outbound.header("X-Request-Id",Json.text(request.getAttribute("requestId")));
    boolean body=request.getContentLengthLong()!=0 && !java.util.List.of("GET","HEAD").contains(request.getMethod());
    var result=http.client.send(outbound.method(request.getMethod(),body?HttpRequest.BodyPublishers.ofInputStream(()->{
      try{return request.getInputStream();}catch(Exception unavailable){throw new IllegalStateException();}
    }):HttpRequest.BodyPublishers.noBody()).build(),HttpResponse.BodyHandlers.ofInputStream());
    response.setStatus(result.statusCode());
    if (!("GET".equals(request.getMethod()) && path.matches("/api/portal/(tr|eam)/session") && result.statusCode()==200))
      result.headers().firstValue("Content-Length").ifPresent(value->response.setHeader("Content-Length",value));
    for(String header:new String[]{"Content-Type","Content-Disposition","Content-Range","Accept-Ranges","ETag","Retry-After","Location"})
      result.headers().firstValue(header).ifPresent(value->response.setHeader(header,value));
    try(var stream=result.body()) {
      if ("GET".equals(request.getMethod()) && result.statusCode()==200 && path.matches("/api/portal/(tr|eam)/session")
          && request.getAttribute("portal.identity") instanceof com.workbench.portal.PortalAuthentication.Actor actor) {
        byte[] bytes=stream.readNBytes(100_001);
        if(bytes.length>100_000)throw new ApiException(502,"PIF session response exceeded its limit");
        var session=Json.object(Json.decode(new String(bytes,java.nio.charset.StandardCharsets.UTF_8)));
        session.put("csrf",actor.csrf());session.put("binding",actor.binding());
        response.setContentType("application/json");response.getWriter().write(Json.encode(session));
      } else if(!"HEAD".equals(request.getMethod())) stream.transferTo(response.getOutputStream());
    }
  }
  private HttpRequest.Builder legacyPif(String url,User user) {
    try {
      var uri=java.net.URI.create(url);
      if(!java.util.List.of("http","https").contains(uri.getScheme()) || uri.getHost()==null
          || uri.getUserInfo()!=null || uri.getFragment()!=null)throw new IllegalArgumentException();
      String key=java.nio.file.Files.readString(java.nio.file.Path.of(env.get("PIF_SERVICE_KEY_FILE"))).trim();
      if(!key.matches("[A-Za-z0-9_-]{43,200}"))throw new IllegalArgumentException();
      String actor=java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(
          Json.encode(ServiceChannel.actor(user)).getBytes(java.nio.charset.StandardCharsets.UTF_8));
      return HttpRequest.newBuilder(uri).timeout(java.time.Duration.ofMinutes(120))
          .header(ServiceChannel.KEY,key).header(ServiceChannel.IDENTITY,actor);
    } catch(Exception unavailable){throw new ApiException(503,"PIF private channel is not configured");}
  }
}
