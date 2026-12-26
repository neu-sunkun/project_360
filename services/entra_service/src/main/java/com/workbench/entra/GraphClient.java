package com.workbench.entra;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nimbusds.jwt.SignedJWT;
import java.net.*;
import java.net.http.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import org.springframework.security.oauth2.client.endpoint.*;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.core.*;
import org.springframework.security.oauth2.core.endpoint.OAuth2AccessTokenResponse;
import org.springframework.stereotype.Component;

/** Fixed Microsoft endpoints, bounded requests, validated paging; no credentials or payload logging. */
@Component
public class GraphClient {
  static final ObjectMapper JSON=new ObjectMapper();
  static final String USER_FIELDS="id,displayName,userPrincipalName,mail,accountEnabled";
  static final String GROUP_FIELDS="id,displayName,description,securityEnabled,mailEnabled,groupTypes,visibility";
  private final Settings settings;
  private final HttpClient http=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).followRedirects(HttpClient.Redirect.NEVER).build();
  private OAuth2AccessTokenResponse token;
  public GraphClient(Settings settings){this.settings=settings;}
  String tenant(){return UUID.fromString(settings.get("ENTRA_GRAPH_TENANT_ID","")).toString();}
  synchronized OAuth2AccessTokenResponse token() {
    if(token!=null&&token.getAccessToken().getExpiresAt().isAfter(Instant.now().plusSeconds(60)))return token;
    try {
      var registration=ClientRegistration.withRegistrationId("graph-worker").clientId(settings.get("ENTRA_GRAPH_CLIENT_ID",""))
        .clientSecret(Settings.secret(settings.get("ENTRA_GRAPH_CLIENT_SECRET_FILE","")))
        .clientAuthenticationMethod(ClientAuthenticationMethod.CLIENT_SECRET_POST).authorizationGrantType(AuthorizationGrantType.CLIENT_CREDENTIALS)
        .tokenUri("https://login.microsoftonline.com/"+tenant()+"/oauth2/v2.0/token").scope("https://graph.microsoft.com/.default").build();
      var tokens=new RestClientClientCredentialsTokenResponseClient();tokens.setRestClient(OAuthTransport.create());
      token=tokens.getTokenResponse(new OAuth2ClientCredentialsGrantRequest(registration));
      return token;
    }catch(Exception error){throw new Settings.Failure(503,"GRAPH_AUTHENTICATION_UNAVAILABLE");}
  }
  String actor() {
    try {
      // Audit attribution only; token was received directly from the fixed TLS Microsoft token endpoint.
      var claims=SignedJWT.parse(token().getAccessToken().getTokenValue()).getJWTClaimsSet();
      if(!tenant().equalsIgnoreCase(claims.getStringClaim("tid")))throw new IllegalArgumentException();
      return UUID.fromString(claims.getStringClaim("oid")).toString();
    }catch(Exception error){throw new Settings.Failure(503,"GRAPH_AUDIT_IDENTITY_UNAVAILABLE");}
  }
  Map<String,Object> request(String method,String url,Map<String,Object> body) {
    URI uri=allowed(url);
    try {
      var builder=HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(30))
        .header("Authorization","Bearer "+token().getAccessToken().getTokenValue()).header("ConsistencyLevel","eventual");
      if(body==null)builder.method(method,HttpRequest.BodyPublishers.noBody());
      else builder.header("Content-Type","application/json").method(method,HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(body)));
      var response=http.send(builder.build(),HttpResponse.BodyHandlers.ofInputStream());
      try(var input=response.body()) {
        byte[] bytes=input.readNBytes(5_000_001);
        if(bytes.length>5_000_000)throw new Settings.Failure(502,"GRAPH_PAGE_TOO_LARGE");
        if(response.statusCode()<200||response.statusCode()>299) {
          if(response.statusCode()==401)synchronized(this){token=null;}
          if(response.statusCode()==410 || (response.statusCode()==400 && new String(bytes,java.nio.charset.StandardCharsets.UTF_8).contains("syncStateNotFound")))
            throw new Settings.Failure(409,"DELTA_CHECKPOINT_EXPIRED");
          throw new Settings.Failure(503,"GRAPH_HTTP_"+response.statusCode());
        }
        if(bytes.length==0)return Map.of();
        return JSON.readValue(bytes,new TypeReference<Map<String,Object>>(){});
      }
    }catch(Settings.Failure failure){throw failure;}
    catch(Exception error){throw new Settings.Failure(503,"GRAPH_TRANSPORT_UNAVAILABLE");}
  }
  static URI allowed(String url) {
    URI uri=URI.create(url);
    if(!"https".equals(uri.getScheme())||!"graph.microsoft.com".equals(uri.getHost())||uri.getPort()!=-1
        ||uri.getUserInfo()!=null||uri.getFragment()!=null||!uri.getPath().matches("/v1\\.0/(?:users|groups)(?:/delta(?:\\(\\))?/?|/[a-fA-F0-9-]{36}(?:/members/microsoft\\.graph\\.(?:user|group))?)?|/v1\\.0/subscriptions(?:/[a-fA-F0-9-]{36})?"))
      throw new Settings.Failure(502,"GRAPH_LINK_REJECTED");
    return uri;
  }
  record Collection(List<Map<String,Object>> rows,String deltaLink) {}
  Collection pages(String initial,String kind,boolean delta) {
    List<Map<String,Object>> rows=new ArrayList<>();Set<String> seen=new HashSet<>();String next=initial;String checkpoint=null;Number expectedCount=null;
    String expectedPath=allowed(initial).getPath().replace("()","").replaceAll("/+$","");
    int limit=kind.equals("users")||expectedPath.contains("/members/")?200000:50000;
    long deadline=System.nanoTime()+600_000_000_000L;
    while(next!=null) {
      if(System.nanoTime()>=deadline)throw new Settings.Failure(503,"GRAPH_COLLECTION_TIMEOUT");
      if(seen.size()>=1000||!seen.add(next))throw new Settings.Failure(502,"GRAPH_PAGING_LIMIT");
      URI link=allowed(next);
      if(!link.getPath().replace("()","").replaceAll("/+$","").equals(expectedPath)||!link.getPath().startsWith("/v1.0/"+kind))throw new Settings.Failure(502,"GRAPH_LINK_REJECTED");
      var page=request("GET",next,null);
      if(page.get("@odata.count") instanceof Number count)expectedCount=count;
      if(!(page.get("value") instanceof List<?> values))throw new Settings.Failure(502,"GRAPH_COLLECTION_INVALID");
      for(Object raw:values) {
        if(!(raw instanceof Map<?,?>))throw new Settings.Failure(502,"GRAPH_OBJECT_INVALID");
        var item=(Map<String,Object>)raw;UUID.fromString(String.valueOf(item.get("id")));rows.add(item);
        if(rows.size()>limit)throw new Settings.Failure(502,"GRAPH_OBJECT_LIMIT");
      }
      next=page.get("@odata.nextLink")==null?null:String.valueOf(page.get("@odata.nextLink"));
      if(page.get("@odata.deltaLink")!=null)checkpoint=String.valueOf(page.get("@odata.deltaLink"));
      if(next!=null && checkpoint!=null)throw new Settings.Failure(502,"GRAPH_CHECKPOINT_INVALID");
    }
    if(delta&&checkpoint==null)throw new Settings.Failure(502,"GRAPH_CHECKPOINT_MISSING");
    if(checkpoint!=null)allowed(checkpoint);
    if(!delta) {
      rows=merge(rows);
      if(expectedCount!=null&&expectedCount.longValue()!=rows.size())throw new Settings.Failure(409,"MEMBERSHIP_COUNT_CHANGED_RETRY");
    }
    return new Collection(List.copyOf(rows),checkpoint);
  }
  record Snapshot(List<Map<String,Object>> users,List<Map<String,Object>> groups,List<Map<String,Object>> memberships,
      String usersLink,String groupsLink,boolean usersBaseline,boolean groupsBaseline,String actor,Instant started) {}
  Snapshot snapshot(String usersLink,String groupsLink) {
    Instant started=Instant.now();boolean ub=usersLink==null,gb=groupsLink==null;
    var users=delta(usersLink,"users",USER_FIELDS);var groups=delta(groupsLink,"groups",GROUP_FIELDS+",members");
    ub=ub||usersLink!=null&&users.reset;gb=gb||groupsLink!=null&&groups.reset;
    var normalizedUsers=merge(users.collection.rows());var changedGroups=merge(groups.collection.rows());
    if(ub&&normalizedUsers.isEmpty())throw new Settings.Failure(409,"EMPTY_DIRECTORY_REQUIRES_REVIEW");
    List<Map<String,Object>> refreshedGroups=Collections.synchronizedList(new ArrayList<>());
    List<Map<String,Object>> memberships=Collections.synchronizedList(new ArrayList<>());
    var permits=new Semaphore(4);
    var executor=Executors.newVirtualThreadPerTaskExecutor();
    try {
      List<Future<?>> tasks=new ArrayList<>();
      for(var group:changedGroups) tasks.add(executor.submit(()-> {
        boolean acquired=false;
        try {
          permits.acquire();acquired=true;
          if(Instant.now().isAfter(started.plusSeconds(720)))throw new Settings.Failure(503,"DIRECTORY_REFRESH_TIMEOUT");
          String id=UUID.fromString(String.valueOf(group.get("id"))).toString();
          if(group.containsKey("@removed")){refreshedGroups.add(group);return;}
          var current=request("GET","https://graph.microsoft.com/v1.0/groups/"+id+"?$select="+GROUP_FIELDS,null);
          if("HiddenMembership".equals(current.get("visibility"))) {
            var roles=SignedJWT.parse(token().getAccessToken().getTokenValue()).getJWTClaimsSet().getStringListClaim("roles");
            if(roles==null||!roles.contains("Member.Read.Hidden"))throw new Settings.Failure(403,"HIDDEN_MEMBERSHIP_PERMISSION_REQUIRED");
          }
          refreshedGroups.add(current);
          var members=pages("https://graph.microsoft.com/v1.0/groups/"+id+"/members/microsoft.graph.user?$select=id&$top=999&$count=true","groups",false);
          for(var member:members.rows())memberships.add(Map.of("groupId",id,"userId",member.get("id")));
          if(memberships.size()>2_000_000)throw new Settings.Failure(502,"MEMBERSHIP_LIMIT");
        }catch(Settings.Failure failure){throw failure;}
        catch(Exception failure){throw new Settings.Failure(503,"GROUP_REFRESH_FAILED");}
        finally{if(acquired)permits.release();}
      }));
      for(var task:tasks)task.get(12,TimeUnit.MINUTES);
    }catch(Exception failure){
      Throwable cause=failure instanceof ExecutionException?failure.getCause():failure;
      if(cause instanceof Settings.Failure known)throw known;
      throw new Settings.Failure(503,"DIRECTORY_REFRESH_FAILED");
    }finally{executor.shutdownNow();}
    return new Snapshot(normalizedUsers,List.copyOf(refreshedGroups),List.copyOf(memberships),users.collection.deltaLink(),groups.collection.deltaLink(),ub,gb,actor(),started);
  }
  private record Delta(Collection collection,boolean reset) {}
  private Delta delta(String link,String resource,String fields) {
    String baseline=baselineUrl(resource,fields);
    try{return new Delta(pages(link==null?baseline:link,resource,true),false);}
    catch(Settings.Failure failure){if(!failure.code.equals("DELTA_CHECKPOINT_EXPIRED"))throw failure;return new Delta(pages(baseline,resource,true),true);}
  }
  static String baselineUrl(String resource,String fields) {
    return "https://graph.microsoft.com/v1.0/"+resource+"/delta?$select="+fields+(resource.equals("groups")?",members":"");
  }
  static List<Map<String,Object>> merge(List<Map<String,Object>> rows) {
    var result=new LinkedHashMap<String,Map<String,Object>>();
    for(var row:rows) {
      String id=UUID.fromString(String.valueOf(row.get("id"))).toString();
      var normalized=new LinkedHashMap<>(row);normalized.put("id",id);
      if(row.containsKey("@removed"))result.put(id,normalized);
      else {var current=result.computeIfAbsent(id,k->new LinkedHashMap<>());current.remove("@removed");current.putAll(normalized);}
    }
    return List.copyOf(result.values());
  }
}
