package com.workbench.servicebridge;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.workbench.security.User;
import com.workbench.shared.ApiException;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.web.*;
class ServiceAuthenticationTest {
 @TempDir Path temp;
 @Test void apiNeedsGatewaySignatureAndActorWhileHealthRemainsPublic() throws Exception {
  var fixture=new FeatureTestCredentials(temp);var filter=new ServiceAuthentication(fixture.channel("client360"),mock(ServiceTokenVerifier.class));var passed=new AtomicInteger();
  var missing=new MockHttpServletRequest("GET","/api/client-information/clients");var response=new MockHttpServletResponse();
  filter.doFilter(missing,response,(r,s)->passed.incrementAndGet());assertEquals(401,response.getStatus());assertEquals(0,passed.get());
  var noActor=fixture.request("gateway","client360","GET","/api/client-information/clients",null);response=new MockHttpServletResponse();
  filter.doFilter(noActor,response,(r,s)->passed.incrementAndGet());assertEquals(401,response.getStatus());assertEquals(0,passed.get());
  var valid=fixture.request("gateway","client360","GET","/api/client-information/clients",ServiceChannelTest.user());
  filter.doFilter(valid,new MockHttpServletResponse(),(r,s)->passed.incrementAndGet());assertEquals(1,passed.get());assertEquals("fixture-user",((User)valid.getAttribute("user")).oid());
  assertNull(valid.getAttribute(ServiceTokenVerifier.CALLER));
  filter.doFilter(new MockHttpServletRequest("GET","/health"),new MockHttpServletResponse(),(r,s)->passed.incrementAndGet());assertEquals(2,passed.get());
 }

 @Test void pifRoutesTakeOnlyTheServiceJwtNeverTheFeatureCredential() throws Exception {
  var fixture=new FeatureTestCredentials(temp);var verifier=mock(ServiceTokenVerifier.class);
  var filter=new ServiceAuthentication(fixture.channel("mastersearch"),verifier);var passed=new AtomicInteger();
  // A signed gateway feature credential with a user is not a substitute for the service JWT. (The gateway may not
  // even sign for /internal/pif, so a credential minted for a permitted route is attached instead.)
  when(verifier.verifyPifDirectory(any())).thenThrow(new ApiException(401,"Valid service credential required"));
  var signed=fixture.request("gateway","mastersearch","GET","/api/master-search/eam",ServiceChannelTest.user());
  var request=new MockHttpServletRequest("GET","/internal/pif/dealers");
  request.addHeader(ServiceChannel.AUTHORIZATION,signed.getHeader(ServiceChannel.AUTHORIZATION));
  var response=new MockHttpServletResponse();
  filter.doFilter(request,response,(r,s)->passed.incrementAndGet());
  assertEquals(401,response.getStatus());assertEquals(0,passed.get());assertNull(request.getAttribute(ServiceTokenVerifier.CALLER));
  // Unconfigured verifier: fail closed even with the feature credential.
  reset(verifier);when(verifier.verifyPifDirectory(any())).thenThrow(new ApiException(503,"Service credential verification is not configured"));
  response=new MockHttpServletResponse();filter.doFilter(request,response,(r,s)->passed.incrementAndGet());
  assertEquals(503,response.getStatus());assertEquals(0,passed.get());
  // Verified service JWT: passes without any feature credential, records the caller and no user.
  reset(verifier);when(verifier.verifyPifDirectory(any())).thenReturn("pif-service");
  var jwtOnly=new MockHttpServletRequest("GET","/internal/pif/accounts/000123");response=new MockHttpServletResponse();
  filter.doFilter(jwtOnly,response,(r,s)->passed.incrementAndGet());
  assertEquals(1,passed.get());assertEquals("pif-service",jwtOnly.getAttribute(ServiceTokenVerifier.CALLER));assertNull(jwtOnly.getAttribute("user"));
  // The JWT never opens other routes.
  var other=new MockHttpServletRequest("GET","/api/master-search/eam");response=new MockHttpServletResponse();
  filter.doFilter(other,response,(r,s)->passed.incrementAndGet());assertEquals(401,response.getStatus());assertEquals(1,passed.get());
 }

 @Test void pifRoutesRefusePathsTheContainerCouldNormaliseElsewhere() throws Exception {
  var fixture=new FeatureTestCredentials(temp);var verifier=mock(ServiceTokenVerifier.class);when(verifier.verifyPifDirectory(any())).thenReturn("pif-service");
  var filter=new ServiceAuthentication(fixture.channel("mastersearch"),verifier);var passed=new AtomicInteger();
  for(String uri:List.of("/internal/pif/../api/master-search/eam","/internal/pif/%2e%2e/api/master-search/eam","/internal/pif/%2E%2E/api",
      "/internal/pif/accounts/1;jsessionid=x","/internal/pif//dealers","/internal/pif/accounts/1%2F2","/internal/pif/a\\b")) {
   var response=new MockHttpServletResponse();
   filter.doFilter(new MockHttpServletRequest("GET",uri),response,(r,s)->passed.incrementAndGet());
   assertEquals(400,response.getStatus(),uri);
  }
  assertEquals(0,passed.get());verifyNoInteractions(verifier);
  assertFalse(ServiceAuthentication.serviceJwtRoute("/internal/pifx"));assertFalse(ServiceAuthentication.serviceJwtRoute("/api/internal/pif/dealers"));
  assertTrue(ServiceAuthentication.serviceJwtRoute("/internal/pif"));assertTrue(ServiceAuthentication.serviceJwtRoute("/internal/pif/dealers"));
 }
}
