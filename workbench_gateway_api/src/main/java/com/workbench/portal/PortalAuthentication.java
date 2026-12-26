package com.workbench.portal;

import com.workbench.shared.ApiException;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import java.net.URI;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.security.oauth2.core.*;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Server-only confidential identity adapter. The original token is independently verified, never returned. */
@Component
public class PortalAuthentication {
    public record Actor(UUID tenant, UUID object, String name, String csrf, String binding) {
        public String auditId() { return tenant + ":" + object; }
        @Override public String toString() { return "[portal identity]"; }
    }
    private final PortalSettings settings;
    private final JsonMapper json;
    private final java.net.http.HttpClient http = java.net.http.HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5)).followRedirects(java.net.http.HttpClient.Redirect.NEVER).build();
    private final Map<String, JwtDecoder> decoders = new ConcurrentHashMap<>();
    public PortalAuthentication(PortalSettings settings, JsonMapper json) { this.settings=settings; this.json=json; }
    private PortalSettings.App app(String portal) {
        if (!settings.enabled()) throw failure(404,"PORTAL_NOT_ENABLED");
        try { return settings.app(portal); } catch (IllegalArgumentException e) { throw failure(404,"PORTAL_NOT_FOUND"); }
    }
    public PortalSettings.App registration(String portal) { return app(portal); }
    record Reply(int status, Map<String,List<String>> headers, String body) { }
    Reply exchange(String portal, String method, String path, HttpServletRequest request, HttpServletResponse response) {
        var app=app(portal);
        try {
            String key=Files.readString(Path.of(app.keyFile())).trim();
            if(key.length()<32) throw new IllegalStateException();
            var builder=java.net.http.HttpRequest.newBuilder(URI.create(settings.entraUrl()+path))
                    .timeout(Duration.ofSeconds(30)).header("X-Entra-Service-Key",key).header("Accept","application/json");
            sessionCookie(app,request).ifPresent(c->builder.header("Cookie",c.getName()+"="+c.getValue()));
            var reply=http.send(builder.method(method,java.net.http.HttpRequest.BodyPublishers.noBody()).build(),
                    java.net.http.HttpResponse.BodyHandlers.ofInputStream());
            try(var stream=reply.body()) {
                byte[] bytes=stream.readNBytes(100_001); if(bytes.length>100_000) throw new IllegalStateException();
                for(String cookie:reply.headers().allValues("set-cookie"))
                    if(cookie.startsWith(app.cookie()+"=") && cookie.toLowerCase(Locale.ROOT).contains("httponly"))
                        response.addHeader("Set-Cookie",cookie);
                response.setHeader("Cache-Control","no-store");
                return new Reply(reply.statusCode(),reply.headers().map(),new String(bytes,StandardCharsets.UTF_8));
            }
        } catch(Exception e) { throw failure(503,"IDENTITY_UNAVAILABLE"); }
    }
    private static Optional<Cookie> sessionCookie(PortalSettings.App app,HttpServletRequest request) {
        return request.getCookies()==null?Optional.empty():Arrays.stream(request.getCookies())
                .filter(c->c.getName().equals(app.cookie()) && c.getValue().matches("[a-zA-Z0-9_-]{20,100}"))
                .findFirst();
    }
    public Actor identity(String portal, HttpServletRequest request, HttpServletResponse response) {
        var app=app(portal);
        if(sessionCookie(app,request).isEmpty()) throw failure(401,signInCode(app,request));
        var reply=exchange(portal,"GET","/internal/session/"+app.application(),request,response);
        if(reply.status()==401) throw failure(401,signInCode(app,request));
        if(reply.status()!=200) throw failure(503,"IDENTITY_UNAVAILABLE");
        try {
            JsonNode body=json.readTree(reply.body());
            String csrf=body.path("csrf").asString(), binding=body.path("bindingId").asString();
            if(!app.application().equals(body.path("application").asString()) || csrf.length()<32) throw new IllegalArgumentException();
            UUID.fromString(binding);
            Jwt token=decoders.computeIfAbsent(portal,p->decoder(app)).decode(body.path("accessToken").asString());
            if(token.getExpiresAt()==null || !token.getExpiresAt().isAfter(java.time.Instant.now())) throw new JwtException("Expired token");
            UUID tenant=UUID.fromString(token.getClaimAsString("tid")), object=UUID.fromString(token.getClaimAsString("oid"));
            if(!tenant.toString().equalsIgnoreCase(app.tenant())) throw new IllegalArgumentException();
            if(!Set.of("GET","HEAD","OPTIONS").contains(request.getMethod())) {
                String origin=request.getHeader("Origin"), supplied=request.getHeader("X-CSRF-Token");
                if(!app.origin().equals(origin) || supplied==null || !MessageDigest.isEqual(csrf.getBytes(StandardCharsets.UTF_8),supplied.getBytes(StandardCharsets.UTF_8)))
                    throw failure(403,"REQUEST_VERIFICATION_REQUIRED");
            }
            String name=token.getClaimAsString("name");
            if("GET".equals(request.getMethod()) && ("/api/portal/"+portal+"/session").equals(request.getRequestURI())) {
                JsonNode expires=body.path("absoluteExpiresAt");
                Long end=expires.isIntegralNumber()?absoluteEnd(expires.asString()):null;
                if(end==null || end<=0) throw new IllegalArgumentException();
                setCookie(response,app,app.cookie()+"_RECENT",Long.toString(end),Duration.ofDays(30));
            }
            return new Actor(tenant,object,name==null?"Signed-in user":name,csrf,binding);
        } catch(ApiException e) { throw e; }
        catch(JwtException e) { throw failure(401,signInCode(app,request)); }
        catch(Exception e) { throw failure(503,"INVALID_IDENTITY_RESPONSE"); }
    }
    JwtDecoder decoder(PortalSettings.App app) {
        Map<String,JwtDecoder> trusted=new HashMap<>();
        for(String version:app.tokenVersions()) trusted.put(issuer(app,version),versionDecoder(app,version));
        return value->{
            // Unverified issuer selects a preconfigured verifier only; it never supplies a key URL or authority.
            try {
                String issuer=com.nimbusds.jwt.SignedJWT.parse(value).getJWTClaimsSet().getIssuer();
                JwtDecoder verifier=trusted.get(issuer);
                if(verifier==null) throw new JwtException("Untrusted token issuer");
                return verifier.decode(value);
            } catch(java.text.ParseException e) { throw new JwtException("Malformed token"); }
        };
    }
    static String issuer(PortalSettings.App app,String version) {
        return "1.0".equals(version)?"https://sts.windows.net/"+app.tenant()+"/"
                :"https://login.microsoftonline.com/"+app.tenant()+"/v2.0";
    }
    JwtDecoder versionDecoder(PortalSettings.App app,String version) {
        String path="1.0".equals(version)?"/discovery/keys":"/discovery/v2.0/keys";
        return versionDecoder(app,version,"https://login.microsoftonline.com/"+app.tenant()+path);
    }
    // Separate factory permits signed-token fixture testing without contacting real Entra or changing trust configuration.
    JwtDecoder versionDecoder(PortalSettings.App app,String version,String keys) {
        var factory=new org.springframework.http.client.SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(5)); factory.setReadTimeout(Duration.ofSeconds(10));
        var decoder=NimbusJwtDecoder.withJwkSetUri(keys)
                .restOperations(new org.springframework.web.client.RestTemplate(factory)).build();
        OAuth2TokenValidator<Jwt> claims=token->{
            boolean audience="1.0".equals(version)
                    ?token.getAudience().contains(app.v1Audience()) || token.getAudience().contains(app.audience())
                    :token.getAudience().contains(app.audience());
            boolean delegated=token.getClaimAsString("scp")!=null && !token.getClaimAsString("scp").isBlank();
            boolean identity;
            try {
                identity=UUID.fromString(token.getClaimAsString("tid")).toString().equalsIgnoreCase(app.tenant());
                UUID.fromString(token.getClaimAsString("oid"));
            } catch(Exception e) { identity=false; }
            return audience && delegated && identity && version.equals(token.getClaimAsString("ver")) && token.getExpiresAt()!=null
                    ?OAuth2TokenValidatorResult.success():OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token"));
        };
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(JwtValidators.createDefaultWithIssuer(issuer(app,version)),claims));
        return decoder;
    }
    public void login(String portal,HttpServletRequest request,HttpServletResponse response,boolean callback) {
        login(portal,request,response,callback,null);
    }
    private void login(String portal,HttpServletRequest request,HttpServletResponse response,boolean callback,String forcedPrompt) {
        var app=app(portal); String query;
        if(callback) {
            var values=new ArrayList<String>();
            for(String key:List.of("code","state","error","error_description","session_state")) {
                String value=request.getParameter(key); if(value!=null) {
                    if(value.length()>20_000) throw failure(400,"INVALID_CALLBACK");
                    values.add(key+"="+encode(value));
                }
            }
            query=String.join("&",values);
        } else query="returnTo="+encode(safeReturn(request.getParameter("returnTo")));
        var reply=exchange(portal,"GET",(callback?"/login/oauth2/code/":"/oauth2/authorization/")+app.application()+"?"+query,request,response);
        String location=reply.headers().getOrDefault("location",List.of("")).getFirst();
        if(reply.status()!=302 || !(location.startsWith("https://login.microsoftonline.com/") || location.startsWith(app.origin()+"/")))
            throw failure(503,"SIGN_IN_UNAVAILABLE");
        if(!callback && location.startsWith("https://login.microsoftonline.com/")) {
            // Any timed-out session (idle or absolute) re-enters credentials; only a first sign-in may reuse Microsoft SSO.
            String prompt=forcedPrompt!=null?forcedPrompt:"SIGN_IN_REQUIRED".equals(signInCode(app,request))?null:"login";
            if(prompt!=null) location=withPrompt(location,prompt,forcedPrompt!=null);
        }
        response.setStatus(302); response.setHeader("Location",location);
    }
    public void callback(String application,HttpServletRequest request,HttpServletResponse response) {
        if(!settings.enabled()) throw failure(404,"PORTAL_NOT_ENABLED");
        var app=settings.apps().stream().filter(a->a.application().equals(application)).findFirst()
                .orElseThrow(()->failure(404,"PORTAL_NOT_FOUND"));
        login(app.portal(),request,response,true);
    }
    public void logout(String portal,HttpServletRequest request,HttpServletResponse response) {
        var app=app(portal);
        if(!app.origin().equals(request.getHeader("Origin"))) throw failure(403,"REQUEST_VERIFICATION_REQUIRED");
        try { identity(portal,request,response); }
        catch(ApiException e) {
            if(e.status!=401) throw e;
            clearCookies(response,app);return;
        }
        var reply=exchange(portal,"POST","/internal/logout/"+app.application(),request,response);
        if(reply.status()!=200) throw failure(503,"SIGN_OUT_UNAVAILABLE");
        clearCookies(response,app);
    }
    public void switchAccount(String portal,HttpServletRequest request,HttpServletResponse response) {
        var app=app(portal);
        if(!app.origin().equals(request.getHeader("Origin"))) throw failure(403,"REQUEST_VERIFICATION_REQUIRED");
        try { exchange(portal,"POST","/internal/logout/"+app.application(),request,response); }
        catch(ApiException ignored) { /* Best-effort portal logout; Microsoft SSO is left intact. */ }
        clearCookies(response,app);
        // A failed logout must not bind the new OAuth state to the old portal session.
        var loginRequest=new HttpServletRequestWrapper(request) {
            @Override public Cookie[] getCookies() { return null; }
        };
        try { login(portal,loginRequest,response,false,"select_account"); }
        catch(ApiException e) {
            response.setStatus(302);response.setHeader("Location",app.origin()+"/?auth_error=SIGN_IN_UNAVAILABLE");
        }
    }
    private static void clearCookies(HttpServletResponse response,PortalSettings.App app) {
        setCookie(response,app,app.cookie(),"",Duration.ZERO);
        setCookie(response,app,app.cookie()+"_RECENT","",Duration.ZERO);
    }
    private static void setCookie(HttpServletResponse response,PortalSettings.App app,String name,String value,Duration age) {
        response.addHeader("Set-Cookie",org.springframework.http.ResponseCookie.from(name,value)
                .path("/").httpOnly(true).secure(app.origin().startsWith("https:")).sameSite("Lax").maxAge(age).build().toString());
    }
    private static Long absoluteEnd(String value) {
        if(value==null || !value.matches("[0-9]{1,19}")) return null;
        try { return Long.parseLong(value); } catch(NumberFormatException e) { return null; }
    }
    private static String signInCode(PortalSettings.App app,HttpServletRequest request) {
        Long end=request.getCookies()==null?null:Arrays.stream(request.getCookies())
                .filter(c->c.getName().equals(app.cookie()+"_RECENT")).findFirst().map(c->absoluteEnd(c.getValue())).orElse(null);
        return end==null?"SIGN_IN_REQUIRED":System.currentTimeMillis()<end?"SIGN_IN_AGAIN":"SESSION_EXPIRED";
    }
    private static String withPrompt(String location,String prompt,boolean replace) {
        try {
            URI uri=URI.create(location);
            var parameters=new ArrayList<String>();
            for(String part:uri.getRawQuery()==null?new String[0]:uri.getRawQuery().split("&")) {
                if("prompt".equals(URLDecoder.decode(part.split("=",2)[0],StandardCharsets.UTF_8))) {
                    if(!replace) return location;
                } else parameters.add(part);
            }
            parameters.add("prompt="+prompt);
            int query=location.indexOf('?'),fragment=location.indexOf('#');
            int end=query>=0?query:fragment>=0?fragment:location.length();
            return location.substring(0,end)+"?"+String.join("&",parameters)+(fragment>=0?location.substring(fragment):"");
        } catch(IllegalArgumentException e) { throw failure(503,"SIGN_IN_UNAVAILABLE"); }
    }
    static String safeReturn(String value) {
        if(value==null || value.length()>2000 || !value.startsWith("/") || value.startsWith("//")
                || value.chars().anyMatch(c->c<32 || c==127 || c=='\\')) return "/";
        return value;
    }
    private static String encode(String value) { return URLEncoder.encode(value,StandardCharsets.UTF_8); }
    static ApiException failure(int status,String code) { return new ApiException(status,code,code.replace('_',' ').toLowerCase(Locale.ROOT)); }
}
