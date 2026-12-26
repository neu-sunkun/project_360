package com.uobkh.caseapi.live;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.http.*;
import java.nio.file.*;
import java.time.Duration;
import java.util.Map;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

/** Reuses the existing Case-to-gateway private trust and network; no browser credentials. */
@Component
public class CaseResultPublisher {
    private final Environment env;
    private final ObjectMapper json;
    @org.springframework.beans.factory.annotation.Autowired(required=false)
    private com.uobkh.caseapi.access.ServiceJwt serviceJwt;
    private final HttpClient http=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3))
            .followRedirects(HttpClient.Redirect.NEVER).build();
    public CaseResultPublisher(Environment env,ObjectMapper json) {this.env=env;this.json=json;}
    public void publish(Map<String,Object> event) throws Exception {
        boolean jwt=serviceJwt!=null&&serviceJwt.enabled();
        String credential;
        if(jwt)credential=serviceJwt.authorization("workbench-api","case-results.publish");
        else {
            credential=Files.readString(Path.of(env.getRequiredProperty("execution-recovery.gateway-key-file"))).trim();
            if(credential.length()<32)throw new IllegalStateException("CASE_RESULT_CREDENTIAL_UNAVAILABLE");
        }
        URI target=URI.create(env.getRequiredProperty("workbench-rbac.base-url").replaceAll("/+$","")
                +"/api/notifications/internal/case-results");
        if(jwt)serviceJwt.validateGatewayTarget(target);
        if(!java.util.List.of("http","https").contains(target.getScheme())||target.getHost()==null||target.getUserInfo()!=null)
            throw new IllegalStateException("CASE_RESULT_GATEWAY_UNAVAILABLE");
        var request=HttpRequest.newBuilder(target).timeout(Duration.ofSeconds(10))
                .header(jwt?com.uobkh.caseapi.access.ServiceJwt.HEADER:"X-Workflow-Service-Key",credential).header("Content-Type","application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(event))).build();
        var response=http.send(request,HttpResponse.BodyHandlers.discarding());
        if(response.statusCode()!=200&&response.statusCode()!=201)throw new IllegalStateException("CASE_RESULT_INTAKE_UNAVAILABLE");
    }
}
