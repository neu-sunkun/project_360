package com.workbench.portal;

import com.nimbusds.jose.*;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.*;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.*;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.web.*;
import org.springframework.security.oauth2.jwt.*;
import tools.jackson.databind.json.JsonMapper;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Signed synthetic tokens and a private-channel fixture: no live identities, sessions or Microsoft calls. */
class PortalTokenVersionsTest {
    static final String TENANT=PortalAuthenticationTest.TENANT, OBJECT=PortalAuthenticationTest.OBJECT;
    static final String AUDIENCE="33333333-3333-4333-8333-333333333333", V1_AUDIENCE="api://"+AUDIENCE;
    @TempDir Path temp;
    HttpServer server;
    RSAKey key;
    String base;
    final AtomicReference<String> cookie=new AtomicReference<>();
    final AtomicReference<String> token=new AtomicReference<>();
    @BeforeEach void setup() throws Exception {
        key=new RSAKeyGenerator(2048).keyID("synthetic-key").generate();
        server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        base="http://127.0.0.1:"+server.getAddress().getPort();
        server.createContext("/keys",exchange->{
            byte[] body=new JWKSet(key.toPublicJWK()).toString().getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type","application/json");exchange.sendResponseHeaders(200,body.length);
            try(var stream=exchange.getResponseBody()){stream.write(body);}
        });
        server.createContext("/internal/session/pif-tr",exchange->{
            cookie.set(exchange.getRequestHeaders().getFirst("Cookie"));
            if(!"synthetic-private-channel-key-123456789".equals(exchange.getRequestHeaders().getFirst("X-Entra-Service-Key"))) {
                exchange.sendResponseHeaders(403,-1);exchange.close();return;
            }
            byte[] body=JsonMapper.builder().build().writeValueAsBytes(Map.of("application","pif-tr",
                    "bindingId","44444444-4444-4444-8444-444444444444","csrf","x".repeat(40),"accessToken",token.get(),
                    "absoluteExpiresAt",System.currentTimeMillis()+60_000));
            exchange.getResponseHeaders().add("Set-Cookie","ENTRA_PIF_TR="+"t".repeat(32)+"; Path=/; HttpOnly; SameSite=Lax");
            exchange.getResponseHeaders().add("Set-Cookie","ENTRA_PIF_TR_RECENT=7; Path=/; HttpOnly");
            exchange.getResponseHeaders().add("Set-Cookie","ENTRA_PIF_EAM="+"e".repeat(32)+"; Path=/; HttpOnly");
            exchange.getResponseHeaders().set("Content-Type","application/json");exchange.sendResponseHeaders(200,body.length);
            try(var stream=exchange.getResponseBody()){stream.write(body);}
        });
        server.start();Files.writeString(temp.resolve("key"),"synthetic-private-channel-key-123456789");
    }
    @AfterEach void stop(){server.stop(0);}
    PortalSettings.App app(String portal,List<String> versions,String v1) {
        return new PortalSettings.App(portal,"pif-"+portal,"http://localhost:"+(portal.equals("tr")?5193:5192),
                TENANT,AUDIENCE,temp.resolve("key").toString(),versions,v1);
    }
    PortalAuthentication auth(List<String> versions) {
        var settings=new PortalSettings(true,base,true,List.of(app("tr",versions,V1_AUDIENCE),app("eam",versions,V1_AUDIENCE)));
        return new PortalAuthentication(settings,JsonMapper.builder().build()) {
            @Override JwtDecoder versionDecoder(PortalSettings.App app,String version) {
                return versionDecoder(app,version,base+"/keys");
            }
        };
    }
    JWTClaimsSet.Builder claims(String version) {
        return new JWTClaimsSet.Builder().issuer(PortalAuthentication.issuer(app("tr",List.of(version),V1_AUDIENCE),version))
                .audience(version.equals("1.0")?V1_AUDIENCE:AUDIENCE).claim("ver",version).claim("tid",TENANT)
                .claim("oid",OBJECT).claim("scp","Synthetic.Access").expirationTime(Date.from(Instant.now().plusSeconds(120)));
    }
    String sign(JWTClaimsSet.Builder claims,RSAKey signer) throws Exception {
        var jwt=new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID("synthetic-key").build(),claims.build());
        jwt.sign(new RSASSASigner(signer));return jwt.serialize();
    }
    @Test void acceptsExplicitV1AndV2WithTheirOwnIssuerAudienceAndVersion() throws Exception {
        var app=app("tr",List.of("1.0","2.0"),V1_AUDIENCE);var decoder=auth(app.tokenVersions()).decoder(app);
        assertThat(decoder.decode(sign(claims("1.0"),key)).getClaimAsString("oid")).isEqualTo(OBJECT);
        assertThat(decoder.decode(sign(claims("2.0"),key)).getClaimAsString("oid")).isEqualTo(OBJECT);
        // The original v2-only profile rejects the same valid v1 token: reproduces the post-callback failure.
        var strict=app("tr",List.of("2.0"),"");
        String validV1=sign(claims("1.0"),key);
        assertThatThrownBy(()->auth(strict.tokenVersions()).decoder(strict).decode(validV1)).isInstanceOf(JwtException.class);
    }
    @Test void rejectsWrongAudienceTenantVersionExpiryIssuerAndAppOnlyTokens() throws Exception {
        var app=app("tr",List.of("1.0","2.0"),V1_AUDIENCE);var decoder=auth(app.tokenVersions()).decoder(app);
        for(var bad:List.of(claims("1.0").audience("another-api"),claims("2.0").audience(V1_AUDIENCE),
                claims("1.0").claim("tid","55555555-5555-4555-8555-555555555555"),claims("1.0").claim("ver","2.0"),
                claims("1.0").expirationTime(Date.from(Instant.now().minusSeconds(300))),claims("1.0").expirationTime(null),
                claims("1.0").issuer("https://untrusted.example"),claims("1.0").claim("scp",null),claims("1.0").claim("oid",null))) {
            String value=sign(bad,key);assertThatThrownBy(()->decoder.decode(value)).isInstanceOf(JwtException.class);
        }
        String forged=sign(claims("1.0"),new RSAKeyGenerator(2048).keyID("synthetic-key").generate());
        assertThatThrownBy(()->decoder.decode(forged)).isInstanceOf(JwtException.class);
    }
    @Test void rejectsIncompleteLegacyConfiguration() {
        assertThatThrownBy(()->new PortalSettings(true,base,true,List.of(app("tr",List.of("1.0"),""),app("eam",List.of("2.0"),""))))
                .isInstanceOf(IllegalArgumentException.class);
    }
    @Test void v1PrivateSessionReachesAccessNotConfiguredWithoutLeakingTokensOrOtherAppCookies() throws Exception {
        token.set(sign(claims("1.0"),key));var auth=auth(List.of("1.0","2.0"));
        var request=new MockHttpServletRequest("GET","/api/portal/tr/session");
        request.setCookies(new Cookie("ENTRA_PIF_TR","t".repeat(32)),new Cookie("ENTRA_WORKBENCH","w".repeat(32)),
                new Cookie("ENTRA_PIF_EAM","e".repeat(32)),new Cookie("ENTRA_PIF_TR_RECENT",Long.toString(System.currentTimeMillis()+60_000)));
        var response=new MockHttpServletResponse();
        var result=auth.identity("tr",request,response);
        assertThat(result.object().toString()).isEqualTo(OBJECT);
        assertThat(result.toString()).doesNotContain(token.get(),"accessToken");
        assertThat(cookie.get()).isEqualTo("ENTRA_PIF_TR="+"t".repeat(32));
        assertThat(response.getHeaders("Set-Cookie")).hasSize(2)
                .noneMatch(c->c.startsWith("ENTRA_PIF_EAM=") || c.startsWith("ENTRA_PIF_TR_RECENT=7;"));
    }
}
