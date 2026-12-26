package com.workbench.security;

import com.workbench.shared.*;
import jakarta.servlet.http.HttpServletResponse;
import java.util.*;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/service-auth")
public class ServiceTokenController {
  private final ServiceTokens tokens;
  private final KubernetesWorkloads workloads;
  public ServiceTokenController(ServiceTokens tokens,KubernetesWorkloads workloads){this.tokens=tokens;this.workloads=workloads;}
  public record Exchange(String audience,List<String> scopes){}
  @PostMapping("/token")
  public Object token(@RequestHeader(name="Authorization",required=false) String authorization,@RequestBody Exchange body,HttpServletResponse response) {
    response.setHeader("Cache-Control","no-store");
    if(authorization==null||!authorization.startsWith("Bearer "))throw new ApiException(401,"Workload token required");
    return tokens.exchange(authorization.substring(7),body.audience(),body.scopes(),workloads);
  }
  @GetMapping("/jwks.json")
  public Object jwks(HttpServletResponse response){response.setHeader("Cache-Control","public, max-age=60");return tokens.publicKeys();}
}
