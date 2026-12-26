package com.workbench.entra;

import jakarta.servlet.http.*;
import java.util.*;
import org.springframework.web.bind.annotation.*;

/**
 * Private directory lookup for platform services (pif-service), authorised only by the gateway-issued service JWT
 * (audience entra, scope directory.lookup.service). Not reachable with the gateway channel key; see GatewayChannelFilter.
 */
@RestController
public class DirectoryLookupController {
  static final String ROUTE="/internal/directory/users/lookup";
  private final ServiceTokenVerifier verifier;private final DirectoryLookupRepository directory;private final GraphClient graph;
  public DirectoryLookupController(ServiceTokenVerifier verifier,DirectoryLookupRepository directory,GraphClient graph){
    this.verifier=verifier;this.directory=directory;this.graph=graph;
  }

  @PostMapping(ROUTE)
  public Map<String,Object> lookup(@RequestBody(required=false) String raw,HttpServletRequest request,HttpServletResponse response) {
    // Authenticate before reading the body, so unauthenticated callers learn nothing about input handling.
    verifier.verifyDirectoryLookup(request.getHeader(ServiceTokenVerifier.HEADER));
    response.setHeader("Cache-Control","no-store");
    String email=email(raw);
    if(email.length()>320||!email.matches("[^\\s@]+@[^\\s@]+"))throw new Settings.Failure(400,"INVALID_EMAIL");
    var result=new LinkedHashMap<String,Object>();
    var found=directory.lookup(graph.tenant(),email);
    result.put("found",found.isPresent());
    found.ifPresent(user->{
      result.put("entraObjectId",user.entraObjectId());result.put("name",user.name());result.put("email",user.email());
      result.put("userPrincipalName",user.userPrincipalName());result.put("status",user.status());
      if(user.reason()!=null)result.put("reason",user.reason());
    });
    return result;
  }

  private static String email(String raw) {
    if(raw==null||raw.length()>4096)return "";
    try {
      return GraphClient.JSON.readTree(raw).path("email") instanceof com.fasterxml.jackson.databind.node.TextNode text?text.asText().trim():"";
    } catch(Exception unreadable){return "";}
  }
}
