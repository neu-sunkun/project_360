package com.workbench.notification;

import com.workbench.shared.*;
import jakarta.servlet.http.HttpServletRequest;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

/** Private Case API producer intake; never accepts browser-selected recipients. */
@RestController
public class CaseResultController {
    private final Env env;
    private final Notifications notifications;
    @org.springframework.beans.factory.annotation.Autowired(required=false)
    com.workbench.security.ServiceTokens serviceTokens;
    public CaseResultController(Env env,Notifications notifications) {this.env=env;this.notifications=notifications;}
    @PostMapping("/api/notifications/internal/case-results")
    public ResponseEntity<?> receive(@RequestBody Map<String,Object> body,HttpServletRequest request) {
        requireKey(request.getHeader("X-Workflow-Service-Key"));
        return accept(body);
    }
    void requireKey(String supplied) {
        if("jwt".equals(env.get("SERVICE_AUTH_MODE","shared-key"))) {
            if(serviceTokens==null)throw new ApiException(503,"Service authentication unavailable");
            serviceTokens.requireRequest("case-results.publish");return;
        }
        String expected;
        try {expected=Files.readString(Path.of(env.get("EXECUTION_RECOVERY_GATEWAY_KEY_FILE"))).trim();
            if(expected.length()<32)throw new IllegalStateException();}
        catch(Exception unavailable) {throw new ApiException(503,"Case result intake is not configured");}
        if(supplied==null||!MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8),supplied.getBytes(StandardCharsets.UTF_8)))
            throw new ApiException(401,"Service credential required");
    }
    ResponseEntity<?> accept(Map<String,Object> body) {
        String event=Json.text(body.get("eventId")),id=Json.text(body.get("caseId")),creator=Json.text(body.get("creatorId"));
        try {if(!UUID.fromString(event).toString().equalsIgnoreCase(event))throw new IllegalArgumentException();}
        catch(Exception invalid){throw ApiException.bad("Invalid case result event");}
        if(!(body.get("caseId") instanceof String)||!id.matches("[1-9][0-9]{0,18}")||new BigInteger(id).compareTo(BigInteger.valueOf(Long.MAX_VALUE))>0)
            throw ApiException.bad("Invalid case result case ID");
        String label=Map.of("APPROVED","Approved","REJECTED","Rejected","COMPLETED","Completed","CANCELLED","Cancelled").get(Json.text(body.get("status")));
        if(label==null)throw ApiException.bad("Invalid case result status");
        Map<String,Object> recipient;
        if(creator.matches("(?i)entra-[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}-[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}")) {
            if(env.get("ENTRA_TENANT_ID").isBlank()||!env.get("ENTRA_TENANT_ID").equalsIgnoreCase(creator.substring(6,42)))
                throw ApiException.bad("Invalid case result recipient tenant");
            recipient=Json.map("provider","entra","oid",creator.substring(43).toLowerCase(Locale.ROOT));
        } else if(creator.matches("keycloak:[A-Za-z0-9._:@-]{1,128}")) {
            recipient=Json.map("provider","keycloak","oid",creator.substring(9));
        } else throw ApiException.bad("Case creator identity cannot receive notifications");
        String number=Notifications.bounded(body.get("caseNumber"),"caseNumber",32);
        var normalized=notifications.normalize(Json.map("recipient",recipient,"source","cases","eventType","case-result",
                "eventId","case-result:"+event.toLowerCase(Locale.ROOT),"title","Case "+label.toLowerCase(Locale.ROOT)+": "+number,
                "preview","Your case status is now "+label+". View the case for details.","targetPath","/workflow/cases/"+id));
        int created=notifications.cases(List.of(normalized));
        return ResponseEntity.status(created>0?201:200).body(Json.map("acceptedCount",1,"createdCount",created));
    }
}
