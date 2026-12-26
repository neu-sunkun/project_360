package com.uobkh.caseapi.access;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.nimbusds.jose.*;
import com.nimbusds.jose.crypto.ECDSAVerifier;
import com.nimbusds.jose.jwk.*;
import com.nimbusds.jwt.*;
import java.net.URI;
import java.net.http.*;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.*;
import java.util.*;
import java.util.function.Function;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.*;
import jakarta.servlet.http.HttpServletRequest;

/** Same wire contract in both independently deployable backends. No user-token substitution. */
@Component
public class ServiceJwt {
    public static final String HEADER="X-Service-Authorization";
    private final Environment env;
    private final ServiceTransport transport;
    private final ObjectMapper json=new ObjectMapper();
    private final HttpClient http=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).followRedirects(HttpClient.Redirect.NEVER).build();
    private record Cached(String token,Instant expires){}
    private final Map<String,Cached> tokens=new HashMap<>();
    private List<ECKey> keys=List.of();
    private Instant refreshAt=Instant.EPOCH,lastRefresh=Instant.EPOCH;
    public ServiceJwt(Environment env) {
        this.env=env;
        if(!List.of("shared-key","jwt").contains(setting("MODE","shared-key")))throw new IllegalStateException("Invalid service authentication mode");
        transport=setting("MODE","shared-key").equals("jwt")
            ? new ServiceTransport(setting("TRANSPORT","tls"),name->env.getProperty(name,"").trim()) : null;
        if(enabled()) {
            for(String name:List.of("ISSUER","SUBJECT","WORKLOAD_TOKEN_FILE","GATEWAY_URL"))if(setting(name,"").isBlank())throw new IllegalStateException("Missing SERVICE_AUTH_"+name);
            target("/api/service-auth/token");
        }
    }
    private String setting(String name,String fallback){return env.getProperty("SERVICE_AUTH_"+name,fallback).trim();}
    public boolean enabled(){return setting("MODE","shared-key").equals("jwt");}
    /** Enforce the selected transport, including the explicit dev exception. */
    public void validatePeerTarget(URI uri) {
        if(uri.getHost()==null||uri.getUserInfo()!=null||uri.getFragment()!=null
            ||!transport.allows(uri))
            throw new IllegalStateException("Peer service authentication requires protected transport");
    }
    public static HttpServletRequest currentRequest() {
        var context=RequestContextHolder.getRequestAttributes();
        return context instanceof ServletRequestAttributes web?web.getRequest():null;
    }
    /** Mint our own audience-specific credential; never forward the incoming service JWT. */
    public void forward(org.springframework.http.HttpHeaders headers,URI uri,String audience,String permission) {
        validatePeerTarget(uri);
        var request=currentRequest();
        String bearer=request==null?null:request.getHeader("Authorization");
        String session=request==null?null:request.getHeader("x-session-id");
        boolean user=bearer!=null||session!=null;
        if(user&&(bearer==null||!bearer.startsWith("Bearer ")||session==null||session.isBlank()))
            throw new IllegalStateException("Complete user and session context required");
        if(permission.equals("case.recover")&&!user)throw new IllegalStateException("Operator user context required");
        headers.set(HEADER,authorization(audience,permission+(user?".user":".service")));
        if(user){headers.set("Authorization",bearer);headers.set("x-session-id",session);}
        headers.remove("X-Case-Service-Key");headers.remove("X-Execution-Recovery-Key");
    }
    public void validateGatewayTarget(URI uri) {
        URI gateway=target("");
        if(!Objects.equals(gateway.getScheme(),uri.getScheme())||!Objects.equals(gateway.getHost(),uri.getHost())
            ||gateway.getPort()!=uri.getPort()||uri.getUserInfo()!=null||uri.getFragment()!=null)throw new IllegalStateException("Gateway service credential target does not match configured origin");
    }
    private URI target(String path) {
        URI uri=URI.create(setting("GATEWAY_URL","").replaceAll("/+$","")+path);
        if(uri.getHost()==null||uri.getUserInfo()!=null||uri.getQuery()!=null||uri.getFragment()!=null
            ||!transport.allows(uri))throw new IllegalStateException("Service authentication requires an allowed service transport");
        return uri;
    }
    private byte[] send(HttpRequest request) throws Exception {
        var response=http.send(request,HttpResponse.BodyHandlers.ofInputStream());
        byte[] bytes;try(var input=response.body()){bytes=input.readNBytes(32769);}
        if(response.statusCode()!=200||bytes.length>32768)throw new IllegalStateException("Service authentication unavailable");
        return bytes;
    }
    public synchronized String authorization(String audience,String scope) {
        if(!enabled())throw new IllegalStateException("Service JWT mode is disabled");
        String cacheKey=audience+" "+scope;
        var cached=tokens.get(cacheKey);
        if(cached!=null&&cached.expires().isAfter(Instant.now().plusSeconds(10)))return "Bearer "+cached.token();
        try {
            if(tokens.size()>=20&&!tokens.containsKey(cacheKey))throw new IllegalStateException();
            String workload=Files.readString(Path.of(setting("WORKLOAD_TOKEN_FILE",""))).trim();
            if(workload.isBlank()||workload.length()>16384)throw new IllegalStateException();
            var body=json.writeValueAsString(Map.of("audience",audience,"scopes",List.of(scope)));
            var request=HttpRequest.newBuilder(target("/api/service-auth/token")).timeout(Duration.ofSeconds(5))
                .header("Authorization","Bearer "+workload).header("Content-Type","application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body)).build();
            var result=json.readTree(send(request));String token=result.path("access_token").asText();
            var claims=verify("Bearer "+token,audience,scope,setting("SUBJECT",""));
            tokens.put(cacheKey,new Cached(token,claims.getExpirationTime().toInstant()));
            return "Bearer "+token;
        }catch(InterruptedException interrupted){Thread.currentThread().interrupt();throw new IllegalStateException("Service token exchange unavailable");}
        catch(Exception failure){throw new IllegalStateException("Service token exchange unavailable");}
    }
    private synchronized ECKey key(String kid) throws Exception {
        Instant now=Instant.now();
        var found=keys.stream().filter(k->Objects.equals(kid,k.getKeyID())).findFirst();
        if(now.isBefore(refreshAt)&&found.isPresent())return found.get();
        if(now.isBefore(lastRefresh.plusSeconds(5)))throw new IllegalStateException("Public key unavailable");
        lastRefresh=now;
        var request=HttpRequest.newBuilder(target("/api/service-auth/jwks.json")).timeout(Duration.ofSeconds(5)).GET().build();
        var parsed=JWKSet.parse(new String(send(request),StandardCharsets.UTF_8)).getKeys();
        if(parsed.isEmpty()||parsed.size()>4)throw new IllegalStateException();
        var next=new ArrayList<ECKey>();
        for(var candidate:parsed) {
            if(!(candidate instanceof ECKey ec)||ec.isPrivate()||!Curve.P_256.equals(ec.getCurve())||ec.getKeyID()==null)throw new IllegalStateException();
            next.add(ec);
        }
        if(next.stream().map(ECKey::getKeyID).distinct().count()!=next.size())throw new IllegalStateException();
        keys=List.copyOf(next);refreshAt=now.plusSeconds(60);
        return keys.stream().filter(k->k.getKeyID().equals(kid)).findFirst().orElseThrow();
    }
    public JWTClaimsSet verify(String header,String audience,String scope,String subject) {
        if(!enabled())throw new IllegalStateException("Service JWT mode is disabled");
        try {
            if(header==null||!header.startsWith("Bearer ")||header.length()>16384)throw new IllegalArgumentException();
            var jwt=SignedJWT.parse(header.substring(7));var h=jwt.getHeader();
            if(!JWSAlgorithm.ES256.equals(h.getAlgorithm())||!new JOSEObjectType("workbench-service+jwt").equals(h.getType())
                ||h.getJWKURL()!=null||h.getJWK()!=null||h.getX509CertURL()!=null||h.getCriticalParams()!=null)throw new IllegalArgumentException();
            if(!jwt.verify(new ECDSAVerifier(key(h.getKeyID()))))throw new IllegalArgumentException();
            var c=jwt.getJWTClaimsSet();Instant now=Instant.now();
            if(!setting("ISSUER","").equals(c.getIssuer())||(subject!=null&&!subject.equals(c.getSubject()))||!List.of(audience).equals(c.getAudience())
                ||c.getIssueTime()==null||c.getNotBeforeTime()==null||c.getExpirationTime()==null||c.getJWTID()==null
                ||!c.getExpirationTime().toInstant().isAfter(c.getIssueTime().toInstant())
                ||c.getExpirationTime().toInstant().isAfter(c.getIssueTime().toInstant().plusSeconds(60))
                ||!c.getExpirationTime().toInstant().isAfter(now)||c.getNotBeforeTime().toInstant().isAfter(now.plusSeconds(5))
                ||c.getIssueTime().toInstant().isAfter(now.plusSeconds(5))
                ||!Arrays.asList(c.getStringClaim("scope").split(" ")).contains(scope))throw new IllegalArgumentException();
            return c;
        }catch(InterruptedException interrupted){Thread.currentThread().interrupt();throw new IllegalStateException("Service credential verification unavailable");}
        catch(Exception failure){throw new IllegalStateException("Valid service credential required");}
    }
    public JWTClaimsSet verifyAnySubject(String header,String audience,String scope) {
        return verify(header, audience, scope, null);
    }
    public static HttpServletRequest request() {
        var context=RequestContextHolder.getRequestAttributes();
        if(!(context instanceof ServletRequestAttributes web))throw new IllegalStateException("Authenticated request required");
        return web.getRequest();
    }
    public JWTClaimsSet recovery(String audience,String scope) {
        var request=request();var claims=verify(request.getHeader(HEADER),audience,scope,"workbench-api");
        try {
            String bearer=request.getHeader("Authorization");
            String hash=bearer==null?"":HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bearer.getBytes(StandardCharsets.UTF_8)));
            if(!Boolean.TRUE.equals(claims.getBooleanClaim("operator"))||!hash.equals(claims.getStringClaim("user_token_hash"))
                ||!request.getMethod().equals(claims.getStringClaim("method"))||!request.getRequestURI().equals(claims.getStringClaim("path"))
                ||!Objects.equals(Objects.toString(request.getQueryString(),""),claims.getStringClaim("query"))
                ||!Objects.equals(request.getHeader("X-Actor"),claims.getStringClaim("actor"))
                ||!Objects.equals(request.getHeader("x-session-id"),claims.getStringClaim("sid")))throw new IllegalArgumentException();
            return claims;
        }catch(Exception invalid){throw new IllegalStateException("Bound operator service assertion required");}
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
