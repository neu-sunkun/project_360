package com.workbench.servicebridge;

import static org.junit.jupiter.api.Assertions.*;
import com.nimbusds.jose.*;
import com.nimbusds.jose.crypto.ECDSASigner;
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
  private static final String ORDER_ID = "00000000-0000-0000-0000-000000000001";

  @Test void userProofHasExactClaims() throws Exception {
    var channel=fixture.channel("gateway");
    var portal=new User("entra","fixture-user","Fixture",null,List.of(),
        Map.of("tid","fixture-tenant","application","pif-tr"),"");
    var proofs=Map.of("/api/portal/tr/orders/"+ORDER_ID+"/submit?version=2",portal,
        "/api/pif-test/reviews/orders/"+ORDER_ID+"/submit?version=2",user());
    var ids=new java.util.HashSet<String>();
    for(var proof:proofs.entrySet()) {
      var jwt=SignedJWT.parse(channel.userProof("POST",proof.getKey(),proof.getValue()));
      assertEquals(Map.of("alg","ES256","typ","workbench-user-proof+jwt","kid","gateway"),jwt.getHeader().toJSONObject());
      assertTrue(jwt.verify(new com.nimbusds.jose.crypto.ECDSAVerifier(fixture.keys.get("gateway").toPublicJWK())));
      var claims=jwt.getJWTClaimsSet();
      assertEquals("workbench-feature:gateway",claims.getIssuer());
      assertEquals("gateway",claims.getSubject());
      assertEquals(List.of("workflow-service"),claims.getAudience());
      assertEquals(claims.getIssueTime(),claims.getNotBeforeTime());
      assertEquals(60_000,claims.getExpirationTime().getTime()-claims.getIssueTime().getTime());
      assertTrue(ids.add(java.util.UUID.fromString(claims.getJWTID()).toString()));
      assertEquals(Map.of("method","POST","target",proof.getKey()),claims.getClaim("action"));
      assertEquals(Map.of("oid","fixture-user","tid","fixture-tenant",
          "application",proof.getValue()==portal?"pif-tr":"workbench"),claims.getClaim("actor"));
      assertEquals(java.util.Set.of("iss","sub","aud","iat","nbf","exp","jti","action","actor"),claims.getClaims().keySet());
    }
  }

  @Test void userProofRefusedForUnlistedRoute() {
    var channel=fixture.channel("gateway");
    var routes=Map.of("/api/portal/tr/orders/"+ORDER_ID,"GET",
        "/api/portal/tr/orders/"+ORDER_ID+"/submit/x","POST",
        "/api/pif-test/approvals/other/"+ORDER_ID+"/approve","POST",
        "/api/pif-test/approvals/eam/pending","GET",
        "/api/portal/tr/orders/"+"-".repeat(36)+"/submit","POST");
    routes.forEach((path,method)->assertEquals(403,
        assertThrows(ApiException.class,()->channel.userProof(method,path,user())).status));
  }

  @Test void approvalRouteIsListed() {
    for(String kind:List.of("eam","client"))
      assertDoesNotThrow(()->fixture.channel("gateway").userProof("POST",
          "/api/pif-test/approvals/"+kind+"/"+ORDER_ID+"/approve",user()));
  }

  @Test void workflowCommandsRequireVerifiedUserAndGatewaySigner() {
    String target="/api/pif-test/reviews/orders/"+ORDER_ID+"/ops-decision";
    var channel=fixture.channel("gateway");
    for(User invalid:List.of(new User("entra","fixture-user",null,null,List.of(),Map.of(),""),
        new User("entra","",null,null,List.of(),Map.of("tid","fixture-tenant"),""),
        new User("bypass","fixture-user",null,null,List.of(),Map.of("tid","fixture-tenant"),""),
        new User("entra","fixture-user",null,null,List.of(),Map.of("tid","fixture-tenant","application","other"),"")))
      assertEquals(403,assertThrows(ApiException.class,()->channel.userProof("POST",target,invalid)).status);
    assertEquals(403,assertThrows(ApiException.class,()->fixture.channel("pif-service").userProof("POST",target,user())).status);
    assertTrue(WorkflowCommandRoutes.matches("PUT","/api/portal/tr/orders/"+ORDER_ID+"/fields"));
    assertTrue(WorkflowCommandRoutes.matches("PUT","/api/pif-test/reviews/orders/"+ORDER_ID+"/fields"));
    assertFalse(WorkflowCommandRoutes.matches("POST","/api/portal/tr/orders/"+ORDER_ID+"/fields"));
  }
  @TempDir Path temp;
  FeatureTestCredentials fixture;
  @BeforeEach void setup() throws Exception { fixture=new FeatureTestCredentials(temp); }
  @Test void gatewayActorIsSignedAndOnlyRequiredContextIsForwarded(){
    var r=fixture.request("gateway","client360","GET","/api/client-information/clients?size=2",user());
    var restored=fixture.channel("client360").authenticate(r);
    assertEquals(user().ownerKey(),restored.ownerKey());assertEquals("Fixture User",restored.actionName());
    assertEquals(List.of("reviewer"),restored.roles());assertEquals(Map.of("tid","fixture-tenant"),restored.claims());assertEquals("",restored.sessionKey());
  }
  @Test void portalAssertionsBindTheApplicationAndDestination() throws Exception {
    var portal=new User("entra","fixture-user","Fixture User",null,List.of(),Map.of("tid","fixture-tenant","application","pif-tr"),"");
    String token=fixture.channel("gateway").token("pif-service","GET","/api/portal/tr/orders?size=2",portal);
    var jwt=SignedJWT.parse(token);assertEquals(List.of("pif-service"),jwt.getJWTClaimsSet().getAudience());
    assertEquals("pif-tr",Json.object(jwt.getJWTClaimsSet().getClaim("actor")).get("application"));
    assertEquals(60_000,jwt.getJWTClaimsSet().getExpirationTime().getTime()-jwt.getJWTClaimsSet().getIssueTime().getTime());
  }
  @Test void pifServiceIsReceiveOnlyAndPortalIdentityCannotCrossApplications() throws Exception {
    var tr=new User("entra","fixture-user","Fixture User",null,List.of(),Map.of("tid","fixture-tenant","application","pif-tr"),"");
    var request=fixture.request("gateway","pif-service","GET","/api/portal/tr/session",tr);
    assertEquals(tr.oid(),fixture.channel("pif-service").authenticate(request).oid());
    assertEquals(403,assertThrows(ApiException.class,()->fixture.channel("gateway").token("pif-service","GET","/api/portal/eam/session",tr)).status);
    assertEquals(403,assertThrows(ApiException.class,()->fixture.channel("gateway").token("pif-service","GET","/api/portal/tr/session",null)).status);
    assertEquals(403,assertThrows(ApiException.class,()->fixture.channel("pif-service").token("client360","GET","/api/client-information/clients",null)).status);
    assertEquals(403,assertThrows(ApiException.class,()->fixture.channel("export").token("pif-service","GET","/api/portal/tr/session",null)).status);
    assertEquals(403,assertThrows(ApiException.class,()->fixture.channel("gateway").token("pif-service","GET","/api/pif-test/config",tr)).status);
    alter(request,"gateway",b->b.claim("actor",Json.map("provider","entra","oid",tr.oid(),"application","pif-eam")),null);
    assertEquals(401,assertThrows(ApiException.class,()->fixture.channel("pif-service").authenticate(request)).status);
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
  void denied(MockHttpServletRequest r,int status){assertEquals(status,assertThrows(ApiException.class,()->fixture.channel("client360").authenticate(r)).status);}
  void alter(MockHttpServletRequest r,String signer,java.util.function.Consumer<JWTClaimsSet.Builder> change,JOSEObjectType type) throws Exception {
    var original=SignedJWT.parse(r.getHeader(ServiceChannel.AUTHORIZATION).substring(7));var b=new JWTClaimsSet.Builder(original.getJWTClaimsSet());change.accept(b);
    var h=new JWSHeader.Builder(JWSAlgorithm.ES256).keyID(signer).type(type==null?ServiceChannel.TYPE:type).build();var changed=new SignedJWT(h,b.build());
    changed.sign(new ECDSASigner(fixture.keys.get(signer)));r.removeHeader(ServiceChannel.AUTHORIZATION);r.addHeader(ServiceChannel.AUTHORIZATION,"Bearer "+changed.serialize());
  }
  static User user(){return new User("entra","fixture-user","Fixture User","fixture@example.invalid",List.of("reviewer"),Map.of("tid","fixture-tenant","unneeded","omitted"),"private-session");}
}
