package com.workbench.entra;

import com.nimbusds.jose.*;
import com.nimbusds.jose.crypto.ECDSAVerifier;
import com.nimbusds.jose.jwk.*;
import com.nimbusds.jwt.*;
import java.net.URI;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.*;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

/**
 * Verifies platform service JWTs minted by the Workbench gateway (/api/service-auth/token) against the gateway JWKS
 * (/api/service-auth/jwks.json). Ported from mastersearch_service. Never accepts the gateway channel key or a user
 * token. Unconfigured or invalid settings fail closed (503) for the lookup route only; login and sync are unaffected.
 */
@Component
public class ServiceTokenVerifier {
  public static final String HEADER="X-Service-Authorization";
  public static final String LOOKUP_AUDIENCE="entra",LOOKUP_SCOPE="directory.lookup.service";
  static final JOSEObjectType TYPE=new JOSEObjectType("workbench-service+jwt");
  private static final System.Logger LOG=System.getLogger(ServiceTokenVerifier.class.getName());

  private final String issuer,lookupService,lookupWorkload;
  private final URI jwks;
  private final HttpClient http=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3))
    .followRedirects(HttpClient.Redirect.NEVER).build();
  private List<ECKey> keys=List.of();
  private Instant refreshAt=Instant.EPOCH,lastRefresh=Instant.EPOCH;
  private boolean lastRefreshFailed;

  public ServiceTokenVerifier(Environment env) {
    String issuer=get(env,"SERVICE_AUTH_ISSUER"),gateway=get(env,"SERVICE_AUTH_GATEWAY_URL");
    String service=get(env,"DIRECTORY_LOOKUP_CALLER_SERVICE"),workload=get(env,"DIRECTORY_LOOKUP_CALLER_WORKLOAD");
    URI jwks=null;
    if(!issuer.isBlank()||!gateway.isBlank()) {
      try {
        if(issuer.isBlank()||issuer.length()>200||!service.matches("[a-z][a-z0-9-]{0,62}")
            ||!workload.matches("system:serviceaccount:[a-z0-9-]+:[a-z0-9-]+"))
          throw new IllegalStateException("Incomplete service authentication settings");
        var transport=new ServiceTransport(get(env,"SERVICE_AUTH_TRANSPORT").isBlank()?"tls":get(env,"SERVICE_AUTH_TRANSPORT"),key->get(env,key));
        URI uri=URI.create(gateway.replaceAll("/+$","")+"/api/service-auth/jwks.json");
        if(uri.getHost()==null||uri.getUserInfo()!=null||uri.getQuery()!=null||uri.getFragment()!=null||!transport.allows(uri))
          throw new IllegalStateException("Service authentication requires an allowed service transport");
        jwks=uri;
      } catch(Exception invalid) {
        LOG.log(System.Logger.Level.WARNING,"Service JWT verification disabled; directory lookup fails closed: "+invalid.getMessage());
        jwks=null;
      }
    }
    this.jwks=jwks;
    this.issuer=jwks==null?"":issuer;
    this.lookupService=jwks==null?"":service;
    this.lookupWorkload=jwks==null?"":workload;
  }
  private static String get(Environment env,String key){return env.getProperty(key,"").trim();}

  public boolean configured(){return jwks!=null;}

  /** The directory lookup caller: audience entra, scope directory.lookup.service, the configured workload. */
  public String verifyDirectoryLookup(String header) {
    var claims=verify(header,LOOKUP_AUDIENCE,LOOKUP_SCOPE,lookupService);
    try {
      if(!lookupWorkload.equals(claims.getStringClaim("workload")))throw new IllegalArgumentException();
    } catch(Exception invalid){throw rejected();}
    return lookupService;
  }

  JWTClaimsSet verify(String header,String audience,String scope,String subject) {
    if(!configured())throw new Settings.Failure(503,"SERVICE_AUTH_NOT_CONFIGURED");
    try {
      if(header==null||!header.startsWith("Bearer ")||header.length()>16384)throw new IllegalArgumentException();
      var jwt=SignedJWT.parse(header.substring(7));
      var h=jwt.getHeader();
      if(!JWSAlgorithm.ES256.equals(h.getAlgorithm())||!TYPE.equals(h.getType())||h.getJWKURL()!=null
          ||h.getJWK()!=null||h.getX509CertURL()!=null||h.getCriticalParams()!=null)throw new IllegalArgumentException();
      if(!jwt.verify(new ECDSAVerifier(key(h.getKeyID()))))throw new IllegalArgumentException();
      var c=jwt.getJWTClaimsSet();
      Instant now=Instant.now();
      String scopes=c.getStringClaim("scope");
      if(!issuer.equals(c.getIssuer())||subject==null||subject.isBlank()||!subject.equals(c.getSubject())
          ||!List.of(audience).equals(c.getAudience())
          ||c.getIssueTime()==null||c.getNotBeforeTime()==null||c.getExpirationTime()==null||c.getJWTID()==null
          ||!c.getExpirationTime().toInstant().isAfter(c.getIssueTime().toInstant())
          ||c.getExpirationTime().toInstant().isAfter(c.getIssueTime().toInstant().plusSeconds(60))
          ||!c.getExpirationTime().toInstant().isAfter(now)||c.getNotBeforeTime().toInstant().isAfter(now.plusSeconds(5))
          ||c.getIssueTime().toInstant().isAfter(now.plusSeconds(5))
          ||scopes==null||!Arrays.asList(scopes.split(" ")).contains(scope))throw new IllegalArgumentException();
      return c;
    } catch(Settings.Failure known){throw known;}
    catch(Exception invalid){throw rejected();}
  }

  private static Settings.Failure rejected(){return new Settings.Failure(401,"SERVICE_CREDENTIAL_REQUIRED");}
  private static Settings.Failure unavailable(){return new Settings.Failure(503,"SERVICE_AUTH_UNAVAILABLE");}

  private synchronized ECKey key(String kid) {
    Instant now=Instant.now();
    var found=keys.stream().filter(k->Objects.equals(kid,k.getKeyID())).findFirst();
    if(now.isBefore(refreshAt)&&found.isPresent())return found.get();
    if(now.isBefore(lastRefresh.plusSeconds(5))) {
      // Refresh is rate limited; an unknown key after a successful refresh is the caller's fault.
      if(lastRefreshFailed)throw unavailable();
      throw rejected();
    }
    lastRefresh=now;
    lastRefreshFailed=true;
    List<ECKey> next=new ArrayList<>();
    try {
      var response=http.send(HttpRequest.newBuilder(jwks).timeout(Duration.ofSeconds(5)).GET().build(),
        HttpResponse.BodyHandlers.ofInputStream());
      byte[] bytes;
      try(var input=response.body()){bytes=input.readNBytes(32769);}
      if(response.statusCode()!=200||bytes.length>32768)throw new IllegalStateException();
      var parsed=JWKSet.parse(new String(bytes,StandardCharsets.UTF_8)).getKeys();
      if(parsed.isEmpty()||parsed.size()>4)throw new IllegalStateException();
      for(var candidate:parsed) {
        if(!(candidate instanceof ECKey ec)||ec.isPrivate()||!Curve.P_256.equals(ec.getCurve())||ec.getKeyID()==null)
          throw new IllegalStateException();
        next.add(ec);
      }
      if(next.stream().map(ECKey::getKeyID).distinct().count()!=next.size())throw new IllegalStateException();
    } catch(InterruptedException interrupted) {
      Thread.currentThread().interrupt();
      throw unavailable();
    } catch(Exception failure){throw unavailable();}
    keys=List.copyOf(next);
    refreshAt=now.plusSeconds(60);
    lastRefreshFailed=false;
    return keys.stream().filter(k->k.getKeyID().equals(kid)).findFirst().orElseThrow(ServiceTokenVerifier::rejected);
  }
}
