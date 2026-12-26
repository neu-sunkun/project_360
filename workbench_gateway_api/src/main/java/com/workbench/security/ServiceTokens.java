package com.workbench.security;

import com.nimbusds.jose.*;
import com.nimbusds.jose.crypto.*;
import com.nimbusds.jose.jwk.*;
import com.nimbusds.jwt.*;
import com.workbench.shared.*;
import java.net.URI;
import java.nio.file.*;
import java.time.Instant;
import java.util.*;
import java.util.function.Function;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.*;

/** Dedicated service credentials. Never accepted as Entra user credentials. */
@Component
public class ServiceTokens {
  public static final String HEADER = "X-Service-Authorization";
  public static final JOSEObjectType TYPE = new JOSEObjectType("workbench-service+jwt");
  private static final Set<String> RESERVED_WORKLOAD_SCOPES = Set.of(
      "notification.gateway", "notification.send", "notification.read");
  private final Env env;
  private final ServiceTransport transport;
  private final ECKey signing;
  private final Map<String,Object> clients;
  private final List<ECKey> verification;

  public ServiceTokens(Env env) {
    this.env=env;
    String mode=env.get("SERVICE_AUTH_MODE","shared-key");
    if(!List.of("shared-key","jwt").contains(mode))throw new IllegalStateException("Invalid service authentication mode");
    if(!mode.equals("jwt")){transport=null;signing=null;clients=Map.of();verification=List.of();return;}
    transport=new ServiceTransport(env.get("SERVICE_JWT_TRANSPORT","tls"),env::get);
    try {
      if(env.get("SERVICE_JWT_ISSUER").isBlank()||env.flag("BYPASS_AUTH"))throw new IllegalArgumentException();
      signing=ECKey.parse(Files.readString(Path.of(env.get("SERVICE_JWT_SIGNING_KEY_FILE"))));
      if(!signing.isPrivate()||!Curve.P_256.equals(signing.getCurve())||signing.getKeyID()==null)throw new IllegalArgumentException();
      clients=Json.object(Json.decode(Files.readString(Path.of(env.get("SERVICE_JWT_CLIENTS_FILE")))));
      if(clients.size()>100)throw new IllegalArgumentException();
      Set<String> names=new HashSet<>();
      for(var entry:clients.entrySet()) {
        if(!entry.getKey().matches("system:serviceaccount:[a-z0-9-]+:[a-z0-9-]+"))throw new IllegalArgumentException();
        var policy=Json.object(entry.getValue());
        String service = Json.text(policy.get("service"));
        if ("workbench-api".equals(service) || !service.matches("[a-z][a-z0-9-]{0,62}") || !names.add(service))
          throw new IllegalArgumentException();
        var grants=Json.object(policy.get("grants"));
        if(grants.isEmpty()||grants.size()>20)throw new IllegalArgumentException();
        for(var grant:grants.entrySet()) {
          if(!grant.getKey().matches("[a-z][a-z0-9-]{0,62}"))throw new IllegalArgumentException();
          var scopes=Json.array(grant.getValue());
          if (scopes.isEmpty() || scopes.size() > 20 || scopes.stream().map(Json::text)
              .anyMatch(scope -> RESERVED_WORKLOAD_SCOPES.contains(scope) || !scope.matches("[a-z][a-z0-9.-]{0,79}")))
            throw new IllegalArgumentException();
        }
      }
      var keys=new ArrayList<ECKey>();keys.add(signing.toPublicJWK());
      if(!env.get("SERVICE_JWT_PREVIOUS_KEYS_FILE").isBlank()) {
        for(JWK key:JWKSet.parse(Files.readString(Path.of(env.get("SERVICE_JWT_PREVIOUS_KEYS_FILE")))).getKeys()) {
          if(!(key instanceof ECKey ec)||ec.isPrivate()||!Curve.P_256.equals(ec.getCurve())||ec.getKeyID()==null)throw new IllegalArgumentException();
          keys.add(ec);
        }
      }
      if(keys.size()>4||keys.stream().map(ECKey::getKeyID).distinct().count()!=keys.size())throw new IllegalArgumentException();
      verification=List.copyOf(keys);
    } catch(Exception invalid){throw new IllegalStateException("Service JWT configuration invalid");}
  }
  public boolean enabled(){return env.get("SERVICE_AUTH_MODE","shared-key").equals("jwt");}
  public void requireTransport(java.net.URI target) {
    if(!enabled()||!transport.allows(target))
      throw new ApiException(503,"Protected service transport must be configured");
  }
  public Map<String,Object> publicKeys(){requireEnabled();return new JWKSet(new ArrayList<JWK>(verification)).toJSONObject();}
  private void requireEnabled(){if(!enabled())throw new ApiException(503,"Service JWT authentication is not enabled");}

  public Map<String,Object> exchange(String workload,String audience,List<String> scopes,KubernetesWorkloads workloads) {
    requireEnabled();
    if(audience==null||!audience.matches("[a-z][a-z0-9-]{0,62}")||scopes==null||scopes.isEmpty()||scopes.size()>20
        ||scopes.stream().anyMatch(s->s==null||!s.matches("[a-z][a-z0-9.-]{0,79}"))||scopes.stream().distinct().count()!=scopes.size())throw ApiException.bad("Invalid service token request");
    var identity=workloads.review(workload);
    var policy=Json.object(clients.get(identity.subject()));
    if(policy.isEmpty()||!Json.array(Json.object(policy.get("grants")).get(audience)).containsAll(scopes))throw new ApiException(403,"Workload permission denied");
    String service=Json.text(policy.get("service"));
    String token=issue(service,audience,scopes,Map.of("workload",identity.subject(),"pod_uid",identity.podUid()));
    return Json.map("access_token",token,"token_type","Bearer","expires_in",60,"scope",String.join(" ",scopes));
  }

  public String issue(String subject,String audience,List<String> scopes,Map<String,Object> binding) {
    requireEnabled();
    try {
      Instant now=Instant.now();
      var claims=new JWTClaimsSet.Builder().issuer(env.get("SERVICE_JWT_ISSUER")).subject(subject).audience(audience)
          .issueTime(Date.from(now)).notBeforeTime(Date.from(now)).expirationTime(Date.from(now.plusSeconds(60)))
          .jwtID(UUID.randomUUID().toString()).claim("scope",String.join(" ",scopes));
      binding.forEach(claims::claim);
      var jwt=new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.ES256).type(TYPE).keyID(signing.getKeyID()).build(),claims.build());
      jwt.sign(new ECDSASigner(signing));return jwt.serialize();
    } catch(Exception unavailable){throw new ApiException(503,"Service token signing unavailable");}
  }

  public JWTClaimsSet verify(String header,String audience,String scope) {
    requireEnabled();
    try {
      if(header==null||!header.startsWith("Bearer ")||header.length()>16384)throw new IllegalArgumentException();
      var jwt=SignedJWT.parse(header.substring(7));var h=jwt.getHeader();
      if(!JWSAlgorithm.ES256.equals(h.getAlgorithm())||!TYPE.equals(h.getType())||h.getJWKURL()!=null||h.getJWK()!=null||h.getX509CertURL()!=null||h.getCriticalParams()!=null)throw new IllegalArgumentException();
      var key=verification.stream().filter(k->k.getKeyID().equals(h.getKeyID())).findFirst().orElseThrow();
      if(!jwt.verify(new ECDSAVerifier(key)))throw new IllegalArgumentException();
      var c=jwt.getJWTClaimsSet();Instant now=Instant.now();
      if(!env.get("SERVICE_JWT_ISSUER").equals(c.getIssuer())||!List.of(audience).equals(c.getAudience())
          ||c.getIssueTime()==null||c.getNotBeforeTime()==null||c.getExpirationTime()==null||c.getJWTID()==null
          ||c.getExpirationTime().toInstant().isAfter(c.getIssueTime().toInstant().plusSeconds(60))
          ||!c.getExpirationTime().toInstant().isAfter(now)||c.getNotBeforeTime().toInstant().isAfter(now.plusSeconds(5))
          ||c.getIssueTime().toInstant().isAfter(now.plusSeconds(5))
          ||!Arrays.asList(c.getStringClaim("scope").split(" ")).contains(scope))throw new IllegalArgumentException();
      var policy=Json.object(clients.get(c.getStringClaim("workload")));
      if(!c.getSubject().equals(Json.text(policy.get("service")))||!Json.array(Json.object(policy.get("grants")).get(audience)).contains(scope))throw new IllegalArgumentException();
      return c;
    } catch(Exception invalid){throw new ApiException(403,"Valid service credential and permission required");}
  }
  public void requireRequest(String scope) {
    var context=RequestContextHolder.getRequestAttributes();
    String header=context instanceof ServletRequestAttributes web?web.getRequest().getHeader(HEADER):null;
    verify(header,"workbench-api",scope);
  }
}

/** Explicit development exception. Never changes JWT verification or Kubernetes API TLS. */
final class ServiceTransport {
    static final String HTTP_TEST = "insecure-http-test";
    private final String mode;
    private final Set<String> origins;

    ServiceTransport(String mode, Function<String,String> settings) {
        if (!List.of("tls", "mesh", HTTP_TEST).contains(mode))
            throw new IllegalStateException("Invalid service transport");
        this.mode = mode;
        if (!HTTP_TEST.equals(mode)) {
            origins = Set.of();
            return;
        }
        if (!"dev".equals(settings.apply("SERVICE_AUTH_HTTP_TEST_NAMESPACE")))
            throw new IllegalStateException("HTTP testing requires namespace dev");
        try {
            var allowed = new HashSet<String>();
            for (String entry : settings.apply("SERVICE_AUTH_HTTP_TEST_ALLOWED_ORIGINS").split(",", -1)) {
                URI origin = URI.create(entry.trim());
                if (!valid(origin) || !"http".equals(origin.getScheme()) || origin.getPort() < 1
                        || origin.getQuery() != null || !origin.getPath().isEmpty())
                    throw new IllegalArgumentException();
                allowed.add(origin(origin));
            }
            if (allowed.isEmpty() || allowed.size() > 10) throw new IllegalArgumentException();
            origins = Set.copyOf(allowed);
        } catch (Exception invalid) {
            throw new IllegalStateException("HTTP testing requires exact HTTP origins");
        }
        System.getLogger(ServiceTransport.class.getName()).log(System.Logger.Level.WARNING,
                "INSECURE HTTP TEST MODE: service/workload/user tokens and JWKS are not protected in transit; remains active until explicitly disabled");
    }
    boolean allows(URI uri) {
        if (!valid(uri)) return false;
        if ("https".equals(uri.getScheme())) return true;
        return "http".equals(uri.getScheme())
                && ("mesh".equals(mode) || HTTP_TEST.equals(mode) && origins.contains(origin(uri)));
    }
    private static boolean valid(URI uri) {
        return uri.getHost() != null && !uri.getHost().contains("*") && uri.getUserInfo() == null
                && uri.getFragment() == null && uri.getPort() <= 65535;
    }
    private static String origin(URI uri) {
        return uri.getScheme() + "://" + uri.getHost().toLowerCase(Locale.ROOT)
                + (uri.getPort() == -1 ? "" : ":" + uri.getPort());
    }
}
