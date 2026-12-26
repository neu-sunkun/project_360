package com.workbench.portal;

import com.nimbusds.jose.*;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.*;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.*;
import com.sun.net.httpserver.*;
import com.workbench.rbac.RbacService;
import com.workbench.security.*;
import com.workbench.servicebridge.*;
import com.workbench.shared.*;
import java.net.*;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.atomic.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.web.server.context.WebServerApplicationContext;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.*;
import org.springframework.core.env.Environment;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import tools.jackson.databind.json.JsonMapper;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Real HTTP through Gateway MVC/filter/proxy, with synthetic signed JWTs and stub identity/business peers. */
class PortalGatewayHttpTest {
    static final String TENANT=PortalAuthenticationTest.TENANT, OBJECT=PortalAuthenticationTest.OBJECT;
    static final String CSRF="x".repeat(40), COOKIE="c".repeat(32), KEY="k".repeat(43);
    static final String AUTHORIZE="https://login.microsoftonline.com/synthetic/oauth2/v2.0/authorize?client_id=synthetic";
    @TempDir Path temp;
    HttpServer entra,pif;
    ConfigurableApplicationContext app;
    String gateway;
    RSAKey signing;
    FeatureTestCredentials feature;
    final HttpClient browser=HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build();
    final AtomicReference<Map<String,Object>> forwarded=new AtomicReference<>();
    final AtomicReference<String> userProof=new AtomicReference<>();
    final AtomicReference<String> entraCookie=new AtomicReference<>(),authorizeQuery=new AtomicReference<>();
    final AtomicReference<String> redirect=new AtomicReference<>(AUTHORIZE), token=new AtomicReference<>();
    final AtomicInteger sessionStatus=new AtomicInteger(200),authorizeStatus=new AtomicInteger(302),sessionCalls=new AtomicInteger();

    @Configuration(proxyBeanMethods=false)
    @EnableAutoConfiguration(exclude={org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration.class,
            org.springframework.boot.data.redis.autoconfigure.DataRedisAutoConfiguration.class,
            org.springframework.boot.security.autoconfigure.SecurityAutoConfiguration.class,
            org.springframework.boot.security.autoconfigure.web.servlet.ServletWebSecurityAutoConfiguration.class})
    @Import({ApiSecurity.class,PortalSettings.class,PortalController.class,EntraLoginController.class,EntraServiceClient.class,
            FeatureProxyController.class,FeatureHttp.class,ServiceChannel.class,ApiErrors.class})
    static class HttpApp {
        @Bean Env env(Environment env) {return new Env(env);}
        @Bean RbacService rbac() {return mock(RbacService.class);}
        @Bean Sessions sessions() {return mock(Sessions.class);}
        @Bean TokenVerifier verifier() {return mock(TokenVerifier.class);}
        @Bean PortalAuthentication portals(PortalSettings settings,JsonMapper json,Environment env) {
            return new PortalAuthentication(settings,json) {
                @Override JwtDecoder versionDecoder(PortalSettings.App app,String version) {
                    return versionDecoder(app,version,env.getProperty("fixture.jwks"));
                }
            };
        }
    }
    @BeforeEach void start() throws Exception {
        feature=new FeatureTestCredentials(temp.resolve("features"));
        signing=new RSAKeyGenerator(2048).keyID("synthetic-http-key").generate();
        var claims=new JWTClaimsSet.Builder().issuer("https://login.microsoftonline.com/"+TENANT+"/v2.0")
                .audience("synthetic-audience").claim("ver","2.0").claim("tid",TENANT).claim("oid",OBJECT)
                .claim("name","Synthetic Portal User").claim("scp","Synthetic.Access")
                .expirationTime(Date.from(Instant.now().plusSeconds(120)));
        var jwt=new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(signing.getKeyID()).build(),claims.build());
        jwt.sign(new RSASSASigner(signing));token.set(jwt.serialize());
        entra=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        entra.createContext("/keys",e->reply(e,200,new JWKSet(signing.toPublicJWK()).toString()));
        entra.createContext("/internal/session/",e->{
            sessionCalls.incrementAndGet();
            String application=e.getRequestURI().getPath().substring("/internal/session/".length());
            entraCookie.set(e.getRequestHeaders().getFirst("Cookie"));
            String expected="ENTRA_"+application.toUpperCase(Locale.ROOT).replace('-','_')+"="+COOKIE;
            if(!KEY.equals(e.getRequestHeaders().getFirst("X-Entra-Service-Key")) || !expected.equals(entraCookie.get())) {reply(e,401,"{}");return;}
            reply(e,sessionStatus.get(),Json.encode(Json.map("application",application,"accessToken",token.get(),
                    "csrf",CSRF,"bindingId","33333333-3333-4333-8333-333333333333","absoluteExpiresAt",System.currentTimeMillis()+120_000)));
        });
        entra.createContext("/oauth2/authorization/",e->{
            entraCookie.set(e.getRequestHeaders().getFirst("Cookie"));authorizeQuery.set(e.getRequestURI().getRawQuery());
            e.getResponseHeaders().set("Location",redirect.get());reply(e,authorizeStatus.get(),"");
        });
        entra.createContext("/login/oauth2/code/",e->{
            String application=e.getRequestURI().getPath().substring("/login/oauth2/code/".length());
            e.getResponseHeaders().set("Location","http://localhost:"+(application.equals("pif-tr")?5193:application.equals("pif-eam")?5192:5173)+"/");
            reply(e,302,"");
        });
        entra.createContext("/internal/logout/",e->reply(e,200,"{}"));entra.start();
        pif=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        pif.createContext("/api/portal/",e->{
            var h=e.getRequestHeaders();Map<String,Object> identity;
            try {
                var request=new org.springframework.mock.web.MockHttpServletRequest(e.getRequestMethod(),e.getRequestURI().getRawPath());
                request.setQueryString(e.getRequestURI().getRawQuery());
                for(String header:List.of(ServiceChannel.AUTHORIZATION,ServiceChannel.KEY,ServiceChannel.IDENTITY))
                    if(h.getFirst(header)!=null)request.addHeader(header,h.getFirst(header));
                feature.channel("pif-service").authenticate(request);
                identity=Json.object(SignedJWT.parse(h.getFirst(ServiceChannel.AUTHORIZATION).substring(7)).getJWTClaimsSet().getClaim("actor"));
            } catch(Exception invalid) {reply(e,401,"{\"code\":\"INVALID_ASSERTION\"}");return;}
            userProof.set(h.getFirst(ServiceChannel.USER_PROOF));
            forwarded.set(Json.map("key",h.getFirst("X-Workbench-Service-Key"),"unsignedIdentity",h.getFirst("X-Workbench-Identity"),"identity",identity,
                    "cookie",h.getFirst("Cookie"),"authorization",h.getFirst("Authorization"),"csrf",h.getFirst("X-CSRF-Token"),
                    "body",new String(e.getRequestBody().readAllBytes(),StandardCharsets.UTF_8),"target",e.getRequestURI().toString()));
            boolean tr=e.getRequestURI().getPath().contains("/tr/");
            reply(e,200,e.getRequestURI().getPath().endsWith("/session")?Json.encode(Json.map("authenticated",true,"authorized",false,
                    "name",identity.get("name"),"portal",tr?"tr":"eam","scope","","workflowCommandsEnabled",false)):"{\"accepted\":true}");
        });pif.start();
        String key=Files.writeString(temp.resolve("channel.key"),KEY).toString();
        var properties=new HashMap<String,Object>(Map.of("server.port","0","spring.main.banner-mode","off","PIF_PORTAL_ENABLED","true",
                "ENTRA_SERVICE_URL",url(entra),"ENTRA_SERVICE_ALLOW_HTTP","true","ENTRA_SERVICE_KEY_FILE",key,
                "PIF_SERVICE_URL",url(pif),"PIF_SERVICE_KEY_FILE",key,"fixture.jwks",url(entra)+"/keys"));
        properties.putAll(feature.settings("gateway",Map.of()));
        properties.putAll(Map.of("PIF_TR_TENANT_ID",TENANT,"PIF_EAM_TENANT_ID",TENANT,
                "PIF_TR_API_AUDIENCE","synthetic-audience","PIF_EAM_API_AUDIENCE","synthetic-audience","ENTRA_AUTH_MODE","service"));
        app=new SpringApplicationBuilder(HttpApp.class).properties(properties).run("--server.port=0");
        gateway="http://127.0.0.1:"+((WebServerApplicationContext)app).getWebServer().getPort();
    }
    @AfterEach void stop() {if(app!=null)app.close();if(entra!=null)entra.stop(0);if(pif!=null)pif.stop(0);}
    static String url(HttpServer server) {return "http://127.0.0.1:"+server.getAddress().getPort();}
    static void reply(HttpExchange e,int status,String body) throws java.io.IOException {
        byte[] bytes=body.getBytes(StandardCharsets.UTF_8);e.getResponseHeaders().set("Content-Type","application/json");
        e.sendResponseHeaders(status,bytes.length==0?-1:bytes.length);
        try(var stream=e.getResponseBody()){stream.write(bytes);}
    }
    HttpResponse<String> request(String method,String path,String cookie,String origin,String csrf,String body) throws Exception {
        var request=HttpRequest.newBuilder(URI.create(gateway+path)).timeout(java.time.Duration.ofSeconds(15));
        if(cookie!=null)request.header("Cookie",cookie);if(origin!=null)request.header("Origin",origin);if(csrf!=null)request.header("X-CSRF-Token",csrf);
        request.header(ServiceChannel.AUTHORIZATION,"Bearer forged-browser-assertion").header("X-Workbench-Service-Key","forged").header("X-Workbench-Identity","forged").header("Authorization","Bearer forged-browser-token");
        if(body!=null)request.header("Content-Type","application/json");
        return browser.send(request.method(method,body==null?HttpRequest.BodyPublishers.noBody():HttpRequest.BodyPublishers.ofString(body)).build(),HttpResponse.BodyHandlers.ofString());
    }
    String cookies(String portal) {return "ENTRA_PIF_"+portal.toUpperCase(Locale.ROOT)+"="+COOKIE;}
    void status(int expected,HttpResponse<String> response) {assertEquals(expected,response.statusCode(),response.body());}

    @Test void unmappedResourceUsesGatewayNotFoundResponse() throws Exception {
        var response=request("GET","/fixture-unmapped",null,null,null,null);
        status(404,response);
        var body=Json.object(Json.decode(response.body()));
        assertEquals("Not found",body.get("error"));
        assertEquals("NOT_FOUND",body.get("code"));
        assertEquals(response.headers().firstValue("x-request-id").orElseThrow(),body.get("requestId"));
    }

    @Test void portalSubmitCarriesBothTokens() throws Exception {
        String path="/api/portal/tr/orders/00000000-0000-0000-0000-000000000001/submit?version=2";
        var response=request("POST",path,cookies("tr"),"http://localhost:5193",CSRF,"{}");
        status(200,response);
        // The fixture returns 200 only when token A passes the PIF feature-channel verifier.
        assertEquals("pif-tr",Json.object(forwarded.get().get("identity")).get("application"));
        String proof=userProof.get();
        assertNotNull(proof);
        assertTrue(proof.startsWith("Bearer "));
        var claims=SignedJWT.parse(proof.substring(7)).getJWTClaimsSet();
        assertEquals(Map.of("oid",OBJECT,"tid",TENANT,"application","pif-tr"),claims.getClaim("actor"));
        assertEquals(Map.of("method","POST","target",path),claims.getClaim("action"));
        assertTrue(response.headers().firstValue(ServiceChannel.USER_PROOF).isEmpty());
    }

    @Test void sessionsDataAndWritesUseOnlyVerifiedMinimalIdentity() throws Exception {
        for(String portal:List.of("tr","eam")) {
            String origin="http://localhost:"+(portal.equals("tr")?5193:5192);
            var session=request("GET","/api/portal/"+portal+"/session",cookies(portal),origin,null,null);status(200,session);
            var value=Json.object(Json.decode(session.body()));assertEquals(CSRF,value.get("csrf"));assertEquals(false,value.get("authorized"));
            assertEquals("Synthetic Portal User",value.get("name"));assertEquals(portal,value.get("portal"));
            assertEquals("33333333-3333-4333-8333-333333333333",value.get("binding"));
            assertFalse(session.body().contains(token.get()));assertFalse(session.body().contains("accessToken"));
            assertTrue(session.headers().allValues("set-cookie").stream().anyMatch(c->c.startsWith("ENTRA_PIF_"+portal.toUpperCase(Locale.ROOT)+"_RECENT=")&&c.contains("HttpOnly")));
            String path=portal.equals("tr")?"/api/portal/tr/orders/synthetic/fields":"/api/portal/eam/notices/synthetic/accept";
            status(200,request("POST",path,cookies(portal),origin,CSRF,"{\"version\":1}"));
            var sent=forwarded.get();assertNull(sent.get("key"));assertNull(sent.get("unsignedIdentity"));assertNull(sent.get("cookie"));assertNull(sent.get("authorization"));assertNull(sent.get("csrf"));
            assertEquals("{\"version\":1}",sent.get("body"));var identity=Json.object(sent.get("identity"));
            assertEquals("pif-"+portal,identity.get("application"));assertEquals(OBJECT,identity.get("oid"));assertEquals("entra",identity.get("provider"));assertEquals(List.of(),identity.get("roles"));
            assertEquals(TENANT,Json.object(identity.get("claims")).get("tid"));assertEquals(1,Json.object(identity.get("claims")).size());
            status(403,request("POST",path,cookies(portal),origin,"wrong", "{}"));
            status(403,request("POST",path,cookies(portal),null,CSRF,"{}"));
            status(403,request("POST",path,cookies(portal),"http://localhost:5173",CSRF,"{}"));
            status(403,request("POST",path,cookies(portal),"http://localhost:"+(portal.equals("tr")?5192:5193),CSRF,"{}"));
        }
        verifyNoInteractions(app.getBean(RbacService.class),app.getBean(Sessions.class),app.getBean(TokenVerifier.class));
    }
    @Test void absentAppCookieReturnsAllThreeAnonymousCodesWithoutIdentityCalls() throws Exception {
        for(String portal:List.of("tr","eam")) {
            String marker="ENTRA_PIF_"+portal.toUpperCase(Locale.ROOT)+"_RECENT=";
            for(var entry:Map.of("SIGN_IN_REQUIRED","ENTRA_WORKBENCH="+COOKIE,
                    "SIGN_IN_AGAIN",marker+(System.currentTimeMillis()+120_000),"SESSION_EXPIRED",marker+"0").entrySet()) {
                var response=request("GET","/api/portal/"+portal+"/session",entry.getValue(),null,null,null);
                status(401,response);assertEquals(entry.getKey(),Json.object(Json.decode(response.body())).get("code"));
            }
        }
        assertEquals(0,sessionCalls.get(),"Anonymous requests must not reach the private identity endpoint");
        assertNull(forwarded.get(),"Anonymous requests must not reach PIF");
    }
    @Test void cookiesAndApiAuthorityRemainIsolatedAcrossAllThreeApplications() throws Exception {
        for(String portal:List.of("tr","eam")) {
            for(String cookie:List.of("ENTRA_WORKBENCH="+COOKIE,cookies(portal.equals("tr")?"eam":"tr"))) {
                var response=request("GET","/api/portal/"+portal+"/session",cookie,null,null,null);status(401,response);
                assertEquals("SIGN_IN_REQUIRED",Json.object(Json.decode(response.body())).get("code"));assertNull(entraCookie.get());
            }
        }
        var workbench=request("GET","/api/me",cookies("tr")+"; "+cookies("eam"),null,null,null);status(401,workbench);
        verifyNoInteractions(app.getBean(RbacService.class),app.getBean(Sessions.class));
        status(403,request("GET","/api/me",null,"http://localhost:5193",null,null));
        status(400,request("GET","/api/portal/tr/%2e%2e/%2e%2e/me",cookies("tr"),null,null,null));
        token.set("malformed-token");status(401,request("GET","/api/portal/tr/orders",cookies("tr"),null,null,null));
        sessionStatus.set(503);var outage=request("GET","/api/portal/tr/session",cookies("tr"),null,null,null);status(503,outage);
        assertEquals("IDENTITY_UNAVAILABLE",Json.object(Json.decode(outage.body())).get("code"));
    }
    @Test void loginCallbacksSwitchAndIdleLogoutKeepBrowserContract() throws Exception {
        for(String portal:List.of("tr","eam")) {
            String root="/api/portal/"+portal, origin="http://localhost:"+(portal.equals("tr")?5193:5192);
            var login=request("GET",root+"/auth/login?returnTo=%2F%23%2Freview%2F123",null,null,null,null);status(302,login);
            assertEquals(AUTHORIZE,login.headers().firstValue("location").orElseThrow());assertEquals("returnTo=%2F%23%2Freview%2F123",authorizeQuery.get());
            var expired=request("GET",root+"/auth/login",cookies(portal)+"; ENTRA_PIF_"+portal.toUpperCase(Locale.ROOT)+"_RECENT=0",null,null,null);status(302,expired);
            assertEquals(AUTHORIZE+"&prompt=login",expired.headers().firstValue("location").orElseThrow());
            status(302,request("GET","/api/auth/entra/callback/pif-"+portal+"?code=synthetic&state=synthetic",cookies(portal),null,null,null));
            var switched=request("POST",root+"/auth/switch",cookies(portal),origin,null,"");status(302,switched);
            assertEquals(AUTHORIZE+"&prompt=select_account",switched.headers().firstValue("location").orElseThrow());assertNull(entraCookie.get());
            authorizeStatus.set(503);
            var failure=request("POST",root+"/auth/switch",cookies(portal),origin,null,"");status(302,failure);
            assertEquals(origin+"/?auth_error=SIGN_IN_UNAVAILABLE",failure.headers().firstValue("location").orElseThrow());authorizeStatus.set(302);
            var logout=request("POST",root+"/auth/logout",null,origin,null,"");status(200,logout);
            assertEquals(2,logout.headers().allValues("set-cookie").stream().filter(c->c.contains("Max-Age=0")).count());
        }
        status(400,request("GET","/api/auth/entra/callback/unregistered",null,null,null,null));
        status(302,request("GET","/api/auth/entra/login?returnTo=%2F",null,null,null,null));
        status(302,request("GET","/api/auth/entra/callback/workbench?code=synthetic&state=synthetic",null,null,null,null));
    }
    @Test void fixedServerConfigurationBindsExplicitTokenVersionsAndDefaults() {
        var source=new MockEnvironment().withProperty("PIF_PORTAL_ENABLED","true").withProperty("ENTRA_SERVICE_URL","https://identity.example.com")
                .withProperty("ENTRA_SERVICE_KEY_FILE","synthetic-key-file").withProperty("PIF_TR_TENANT_ID",TENANT)
                .withProperty("PIF_EAM_TENANT_ID",TENANT).withProperty("PIF_TR_API_AUDIENCE","synthetic-tr")
                .withProperty("PIF_EAM_API_AUDIENCE","synthetic-eam");
        var settings=new PortalSettings(new Env(source));assertEquals(List.of("2.0"),settings.app("tr").tokenVersions());
        assertEquals("http://localhost:5193",settings.app("tr").origin());assertEquals("http://localhost:5192",settings.app("eam").origin());
        source.withProperty("PIF_TR_API_TOKEN_VERSIONS","1.0,2.0");assertThrows(IllegalArgumentException.class,()->new PortalSettings(new Env(source)));
        source.withProperty("PIF_TR_API_V1_AUDIENCE","api://synthetic-tr");assertEquals(List.of("1.0","2.0"),new PortalSettings(new Env(source)).app("tr").tokenVersions());
    }
}
