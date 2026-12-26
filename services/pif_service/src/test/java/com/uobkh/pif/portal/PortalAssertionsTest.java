package com.uobkh.pif.portal;

import com.nimbusds.jose.*;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.*;
import com.uobkh.pif.common.*;
import java.nio.file.*;
import java.time.Instant;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockHttpServletRequest;
import static org.assertj.core.api.Assertions.*;

class PortalAssertionsTest {
    @TempDir Path temp;
    PortalAssertionFixture fixture;
    @BeforeEach void setup() throws Exception {fixture=new PortalAssertionFixture(temp);}
    Map<String,Object> actor(String portal) {return PortalAssertionFixture.actor(portal,"entra",PortalAuthenticationTest.TENANT,PortalAuthenticationTest.OBJECT);}
    MockHttpServletRequest request(String method,String target,String token) {
        var request=new MockHttpServletRequest(method,target.split("\\?",2)[0]);
        if(target.contains("?"))request.setQueryString(target.split("\\?",2)[1]);
        request.addHeader(PortalAssertions.HEADER,"Bearer "+token);return request;
    }
    void rejected(MockHttpServletRequest request) {
        assertThatThrownBy(()->fixture.verifier().authenticate(request)).isInstanceOf(ApiException.class)
                .satisfies(e->assertThat(((ApiException)e).status().value()).isEqualTo(401));
    }
    @ParameterizedTest @ValueSource(strings={"tr","eam"})
    void acceptsOnlyGatewaySignedAppBoundIdentity(String portal) throws Exception {
        String path="/api/portal/"+portal+"/session?page=1";
        var request=request("GET",path,fixture.token("GET",path,actor(portal)));
        var identity=fixture.verifier().authenticate(request);
        assertThat(identity.path("application").asString()).isEqualTo("pif-"+portal);
        assertThat(identity.path("oid").asString()).isEqualTo(PortalAuthenticationTest.OBJECT);
    }
    @Test void receiverNeedsOnlyThePinnedGatewayPublicKey() throws Exception {
        Files.writeString(fixture.trustFile,fixture.json.writeValueAsString(Map.of("gateway",fixture.keys.get("gateway").toPublicJWK().toJSONObject())));
        var env=new org.springframework.mock.env.MockEnvironment().withProperty("FEATURE_TRUST_FILE",fixture.trustFile.toString());
        var verifier=new PortalAssertions(env,fixture.json);
        String target="/api/portal/tr/session";
        var identity=verifier.authenticate(request("GET",target,fixture.token("GET",target,actor("tr"))));
        assertThat(identity.path("oid").asString()).isEqualTo(PortalAuthenticationTest.OBJECT);
    }
    @Test void unrelatedPeerEntriesNeverBecomeDependenciesOrTrust() throws Exception {
        Files.writeString(fixture.trustFile,fixture.json.writeValueAsString(Map.of(
                "gateway",fixture.keys.get("gateway").toPublicJWK().toJSONObject(),"export","not-a-key")));
        String target="/api/portal/tr/session";
        assertThat(fixture.verifier().authenticate(request("GET",target,fixture.token("GET",target,actor("tr"))))
                .path("oid").asString()).isEqualTo(PortalAuthenticationTest.OBJECT);
    }
    @ParameterizedTest @ValueSource(strings={"missing","private","wrong-curve"})
    void gatewayTrustMustBePublicPinnedP256(String mode) throws Exception {
        Map<String,Object> document=switch(mode) {
            case "missing" -> Map.of("export",fixture.keys.get("export").toPublicJWK().toJSONObject());
            case "private" -> Map.of("gateway",fixture.keys.get("gateway").toJSONObject());
            default -> Map.of("gateway",new com.nimbusds.jose.jwk.gen.ECKeyGenerator(com.nimbusds.jose.jwk.Curve.P_384).generate().toPublicJWK().toJSONObject());
        };
        Files.writeString(fixture.trustFile,fixture.json.writeValueAsString(document));
        String target="/api/portal/tr/session";
        assertThatThrownBy(()->fixture.verifier().authenticate(request("GET",target,fixture.token("GET",target,actor("tr")))))
                .isInstanceOf(ApiException.class).satisfies(e->assertThat(((ApiException)e).status().value()).isEqualTo(503));
    }
    @ParameterizedTest @ValueSource(strings={"audience","multi-audience","issuer","subject","kid","peer","signature","type","algorithm",
            "expired","future-iat","future-nbf","long","missing-exp","missing-iat","missing-nbf","missing-jti","missing-actor",
            "method","path","query","application","missing-application","jku"})
    void rejectsForgedUnboundOrInvalidAssertions(String mode) throws Exception {
        String target="/api/portal/tr/session?page=1";
        var claims=fixture.claims("GET",target,actor("tr"));
        var header=new JWSHeader.Builder(JWSAlgorithm.ES256).type(new JOSEObjectType("workbench-feature+jwt")).keyID("gateway");
        var signer=fixture.keys.get("gateway");Instant now=Instant.now();
        switch(mode) {
            case "audience" -> claims.audience("client360");
            case "multi-audience" -> claims.audience(List.of("pif-service","client360"));
            case "issuer" -> claims.issuer("untrusted");
            case "subject" -> claims.subject("export");
            case "kid" -> header.keyID("unregistered");
            case "peer" -> {header.keyID("export");claims.issuer("workbench-feature:export").subject("export");signer=fixture.keys.get("export");}
            case "signature" -> signer=fixture.keys.get("export");
            case "type" -> header.type(new JOSEObjectType("workbench-service+jwt"));
            case "expired" -> claims.issueTime(Date.from(now.minusSeconds(90))).notBeforeTime(Date.from(now.minusSeconds(90))).expirationTime(Date.from(now.minusSeconds(30)));
            case "future-iat" -> claims.issueTime(Date.from(now.plusSeconds(30))).expirationTime(Date.from(now.plusSeconds(60)));
            case "future-nbf" -> claims.notBeforeTime(Date.from(now.plusSeconds(30)));
            case "long" -> claims.expirationTime(Date.from(now.plusSeconds(3600)));
            case "missing-exp" -> claims.expirationTime(null);
            case "missing-iat" -> claims.issueTime(null);
            case "missing-nbf" -> claims.notBeforeTime(null);
            case "missing-jti" -> claims.jwtID(null);
            case "missing-actor" -> claims.claim("actor",null);
            case "method" -> claims.claim("method","POST");
            case "path" -> claims.claim("target","/api/portal/tr/orders?page=1");
            case "query" -> claims.claim("target","/api/portal/tr/session?page=2");
            case "application" -> claims.claim("actor",actor("eam"));
            case "missing-application" -> {var actor=new HashMap<>(actor("tr"));actor.remove("application");claims.claim("actor",actor);}
            case "jku" -> header.jwkURL(java.net.URI.create("https://untrusted.example/keys"));
        }
        String token;
        if(mode.equals("algorithm")) {
            var jwt=new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.HS256).type(new JOSEObjectType("workbench-feature+jwt")).keyID("gateway").build(),claims.build());
            jwt.sign(new MACSigner("s".repeat(32)));token=jwt.serialize();
        } else token=fixture.sign(claims,header.build(),signer);
        rejected(request("GET",target,token));
    }
    @Test void actualRequestMethodPathAndRawQueryCannotBeChanged() throws Exception {
        String target="/api/portal/tr/session?filter=a%20b";
        String token=fixture.token("GET",target,actor("tr"));
        rejected(request("POST",target,token));rejected(request("GET","/api/portal/eam/session?filter=a%20b",token));
        rejected(request("GET","/api/portal/tr/session?filter=a+b",token));
    }
    @Test void validAssertionCannotCarryRetiredHeadersOrDuplicateAuthorization() throws Exception {
        String target="/api/portal/tr/session";String token=fixture.token("GET",target,actor("tr"));
        for(String header:List.of(GatewayAuthentication.KEY,GatewayAuthentication.IDENTITY)) {
            var request=request("GET",target,token);request.addHeader(header,"valid-looking-legacy-material");rejected(request);
        }
        var request=request("GET",target,token);request.addHeader(PortalAssertions.HEADER,"Bearer "+token);rejected(request);
    }
    @Test void missingOrPrivateTrustMaterialFailsClosed() throws Exception {
        var trust=fixture.json.readTree(Files.readString(fixture.trustFile));
        var bad=new LinkedHashMap<String,Object>();for(String id:fixture.keys.keySet())bad.put(id,fixture.keys.get(id).toPublicJWK().toJSONObject());
        bad.put("gateway",fixture.keys.get("gateway").toJSONObject());Files.writeString(fixture.trustFile,fixture.json.writeValueAsString(bad));
        var request=request("GET","/api/portal/tr/session",fixture.token("GET","/api/portal/tr/session",actor("tr")));
        assertThatThrownBy(()->fixture.verifier().authenticate(request)).isInstanceOf(ApiException.class)
                .satisfies(e->assertThat(((ApiException)e).status().value()).isEqualTo(503));
    }
    @ParameterizedTest @ValueSource(strings={"/api/pif-test/config","/api/portal/tr/../eam/session","/api/portal/tr/%2e%2e/eam/session"})
    void portalSignerHasNoOtherApiPermission(String path) throws Exception {
        rejected(request("GET",path,fixture.token("GET",path,actor("tr"))));
    }
}
