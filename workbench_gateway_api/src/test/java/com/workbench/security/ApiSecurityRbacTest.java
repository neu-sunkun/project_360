package com.workbench.security;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.workbench.rbac.RbacService;
import com.workbench.servicebridge.GraphMailWebhookController;
import com.workbench.shared.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.mock.web.*;

class ApiSecurityRbacTest {
  // Guards compare the raw path while Spring and the upstreams route the decoded one, so no other spelling may pass.
  @Test void disguisedPathsAreRefusedBeforeAnyGuard() throws Exception {
    var filter = new ApiSecurity(new Env(new MockEnvironment()), mock(TokenVerifier.class),
        mock(Sessions.class), mock(RbacService.class));
    String workflow = "/api/services/workflow-platform";
    for (String path : List.of("/%61pi/me", "/ap%69/me", "/%61%70%69/me", "/api;x/me", "//api/me", "/api//me",
        "/%61pi/portal/tr/orders", "/%61pi/notifications/internal/publish",
        workflow + "/%61ctuator/health", workflow + "/api/v1/%69nternal/x", workflow + "/api/v1/%63hanges",
        workflow + "/api/v1/%64elegation", workflow + "/api/v1/tasks;x/1", workflow + "/x/../actuator/health",
        workflow + "/x/./y", workflow + "/api%2Fv1/internal", workflow + "/api%5cv1", workflow + "/%2561ctuator",
        workflow + "/api/v1/a%3Bb", workflow + "/x/..", workflow + "/x/.", workflow + "/a\\\\b", workflow + "/%41ctuator", workflow + "/%5Fx", workflow + "/api/v%31/internal",
        "/api/services/workflow%2dplatform/actuator", "/api/%65xports/1",
        "/ui;aaaaa@fixture.invalid:81/cases/x", "/ui/cases/%2e%2e/x")) {
      var response = new MockHttpServletResponse();
      filter.doFilter(new MockHttpServletRequest("GET", path), response, (req, res) -> fail(path));
      assertEquals(400, response.getStatus(), path);
    }
  }

  @Test void ordinaryEncodedIdentifiersAreStillAccepted() throws Exception {
    var filter = new ApiSecurity(new Env(new MockEnvironment()), mock(TokenVerifier.class),
        mock(Sessions.class), mock(RbacService.class));
    for (String path : List.of("/ui/cases/a%20b", "/ui/cases/a%2Bb%40c%3Ad", "/ui/cases/%E4%B8%AD", "/ui/cases/a~b.c-d_e")) {
      var chain = mock(jakarta.servlet.FilterChain.class);
      var request = new MockHttpServletRequest("GET", path);
      var response = new MockHttpServletResponse();
      filter.doFilter(request, response, chain);
      verify(chain).doFilter(request, response);
    }
  }

  @Test void publicRoutesPassWithoutWorkbenchCredentials() throws Exception {
    var verifier = mock(TokenVerifier.class);
    var sessions = mock(Sessions.class);
    var rbac = mock(RbacService.class);
    var filter = new ApiSecurity(new Env(new MockEnvironment()), verifier, sessions, rbac);
    var routes = Map.of(
        "GET", List.of(
            "/health",
            "/ui/cases/manifest.json",
            "/internal/features/pdpa-notification",
            "/api/uam/jwks.json",
            "/api/service-auth/jwks.json",
            "/api/portal/tr/config",
            "/api/auth/config",
            "/api/auth/entra/login",
            "/api/auth/entra/status",
            "/api/auth/entra/callback/workbench",
            "/api/entra-sync/notifications/fixture"),
        "POST", List.of(
            "/api/service-auth/token",
            GraphMailWebhookController.PATH,
            "/api/pif-mailbox/notifications",
            "/api/pif-mailbox/lifecycle",
            "/api/notifications/internal/case-results",
            "/api/rbac/internal/workflow",
            "/api/rbac/authoring-access"));
    for (var route : routes.entrySet()) {
      for (String path : route.getValue()) {
        var request = new MockHttpServletRequest(route.getKey(), path);
        var chain = mock(jakarta.servlet.FilterChain.class);
        var response = new MockHttpServletResponse();
        filter.doFilter(request, response, chain);
        verify(chain).doFilter(request, response);
      }
    }
    verifyNoInteractions(verifier, sessions, rbac);
  }

  @Test void notificationOptionsOnlyAllowsCorsPreflight() throws Exception {
    var filter = new ApiSecurity(new Env(new MockEnvironment()), mock(TokenVerifier.class),
        mock(Sessions.class), mock(RbacService.class));
    String path = "/api/services/workflow-platform-notifications/api/v1/templates";
    var standalone = new MockHttpServletResponse();
    filter.doFilter(new MockHttpServletRequest("OPTIONS", path), standalone, (req, res) -> fail());
    assertEquals(403, standalone.getStatus());
    assertTrue(standalone.getContentAsString().contains("NOTIFICATION_ROUTE_FORBIDDEN"));

    for (String method : List.of("", " \t ")) {
      var blank = new MockHttpServletRequest("OPTIONS", path);
      blank.addHeader("Origin", "http://localhost:5173");
      blank.addHeader("Access-Control-Request-Method", method);
      var rejected = new MockHttpServletResponse();
      filter.doFilter(blank, rejected, (req, res) -> fail());
      assertEquals(403, rejected.getStatus());
      assertTrue(rejected.getContentAsString().contains("NOTIFICATION_ROUTE_FORBIDDEN"));
    }

    var other = new MockHttpServletRequest("OPTIONS", "/api/services/workflow-platform/api/v1/templates");
    other.addHeader("Origin", "http://localhost:5173");
    other.addHeader("Access-Control-Request-Method", " ");
    var otherResponse = new MockHttpServletResponse();
    filter.doFilter(other, otherResponse, (req, res) -> fail());
    assertEquals(204, otherResponse.getStatus());

    var preflight = new MockHttpServletRequest("OPTIONS", path);
    preflight.addHeader("Origin", "http://localhost:5173");
    preflight.addHeader("Access-Control-Request-Method", "GET");
    var response = new MockHttpServletResponse();
    filter.doFilter(preflight, response, (req, res) -> fail());
    assertEquals(204, response.getStatus());
    assertEquals("http://localhost:5173", response.getHeader("Access-Control-Allow-Origin"));
  }

  @Test void authoringIntrospectionUsesItsOwnTokenAndSessionGuard() throws Exception {
    var verifier = mock(TokenVerifier.class);
    var sessions = mock(Sessions.class);
    var rbac = mock(RbacService.class);
    var entra = mock(EntraServiceClient.class);
    var filter = new ApiSecurity(new Env(new MockEnvironment()), verifier, sessions, rbac);
    filter.entra = entra;
    var request = new MockHttpServletRequest("POST", "/api/rbac/authoring-access");
    request.addHeader("Authorization", "Bearer original-user-token");
    request.addHeader("X-Session-Id", "existing-session");
    var reached = new java.util.concurrent.atomic.AtomicBoolean();
    filter.doFilter(request, new MockHttpServletResponse(), (req, res) -> reached.set(true));
    assertTrue(reached.get());
    verifyNoInteractions(entra, verifier, sessions, rbac);
  }
  @Test void backendSignInKeepsIndependentTokenRbacAndCanonicalSessionChecks() throws Exception {
    var identity=new User("entra","fixture","Fixture",null,List.of(),Map.of(),"verified-token-session");
    var verifier=mock(TokenVerifier.class);var sessions=mock(Sessions.class);var rbac=mock(RbacService.class);var entra=mock(EntraServiceClient.class);
    when(entra.enabled()).thenReturn(true);
    when(entra.resolve(any(),any())).thenReturn(new EntraServiceClient.Identity("server-token","binding","csrf"));
    when(verifier.verify("server-token",true)).thenReturn(identity);when(rbac.applicationUser(identity)).thenReturn(identity);
    when(sessions.authenticateBound(identity,"binding",false)).thenReturn(Json.map("sessionId","binding"));
    var filter=new ApiSecurity(new Env(new MockEnvironment()),verifier,sessions,rbac);filter.entra=entra;
    var request=new MockHttpServletRequest("GET","/api/me");request.addHeader("Authorization","Bearer attacker-token");
    filter.doFilter(request,new MockHttpServletResponse(),(req,res)->assertEquals("Bearer server-token",((jakarta.servlet.http.HttpServletRequest)req).getHeader("Authorization")));
    verify(verifier).verify("server-token",true);verify(rbac).applicationUser(identity);verify(sessions).authenticateBound(identity,"binding",false);
    verify(sessions,never()).authenticate(any(),any(),anyBoolean());
  }
  @Test void databaseRolesReplaceTokenAndSessionRolesOnEveryRequest() throws Exception {
    var identity=new User("entra","fixture","Fixture",null,List.of("sup"),Map.of(),"session-key");
    var reviewer=new User("entra","fixture","Fixture",null,List.of("reviewer"),Map.of(),"session-key");
    var verifier=mock(TokenVerifier.class);var sessions=mock(Sessions.class);var rbac=mock(RbacService.class);
    when(verifier.verify("fixture",true)).thenReturn(identity);
    when(rbac.applicationUser(identity)).thenReturn(reviewer);
    when(sessions.authenticate(eq(reviewer),any(),eq(false))).thenReturn(Json.map("sessionId","same-session","roles",List.of("sup")));
    var filter=new ApiSecurity(new Env(new MockEnvironment()),verifier,sessions,rbac);
    var request=new MockHttpServletRequest("GET","/api/me");request.addHeader("Authorization","Bearer fixture");
    filter.doFilter(request,new MockHttpServletResponse(),(req,res)->assertEquals(List.of("reviewer"),User.from((jakarta.servlet.http.HttpServletRequest)req).roles()));
    verify(rbac).applicationUser(identity);
  }
  @Test void databaseFailureFailsClosedWithoutFallingBackToTokenRoles() throws Exception {
    var identity=new User("entra","fixture","Fixture",null,List.of("superadmin"),Map.of(),"fixture");
    var verifier=mock(TokenVerifier.class);var rbac=mock(RbacService.class);var sessions=mock(Sessions.class);
    when(verifier.verify("fixture",true)).thenReturn(identity);
    when(rbac.applicationUser(identity)).thenThrow(new ApiException(503,"RBAC data is temporarily unavailable"));
    var request=new MockHttpServletRequest("GET","/api/modules");request.addHeader("Authorization","Bearer fixture");
    var response=new MockHttpServletResponse();
    new ApiSecurity(new Env(new MockEnvironment()),verifier,sessions,rbac).doFilter(request,response,(req,res)->fail("Protected handler must not run"));
    assertEquals(503,response.getStatus());verifyNoInteractions(sessions);
  }
}
