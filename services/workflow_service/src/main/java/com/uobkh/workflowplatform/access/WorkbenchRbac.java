package com.uobkh.workflowplatform.access;

import com.uobkh.workflowplatform.common.api.ApiException;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Lazy;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/** RBAC remains gateway-owned. No cross-service database queries or caller role headers. */
@Component
@Lazy(false)
public class WorkbenchRbac {
    private final RestClient client;
    private final String keyFile;
    private final String gatewayUrl;
    @org.springframework.beans.factory.annotation.Autowired(required=false)
    private ServiceJwt serviceJwt;
    public WorkbenchRbac(@Value("${workbench-rbac.base-url:}") String url,
            @Value("${execution-recovery.gateway-key-file:}") String keyFile) {
        validateGatewayUrl(url);
        var factory=new JdkClientHttpRequestFactory(HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build());
        factory.setReadTimeout(Duration.ofSeconds(5));
        this.client=RestClient.builder().baseUrl(url).requestFactory(factory).build();
        this.keyFile=keyFile;this.gatewayUrl=url;
    }
    private static void validateGatewayUrl(String url) {
        String message = "WORKBENCH_RBAC_URL must be an absolute HTTP or HTTPS URL with a host and no user info";
        URI origin;
        try {
            origin = URI.create(url);
        } catch (IllegalArgumentException invalid) {
            throw new IllegalStateException(message);
        }
        if (!("http".equalsIgnoreCase(origin.getScheme()) || "https".equalsIgnoreCase(origin.getScheme()))
                || origin.getHost() == null || origin.getRawUserInfo() != null) {
            throw new IllegalStateException(message);
        }
    }
    public record Context(String actor,List<String> roles,List<Map<String,Object>> groups,Map<String,String> requestTypes) {
        public Context {
            requestTypes=requestTypes==null?Map.of():Map.copyOf(requestTypes);
        }
        public Context(String actor,List<String> roles,List<Map<String,Object>> groups) {
            this(actor,roles,groups,Map.of());
        }
        public boolean superadmin(){return roles!=null&&roles.contains("superadmin");}
        public boolean admin(){return roles!=null&&roles.contains("admin");}
    }
    public Context context(String actor){return call(Map.of("action","context","actor",actor),Context.class,null);}
    public Context identity(String token){return call(Map.of("action","identity"),Context.class,token);}
    public record CaseSession(String sessionId,boolean valid,long absoluteExpiresAt){}
    public CaseSession caseSession(String actor,String sessionId){return call(Map.of("action","case-session","actor",actor,"sessionId",sessionId),CaseSession.class,null);}
    public Object groups(String search,int page,int size){return call(Map.of("action","groups","search",search,"page",page,"size",size),Object.class,null);}
    public record Member(String id,String name){}
    public record Group(String id,String name,List<Member> members){}
    public Group group(String id){return call(Map.of("action","group","groupId",id),Group.class,null);}
    public record TaskRole(String code, String label) {}
    public List<TaskRole> taskRoles() {
        return Arrays.stream(call(Map.of("action", "task-roles"), TaskRole[].class, null))
                .filter(role -> !"admin".equals(role.code()) && !"superadmin".equals(role.code()))
                .toList();
    }
    private <T>T call(Object body,Class<T> type,String token){
        try {
            var request=client.post().uri("/api/rbac/internal/workflow");
            if(serviceJwt!=null&&serviceJwt.enabled()) {
                serviceJwt.validateGatewayTarget(java.net.URI.create(gatewayUrl));
                String action=Objects.toString(((Map<?,?>)body).get("action"),"");
                String scope=switch(action){case "identity"->"rbac.identity";case "context","task-roles"->"rbac.context";case "group","groups"->"rbac.groups";case "case-session"->"case-session.verify";default->throw new IllegalArgumentException();};
                request.header(ServiceJwt.HEADER,serviceJwt.authorization("workbench-api",scope));
            } else {
                String key=Files.readString(Path.of(keyFile)).trim();if(key.length()<32)throw new IllegalStateException();
                request.header("X-Workflow-Service-Key",key);
            }
            if(token!=null)request.header("Authorization",token);
            T result=request.body(body).retrieve().body(type);
            if(result==null)throw new IllegalStateException();return result;
        } catch(org.springframework.web.client.RestClientResponseException failure){
            if(failure.getStatusCode().value()==401||failure.getStatusCode().value()==403)
                throw new ApiException(HttpStatus.FORBIDDEN,"WORKBENCH_ACCESS_DENIED","Workbench access is not permitted");
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE,"RBAC_UNAVAILABLE","Workflow RBAC data is unavailable");
        } catch(ApiException failure){throw failure;}
        catch(Exception failure){throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE,"RBAC_UNAVAILABLE","Workflow RBAC data is unavailable");}
    }
}
