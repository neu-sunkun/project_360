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
  static final String CONTACT="/internal/accounts/000123/contact";
  @Test void theContactCallerMayOnlyReadAnAccountContactFromClient360() throws Exception {
    var client360=fixture.channel("client360");
    for(String path:List.of(CONTACT,"/internal/accounts/A-1%20B/contact"))
      assertNull(client360.authenticate(fixture.request("pif-service","client360","GET",path,null)),path);
    // The sender refuses to sign anything else, including a user.
    var caller=fixture.channel("pif-service");
    for(var route:List.of(List.of("client360","POST",CONTACT),List.of("client360","GET","/internal/account-scope"),
        List.of("client360","GET","/api/client-information/clients"),List.of("client360","GET","/internal/accounts/000123"),
        List.of("client360","GET","/internal/accounts//contact"),List.of("client360","GET","/internal/accounts/1/2/contact"),
        List.of("client360","GET","/internal/accounts/../contact"),List.of("client360","GET","/internal/accounts/1%2F2/contact"),
        List.of("client360","GET","/internal/accounts/1;x/contact"),List.of("client360","GET",CONTACT+"/x"),
        List.of("mastersearch","GET","/internal/accounts/000123/contact"),List.of("gateway","POST","/internal/features/export-notification")))
      assertEquals(403,assertThrows(ApiException.class,()->caller.token(route.get(0),route.get(1),route.get(2),null)).status,route.toString());
    assertEquals(403,assertThrows(ApiException.class,()->caller.token("client360","GET",CONTACT,user())).status);
    // The receiver enforces the same rule even when the signer bypasses its own checks.
    var other=fixture.request("pif-service","client360","GET",CONTACT,null);
    alter(other,"pif-service",b->b.claim("target","/internal/account-scope"),null);other.setRequestURI("/internal/account-scope");
    assertEquals(403,assertThrows(ApiException.class,()->client360.authenticate(other)).status);
    var post=fixture.request("pif-service","client360","GET",CONTACT,null);
    alter(post,"pif-service",b->b.claim("method","POST"),null);post.setMethod("POST");
    assertEquals(403,assertThrows(ApiException.class,()->client360.authenticate(post)).status);
    var api=fixture.request("pif-service","client360","GET",CONTACT,null);
    alter(api,"pif-service",b->b.claim("target","/api/client-information/clients"),null);api.setRequestURI("/api/client-information/clients");
    assertEquals(403,assertThrows(ApiException.class,()->client360.authenticate(api)).status);
    var actor=fixture.request("pif-service","client360","GET",CONTACT,null);
    alter(actor,"pif-service",b->b.claim("actor",ServiceChannel.actor(user())),null);
    assertEquals(401,assertThrows(ApiException.class,()->client360.authenticate(actor)).status);
    var audience=fixture.request("pif-service","client360","GET",CONTACT,null);
    alter(audience,"pif-service",b->b.audience("mastersearch"),null);
    assertEquals(401,assertThrows(ApiException.class,()->client360.authenticate(audience)).status);
    // Only client360 accepts the contact caller for this route; another receiver does not.
    assertEquals(401,assertThrows(ApiException.class,()->fixture.channel("mastersearch").authenticate(fixture.request("pif-service","client360","GET",CONTACT,null))).status);
  }
  Map<String,Object> trust() throws Exception {return Json.object(Json.decode(Files.readString(temp.resolve("trust.json"))));}
  void trust(Map<String,Object> document) throws Exception {Files.writeString(temp.resolve("trust.json"),Json.encode(document));}
  @Test void theSharedRegistryLoadsWithAllSixServices() throws Exception {
    assertEquals(ServiceChannel.SERVICES, trust().keySet());
    var client360 = fixture.channel("client360");
    client360.ready();
    var contact=fixture.request("pif-service","client360","GET",CONTACT,null);
    assertNull(client360.authenticate(contact));
  }
  @Test void anyOtherRegistryShapeFailsClosed() throws Exception {
    var six = trust();
    var unknownKey = new ECKeyGenerator(Curve.P_256).keyID("unknown-service").generate().toPublicJWK().toJSONObject();
    var extra = new LinkedHashMap<>(six);
    extra.put("unknown-service", unknownKey);
    var substituted = new LinkedHashMap<>(extra);
    substituted.remove("pif-service");
    var five = new LinkedHashMap<>(six);
    five.remove("pif-service");
    var missing = new LinkedHashMap<>(six);
    missing.remove("export");
    for (var document : List.of(five, extra, substituted, missing, Map.<String, Object>of())) {
      trust(document);
      assertEquals(503, assertThrows(ApiException.class, () -> fixture.channel("client360").ready()).status,
          document.keySet().toString());
    }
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
  void denied(MockHttpServletRequest r,int status){assertEquals(status,assertThrows(ApiException.class,()->fixture.channel("client360").authenticate(r)).status);}
  void alter(MockHttpServletRequest r,String signer,java.util.function.Consumer<JWTClaimsSet.Builder> change,JOSEObjectType type) throws Exception {
    var original=SignedJWT.parse(r.getHeader(ServiceChannel.AUTHORIZATION).substring(7));var b=new JWTClaimsSet.Builder(original.getJWTClaimsSet());change.accept(b);
    var h=new JWSHeader.Builder(JWSAlgorithm.ES256).keyID(signer).type(type==null?ServiceChannel.TYPE:type).build();var changed=new SignedJWT(h,b.build());
    changed.sign(new ECDSASigner(fixture.keys.get(signer)));r.removeHeader(ServiceChannel.AUTHORIZATION);r.addHeader(ServiceChannel.AUTHORIZATION,"Bearer "+changed.serialize());
  }
  static User user(){return new User("entra","fixture-user","Fixture User","fixture@example.invalid",List.of("reviewer"),Map.of("tid","fixture-tenant","unneeded","omitted"),"private-session");}
}
