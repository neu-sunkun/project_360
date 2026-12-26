package com.workbench.servicebridge;

import static org.junit.jupiter.api.Assertions.*;
import com.nimbusds.jose.crypto.ECDSASigner;
import com.nimbusds.jwt.*;
import com.workbench.cdb.WorkspaceController;
import com.workbench.security.User;
import com.workbench.shared.*;
import java.nio.file.*;
import java.time.Instant;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.web.*;

class CdbChannelTest {
  @TempDir Path temp;
  FeatureTestCredentials fixture;
  User user = new User("entra", "fixture-user", "Reviewer", null, List.of("reviewer"), Map.of("tid","fixture-tenant"), "");
  @BeforeEach void setup() throws Exception { fixture = new FeatureTestCredentials(temp); }
  MockHttpServletRequest request() { return fixture.request("gateway","cdb","GET","/api/cdb/workspace",user); }
  @Test void clientComplianceIsAnExactReadOnlyGatewayRoute(){
    var request=fixture.request("gateway","cdb","GET","/api/cdb/clients/920001/accounts?page=1",user);
    assertEquals(user.oid(),fixture.channel("cdb").authenticate(request).oid());
    request.setQueryString("page=2");denied(request,401);
    assertFalse(ServiceChannel.allowed("gateway","cdb","POST","/api/cdb/clients/920001/accounts"));
    assertFalse(ServiceChannel.allowed("export","cdb","GET","/api/cdb/clients/920001/accounts"));
    assertFalse(ServiceChannel.allowed("gateway","cdb","GET","/api/cdb/clients/not-an-id/accounts"));
  }
  @Test void signedGatewayUserReachesReviewContractThroughFilter() throws Exception {
    var response = new MockHttpServletResponse();
    new ServiceAuthentication(fixture.channel("cdb")).doFilter(request(),response,(req,res)-> {
      assertEquals(user.oid(),User.from((jakarta.servlet.http.HttpServletRequest)req).oid());
      var result=Json.object(new WorkspaceController(null,null,null).workspace((jakarta.servlet.http.HttpServletRequest)req));
      assertEquals("cdb",result.get("service")); assertEquals("LIVE_READ_ONLY",result.get("mode"));
      assertEquals(false,result.get("operationalFeatures")); assertEquals(6,Json.array(result.get("accountTypes")).size());
    });
    assertEquals(200,response.getStatus()); assertEquals("no-store",response.getHeader("Cache-Control"));
  }
  @Test void directBrowserAndRetiredIdentityHeadersCannotAuthenticate() {
    var unsigned = new MockHttpServletRequest("GET","/api/cdb/workspace");
    unsigned.addHeader("X-Workbench-Identity","forged");
    assertEquals(401,assertThrows(ApiException.class,()->fixture.channel("cdb").authenticate(unsigned)).status);
    var signed=request(); signed.addHeader("X-Workbench-Service-Key","forged");
    assertEquals(401,assertThrows(ApiException.class,()->fixture.channel("cdb").authenticate(signed)).status);
  }
  @Test void assertionBindsDestinationMethodPathQueryAndUser() {
    var r=request();r.setMethod("POST");denied(r,401);
    r=request();r.setRequestURI("/api/cdb/accounts");denied(r,401);
    r=request();r.setQueryString("other=1");denied(r,401);
    var noUser=fixture.request("gateway","cdb","GET","/api/cdb/workspace",null);denied(noUser,401);
  }
  @Test void invalidLifetimeAudienceAndNonGatewaySignaturesFail() throws Exception {
    for (String change:List.of("expired","audience","signature")) {
      var r=request();var original=SignedJWT.parse(r.getHeader(ServiceChannel.AUTHORIZATION).substring(7));
      var claims=new JWTClaimsSet.Builder(original.getJWTClaimsSet());
      if(change.equals("expired"))claims.issueTime(Date.from(Instant.now().minusSeconds(90))).expirationTime(Date.from(Instant.now().minusSeconds(30)));
      if(change.equals("audience"))claims.audience("inhousesystems");
      var changed=new SignedJWT(original.getHeader(),claims.build());
      changed.sign(new ECDSASigner(fixture.keys.get(change.equals("signature")?"cdb":"gateway")));
      r.removeHeader(ServiceChannel.AUTHORIZATION);r.addHeader(ServiceChannel.AUTHORIZATION,"Bearer "+changed.serialize());denied(r,401);
    }
  }
  @Test void noWriteOrPeerPermissionsAreGranted() {
    for(String method:List.of("POST","PUT","PATCH","DELETE"))
      assertEquals(403,assertThrows(ApiException.class,()->fixture.channel("gateway").token("cdb",method,"/api/cdb/workspace",user)).status);
    assertEquals(403,assertThrows(ApiException.class,()->fixture.channel("gateway").token("cdb","GET","/api/cdb/import",user)).status);
    assertEquals(403,assertThrows(ApiException.class,()->fixture.channel("cdb").token("gateway","POST","/internal/features/export-notification",null)).status);
  }
  @Test void allLiveReadsAreBoundAndWritesRemainDenied() {
    var paths=new ArrayList<>(List.of("/api/cdb/accounts?type=joint&limit=25", "/api/cdb/history?type=individual", "/api/cdb/reports?type=corporate"));
    for(String type:List.of("individual","joint","corporate","third-party","estate-trustee","da-sub")) {
      String path="/api/cdb/accounts/"+type+"/00000000-0000-0000-0000-000000000001";
      paths.add(path);paths.add(path+"/related?holder=00000000-0000-0000-0000-000000000002");
    }
    for(String path:paths) {
      assertNotNull(fixture.channel("gateway").token("cdb","GET",path,user));
      for(String method:List.of("POST","PUT","PATCH","DELETE"))
        assertEquals(403,assertThrows(ApiException.class,()->fixture.channel("gateway").token("cdb",method,path,user)).status);
    }
  }
  @Test void readinessRequiresValidPinnedCredentials() throws Exception {
    fixture.channel("cdb").ready();Files.delete(temp.resolve("cdb.jwk"));
    assertEquals(503,assertThrows(ApiException.class,()->fixture.channel("cdb").ready()).status);
  }
  @Test void onlyExactAuthenticatedCreateAndChangePathsAreGranted(){
    for(String type:List.of("individual","joint","corporate","third-party","estate-trustee","da-sub"))for(String path:List.of("/api/cdb/accounts/"+type,"/api/cdb/accounts/"+type+"/00000000-0000-0000-0000-000000000001/changes")){
      var signed=fixture.request("gateway","cdb","POST",path,user);assertEquals(user.oid(),fixture.channel("cdb").authenticate(signed).oid());
      signed.setMethod("DELETE");denied(signed,401);
      assertEquals(403,assertThrows(ApiException.class,()->fixture.channel("gateway").token("cdb","PUT",path,user)).status);
      assertEquals(401,assertThrows(ApiException.class,()->fixture.channel("cdb").authenticate(new MockHttpServletRequest("POST",path))).status);
    }
    assertEquals(403,assertThrows(ApiException.class,()->fixture.channel("gateway").token("cdb","POST","/api/cdb/accounts/individual/import",user)).status);
  }
  void denied(MockHttpServletRequest request,int status) { assertEquals(status,assertThrows(ApiException.class,()->fixture.channel("cdb").authenticate(request)).status); }
}

