package com.workbench.servicebridge;

import static org.junit.jupiter.api.Assertions.*;
import com.nimbusds.jose.*;
import com.nimbusds.jose.crypto.ECDSASigner;
import com.nimbusds.jose.jwk.Curve;
import com.nimbusds.jose.jwk.gen.ECKeyGenerator;
import com.nimbusds.jwt.*;
import com.workbench.security.User;
import com.workbench.shared.*;
import java.nio.file.*;
import java.time.Instant;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.web.MockHttpServletRequest;

class ServiceChannelTest {
  @TempDir Path temp;
  FeatureTestCredentials fixture;
  @BeforeEach void setup() throws Exception { fixture=new FeatureTestCredentials(temp); }
  @Test void gatewayActorIsSignedAndOnlyRequiredContextIsForwarded(){
    var r=fixture.request("gateway","client360","GET","/api/client-information/clients?size=2",user());
    var restored=fixture.channel("client360").authenticate(r);
    assertEquals(user().ownerKey(),restored.ownerKey());assertEquals("Fixture User",restored.actionName());
    assertEquals(List.of("reviewer"),restored.roles());assertEquals(Map.of("tid","fixture-tenant"),restored.claims());assertEquals("",restored.sessionKey());
  }
  @Test void oldCommonKeyAndUnsignedIdentityNoLongerEstablishTrust(){
    var r=new MockHttpServletRequest("GET","/api/client-information/clients");
    r.addHeader(ServiceChannel.KEY,"a".repeat(43));r.addHeader(ServiceChannel.IDENTITY,"forged");denied(r,401);
    var valid=fixture.request("gateway","client360","GET","/api/client-information/clients",user());
    valid.addHeader(ServiceChannel.IDENTITY,"forged");denied(valid,401);
  }
  @Test void assertionsAreBoundToAudienceMethodPathAndQuery(){
    var r=fixture.request("gateway","client360","GET","/api/client-information/clients?size=2",user());
    assertEquals(401,assertThrows(ApiException.class,()->fixture.channel("export").authenticate(r)).status);
    r.setMethod("DELETE");denied(r,401);r.setMethod("GET");r.setQueryString("size=100");denied(r,401);
    r.setQueryString("size=2");r.setRequestURI("/api/client-information/accounts");denied(r,401);
  }
  @Test void separatePrivateKeysCannotForgeGatewayOrUsers() throws Exception {
    var r=fixture.request("gateway","client360","GET","/api/client-information/clients",user());
    var jwt=SignedJWT.parse(r.getHeader(ServiceChannel.AUTHORIZATION).substring(7));
    jwt=new SignedJWT(jwt.getHeader(),jwt.getJWTClaimsSet());jwt.sign(new ECDSASigner(fixture.keys.get("export")));
    r.removeHeader(ServiceChannel.AUTHORIZATION);r.addHeader(ServiceChannel.AUTHORIZATION,"Bearer "+jwt.serialize());denied(r,401);
    assertEquals(403,assertThrows(ApiException.class,()->fixture.channel("export").token("mastersearch","POST","/internal/reports/rows",user())).status);
    assertEquals(403,assertThrows(ApiException.class,()->fixture.channel("export").token("inhousesystems","DELETE","/api/inhouse-systems/pdpa/consents",null)).status);
  }
  @Test void servicePermissionsAllowOnlyExistingCallGraph(){
    for(var route:List.of(
        List.of("export","mastersearch","POST","/internal/reports/rows"),
        List.of("export","inhousesystems","POST","/internal/reports/validate"),
        List.of("mastersearch","client360","GET","/internal/account-scope"),
        List.of("export","gateway","POST","/internal/features/export-notification"),
        List.of("inhousesystems","gateway","POST","/internal/features/pdpa-notification"))){
      assertNull(fixture.channel(route.get(1)).authenticate(fixture.request(route.get(0),route.get(1),route.get(2),route.get(3),null)));
    }
    assertEquals(403,assertThrows(ApiException.class,()->fixture.channel("export").token("gateway","POST","/internal/features/pdpa-notification",null)).status);
    assertEquals(403,assertThrows(ApiException.class,()->fixture.channel("mastersearch").token("inhousesystems","POST","/internal/reports/rows",null)).status);
    assertEquals(403,assertThrows(ApiException.class,()->fixture.channel("client360").token("mastersearch","GET","/api/master-search/history",null)).status);
  }
  @Test void aPeerCannotSmuggleAnActorEvenIntoItsAllowedReportEndpoint() throws Exception {
    var r=fixture.request("export","mastersearch","POST","/internal/reports/rows",null);
    alter(r,"export",b->b.claim("actor",ServiceChannel.actor(user())),null);
    assertEquals(401,assertThrows(ApiException.class,()->fixture.channel("mastersearch").authenticate(r)).status);
  }
  @Test void receiverEnforcesPermissionsEvenWhenSignerBypassesItsOwnChecks() throws Exception {
    var r=fixture.request("export","mastersearch","POST","/internal/reports/rows",null);
    alter(r,"export",b->b.audience("inhousesystems").claim("target","/api/inhouse-systems/pdpa/consents").claim("method","DELETE"),null);
    r.setRequestURI("/api/inhouse-systems/pdpa/consents");r.setMethod("DELETE");
    assertEquals(403,assertThrows(ApiException.class,()->fixture.channel("inhousesystems").authenticate(r)).status);
  }
  @Test void expiredFutureExcessLifetimeWrongIssuerAndTokenTypeAreRejected() throws Exception {
    for(String mode:List.of("expired","future","long","issuer","type")){
      var r=fixture.request("gateway","client360","GET","/api/client-information/clients",user());Instant now=Instant.now();
      alter(r,"gateway",b->{switch(mode){
        case "expired"->b.issueTime(Date.from(now.minusSeconds(90))).notBeforeTime(Date.from(now.minusSeconds(90))).expirationTime(Date.from(now.minusSeconds(30)));
        case "future"->b.issueTime(Date.from(now.plusSeconds(30))).notBeforeTime(Date.from(now.plusSeconds(30))).expirationTime(Date.from(now.plusSeconds(60)));
        case "long"->b.expirationTime(Date.from(now.plusSeconds(3600)));
        case "issuer"->b.issuer("untrusted");default->{} }},mode.equals("type")?new JOSEObjectType("workbench-service+jwt"):null);denied(r,401);
    }
  }
  @Test void missingOrSharedPrivateMaterialFailsClosed() throws Exception {
    Files.delete(temp.resolve("client360.jwk"));assertEquals(503,assertThrows(ApiException.class,()->fixture.channel("client360").ready()).status);
    var trust=Json.object(Json.decode(Files.readString(temp.resolve("trust.json"))));trust.put("gateway",fixture.keys.get("gateway").toJSONObject());
    Files.writeString(temp.resolve("trust.json"),Json.encode(trust));assertEquals(503,assertThrows(ApiException.class,()->fixture.channel("export").ready()).status);
  }
  @Test void trustRegistryAcceptsAllSixPeers() {
    var export = fixture.channel("export");
    export.ready();
    assertNotNull(export.authenticate(fixture.request("gateway","export","GET","/api/exports/reports",user())));
  }
  @Test void trustRegistryWithAnExtraOrMissingPeerFailsClosed() throws Exception {
    var trustFile = temp.resolve("trust.json");
    var original = Files.readString(trustFile);
    for (String peer : List.of("pif-service", "mastersearch")) {
      var trust = Json.object(Json.decode(original));
      trust.remove(peer);
      Files.writeString(trustFile, Json.encode(trust));
      assertEquals(503, assertThrows(ApiException.class, () -> fixture.channel("export").ready()).status, peer);
    }
    var trust = Json.object(Json.decode(original));
    trust.put("cdb", new ECKeyGenerator(Curve.P_256).keyID("cdb").generate().toPublicJWK().toJSONObject());
    Files.writeString(trustFile, Json.encode(trust));
    assertEquals(503, assertThrows(ApiException.class, () -> fixture.channel("export").ready()).status);
  }
  @Test void allTrustRegistryMembersCanLoadMatchingLocalCredentials() {
    for (String id : fixture.keys.keySet()) {
      assertDoesNotThrow(() -> fixture.channel(id).ready(), id);
    }
  }
  @Test void pifServiceIsTrustedButHasNoExportPermission() throws Exception {
    var pif=fixture.keys.get("pif-service");var export=fixture.channel("export");
    for(var route:List.of(List.of("GET","/api/exports/reports"),List.of("POST","/api/exports"),List.of("GET","/api/exports/fixture-id"),
        List.of("POST","/api/exports/fixture-id/cancel"),List.of("POST","/internal/reports/rows"),List.of("POST","/internal/features/export-notification"))){
      var r=new MockHttpServletRequest(route.get(0),route.get(1));
      r.addHeader(ServiceChannel.AUTHORIZATION,"Bearer "+sign(pif,"pif-service","export",route.get(0),route.get(1)));
      assertEquals(403,assertThrows(ApiException.class,()->export.authenticate(r)).status,route.toString());
    }
    assertEquals(403,assertThrows(ApiException.class,()->export.token("pif-service","POST","/internal/reports/rows",null)).status);
    assertEquals(403,assertThrows(ApiException.class,()->export.token("pif-service","POST","/api/exports",null)).status);
  }
  static String sign(com.nimbusds.jose.jwk.ECKey key,String sender,String audience,String method,String target) throws Exception {
    Instant now=Instant.now();
    var claims=new JWTClaimsSet.Builder().issuer("workbench-feature:"+sender).subject(sender).audience(audience)
        .issueTime(Date.from(now)).notBeforeTime(Date.from(now)).expirationTime(Date.from(now.plusSeconds(60)))
        .jwtID(UUID.randomUUID().toString()).claim("method",method).claim("target",target).build();
    var jwt=new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.ES256).type(ServiceChannel.TYPE).keyID(sender).build(),claims);
    jwt.sign(new ECDSASigner(key));return jwt.serialize();
  }
  void denied(MockHttpServletRequest r,int status){assertEquals(status,assertThrows(ApiException.class,()->fixture.channel("client360").authenticate(r)).status);}
  void alter(MockHttpServletRequest r,String signer,java.util.function.Consumer<JWTClaimsSet.Builder> change,JOSEObjectType type) throws Exception {
    var original=SignedJWT.parse(r.getHeader(ServiceChannel.AUTHORIZATION).substring(7));var b=new JWTClaimsSet.Builder(original.getJWTClaimsSet());change.accept(b);
    var h=new JWSHeader.Builder(JWSAlgorithm.ES256).keyID(signer).type(type==null?ServiceChannel.TYPE:type).build();var changed=new SignedJWT(h,b.build());
    changed.sign(new ECDSASigner(fixture.keys.get(signer)));r.removeHeader(ServiceChannel.AUTHORIZATION);r.addHeader(ServiceChannel.AUTHORIZATION,"Bearer "+changed.serialize());
  }
  static User user(){return new User("entra","fixture-user","Fixture User","fixture@example.invalid",List.of("reviewer"),Map.of("tid","fixture-tenant","unneeded","omitted"),"private-session");}
}
