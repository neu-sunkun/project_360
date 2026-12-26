package com.workbench.entra;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.nimbusds.jose.*;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.*;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.*;
import com.sun.net.httpserver.*;
import java.net.*;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.atomic.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.security.oauth2.client.registration.*;
import org.springframework.security.oauth2.core.*;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT)
@EnabledIfEnvironmentVariable(named="JAVA_TEST_REDIS_URL",matches=".+")
class LoginFlowTest {
  static final String TENANT="10000000-0000-0000-0000-000000000001",CLIENT="20000000-0000-0000-0000-000000000001",OID="30000000-0000-0000-0000-000000000001";
  static final AtomicReference<String> nonce=new AtomicReference<>(),challenge=new AtomicReference<>();
  static final AtomicInteger exchanges=new AtomicInteger(),refreshes=new AtomicInteger();
  // When set, Entra refuses refresh tokens with this OAuth error.
  static final AtomicReference<String> refreshError=new AtomicReference<>();
  static final HttpServer provider;
  static final RSAKey key;
  static final Path registry,encryption;
  static final String channel="synthetic-private-channel-credential-123456";
  static {
    try {
      key=new RSAKeyGenerator(2048).keyID("fixture").generate();
      Path directory=Files.createTempDirectory("entra-login-fixture");registry=directory.resolve("apps.json");encryption=directory.resolve("encryption.key");
      Path secret=directory.resolve("client.key"),gateway=directory.resolve("gateway.key");
      Files.writeString(secret,"synthetic-client-secret-long-enough");Files.writeString(gateway,channel);
      Files.writeString(encryption,Base64.getEncoder().encodeToString(new byte[32]));
      Files.writeString(registry,GraphClient.JSON.writeValueAsString(List.of(Map.of("id","workbench","tenantId",TENANT,"clientId",CLIENT,
        "clientSecretFile",secret.toString(),"gatewayKeyFile",gateway.toString(),"publicBaseUrl","http://localhost:5173",
        "scope","api://"+CLIENT+"/access","secureCookie",false,"idleMinutes",30,"absoluteHours",10))));
      provider=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
      provider.createContext("/jwks",exchange->reply(exchange,200,new JWKSet(key.toPublicJWK()).toJSONObject()));
      provider.createContext("/token",exchange->{
        try {
          var form=query(new String(exchange.getRequestBody().readAllBytes(),StandardCharsets.UTF_8));
          assertEquals("synthetic-client-secret-long-enough",form.get("client_secret"));
          if("refresh_token".equals(form.get("grant_type"))) {
            refreshes.incrementAndGet();
            if(refreshError.get()!=null){reply(exchange,400,Map.of("error",refreshError.get(),"error_description","AADSTS0000: synthetic refusal"));return;}
            assertEquals("synthetic-refresh",form.get("refresh_token"));
            reply(exchange,200,Map.of("access_token","server-refreshed-access","refresh_token","synthetic-refresh-rotated","token_type","Bearer","expires_in",3600,"scope","access"));
            return;
          }
          exchanges.incrementAndGet();assertEquals("http://localhost:5173/api/auth/entra/callback/workbench",form.get("redirect_uri"));
          assertEquals(challenge.get(),Base64.getUrlEncoder().withoutPadding().encodeToString(java.security.MessageDigest.getInstance("SHA-256").digest(form.get("code_verifier").getBytes(StandardCharsets.US_ASCII))));
          var claims=new JWTClaimsSet.Builder().issuer(issuer()).audience(CLIENT).subject(OID).claim("oid",OID).claim("tid",TENANT)
            .claim("nonce",nonce.get()).claim("name","Synthetic User").issueTime(new Date()).expirationTime(Date.from(Instant.now().plusSeconds(3600))).build();
          var jwt=new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID("fixture").build(),claims);jwt.sign(new RSASSASigner(key));
          reply(exchange,200,Map.of("access_token","server-initial-access","refresh_token","synthetic-refresh","id_token",jwt.serialize(),"token_type","Bearer","expires_in",1,"scope","access"));
        }catch(Throwable error){reply(exchange,400,Map.of("error","invalid_grant"));}
      });provider.start();
    }catch(Exception error){throw new ExceptionInInitializerError(error);}
  }
  static String issuer(){return "http://127.0.0.1:"+provider.getAddress().getPort();}
  static void reply(HttpExchange exchange,int status,Object value)throws java.io.IOException {
    byte[] bytes=GraphClient.JSON.writeValueAsBytes(value);exchange.getResponseHeaders().set("Content-Type","application/json");exchange.sendResponseHeaders(status,bytes.length);exchange.getResponseBody().write(bytes);exchange.close();
  }
  static Map<String,String> query(String value) {
    var result=new LinkedHashMap<String,String>();for(String item:value.split("&")){String[] pair=item.split("=",2);result.put(URLDecoder.decode(pair[0],StandardCharsets.UTF_8),pair.length==2?URLDecoder.decode(pair[1],StandardCharsets.UTF_8):"");}return result;
  }
  @DynamicPropertySource static void properties(DynamicPropertyRegistry values) {
    values.add("ENTRA_APPS_FILE",registry::toString);values.add("ENTRA_TOKEN_ENCRYPTION_KEY_FILE",encryption::toString);
    values.add("spring.data.redis.url",()->System.getenv("JAVA_TEST_REDIS_URL"));values.add("ENTRA_SYNC_ENABLED",()->"false");
    values.add("spring.datasource.url",()->"jdbc:postgresql://entra-service-postgres-test:5432/postgres");
    values.add("spring.datasource.username",()->"postgres");values.add("spring.datasource.password",()->"synthetic_only");
  }
  @LocalServerPort int port;
  @MockitoBean ClientRegistrationRepository registrations;
  @BeforeEach void registration() {
    when(registrations.findByRegistrationId("workbench")).thenReturn(ClientRegistration.withRegistrationId("workbench").clientId(CLIENT)
      .clientSecret("synthetic-client-secret-long-enough").clientAuthenticationMethod(ClientAuthenticationMethod.CLIENT_SECRET_POST)
      .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE).redirectUri("http://localhost:5173/api/auth/entra/callback/workbench")
      .scope("openid","profile","offline_access","api://"+CLIENT+"/access").authorizationUri(issuer()+"/authorize")
      .tokenUri(issuer()+"/token").jwkSetUri(issuer()+"/jwks").issuerUri(issuer()).userNameAttributeName("oid").build());
  }
  @AfterAll static void stop(){provider.stop(0);}
  @AfterEach void acceptRefreshes(){refreshError.set(null);}
  @Test void aRefusedRenewalEndsTheSessionAndAsksForSignInAgain() throws Exception {
    var http=HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build();String base="http://127.0.0.1:"+port;
    String cookie=signIn(http,base);
    // Any refusal Entra gives, not only invalid_grant: the session cannot renew, so the Workbench must offer sign-in.
    refreshError.set("invalid_scope");int before=refreshes.get();
    var refused=http.send(HttpRequest.newBuilder(URI.create(base+"/internal/session/workbench")).header("Cookie",cookie).header("X-Entra-Service-Key",channel).GET().build(),HttpResponse.BodyHandlers.ofString());
    assertEquals(401,refused.statusCode());assertTrue(refused.body().contains("SIGN_IN_REQUIRED"));
    var again=http.send(HttpRequest.newBuilder(URI.create(base+"/internal/session/workbench")).header("Cookie",cookie).header("X-Entra-Service-Key",channel).GET().build(),HttpResponse.BodyHandlers.ofString());
    assertEquals(401,again.statusCode());assertEquals(before+1,refreshes.get(),"The ended session is not renewed again");
  }
  @Test void webCallbackWorksWithBackendPkceRefreshPrivateTokensAndRevocation() throws Exception {
    var http=HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build();String base="http://127.0.0.1:"+port;
    int exchangesBefore=exchanges.get(),refreshesBefore=refreshes.get();
    var login=http.send(HttpRequest.newBuilder(URI.create(base+"/oauth2/authorization/workbench?returnTo=%2Fworkflow%2Fcases%3Fstatus%3DOPEN")).GET().build(),HttpResponse.BodyHandlers.ofString());
    assertEquals(302,login.statusCode());String location=login.headers().firstValue("Location").orElseThrow();
    var parameters=query(URI.create(location).getRawQuery());nonce.set(parameters.get("nonce"));challenge.set(parameters.get("code_challenge"));
    assertEquals("http://localhost:5173/api/auth/entra/callback/workbench",parameters.get("redirect_uri"));assertEquals("S256",parameters.get("code_challenge_method"));
    String transactionCookie=login.headers().allValues("Set-Cookie").stream().filter(v->v.startsWith("ENTRA_WORKBENCH=")).findFirst().orElseThrow().split(";",2)[0];
    var callback=http.send(HttpRequest.newBuilder(URI.create(base+"/login/oauth2/code/workbench?code=synthetic&state="+URLEncoder.encode(parameters.get("state"),StandardCharsets.UTF_8)))
      .header("Cookie",transactionCookie).GET().build(),HttpResponse.BodyHandlers.ofString());
    assertEquals(302,callback.statusCode());assertEquals("http://localhost:5173/workflow/cases?status=OPEN",callback.headers().firstValue("Location").orElse(""));
    assertEquals(exchangesBefore+1,exchanges.get());assertFalse(callback.body().contains("server-initial-access"));
    String setCookie=callback.headers().allValues("Set-Cookie").stream().filter(v->v.startsWith("ENTRA_WORKBENCH=")).findFirst().orElseThrow();
    assertTrue(setCookie.contains("HttpOnly"));assertTrue(setCookie.contains("SameSite=Lax"));String cookie=setCookie.split(";",2)[0];
    assertNotEquals(transactionCookie,cookie,"Successful login rotates its cookie");
    var forbidden=http.send(HttpRequest.newBuilder(URI.create(base+"/internal/session/workbench")).header("Cookie",cookie).GET().build(),HttpResponse.BodyHandlers.ofString());
    assertEquals(403,forbidden.statusCode());
    var session=http.send(HttpRequest.newBuilder(URI.create(base+"/internal/session/workbench")).header("Cookie",cookie).header("X-Entra-Service-Key",channel).GET().build(),HttpResponse.BodyHandlers.ofString());
    assertEquals(200,session.statusCode());var identity=GraphClient.JSON.readValue(session.body(),Map.class);
    assertEquals("server-refreshed-access",identity.get("accessToken"));assertEquals(refreshesBefore+1,refreshes.get());assertNotNull(identity.get("csrf"));
    UUID.fromString(String.valueOf(identity.get("bindingId")));
    var logout=http.send(HttpRequest.newBuilder(URI.create(base+"/internal/logout/workbench")).header("Cookie",cookie).header("X-Entra-Service-Key",channel).POST(HttpRequest.BodyPublishers.noBody()).build(),HttpResponse.BodyHandlers.ofString());
    assertEquals(200,logout.statusCode());assertFalse(logout.body().contains("refresh"));
    var after=http.send(HttpRequest.newBuilder(URI.create(base+"/internal/session/workbench")).header("Cookie",cookie).header("X-Entra-Service-Key",channel).GET().build(),HttpResponse.BodyHandlers.ofString());
    assertEquals(401,after.statusCode());
  }
  /** Signs in through the fixture provider; its access token expires at once, so the next session call renews it. */
  String signIn(HttpClient http,String base) throws Exception {
    var login=http.send(HttpRequest.newBuilder(URI.create(base+"/oauth2/authorization/workbench?returnTo=%2F")).GET().build(),HttpResponse.BodyHandlers.ofString());
    var parameters=query(URI.create(login.headers().firstValue("Location").orElseThrow()).getRawQuery());
    nonce.set(parameters.get("nonce"));challenge.set(parameters.get("code_challenge"));
    String transactionCookie=login.headers().allValues("Set-Cookie").stream().filter(v->v.startsWith("ENTRA_WORKBENCH=")).findFirst().orElseThrow().split(";",2)[0];
    var callback=http.send(HttpRequest.newBuilder(URI.create(base+"/login/oauth2/code/workbench?code=synthetic&state="+URLEncoder.encode(parameters.get("state"),StandardCharsets.UTF_8)))
      .header("Cookie",transactionCookie).GET().build(),HttpResponse.BodyHandlers.ofString());
    assertEquals(302,callback.statusCode());
    return callback.headers().allValues("Set-Cookie").stream().filter(v->v.startsWith("ENTRA_WORKBENCH=")).findFirst().orElseThrow().split(";",2)[0];
  }
}
