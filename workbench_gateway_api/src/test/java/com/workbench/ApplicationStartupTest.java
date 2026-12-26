package com.workbench;

import static org.junit.jupiter.api.Assertions.*;

import com.workbench.security.ApiSecurity;
import java.net.URI;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.resttestclient.TestRestTemplate;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureTestRestTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;
import org.springframework.web.util.ServletRequestPathUtils;

@AutoConfigureTestRestTemplate
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = {
      "EXPORT_WORKER_DISABLED=true",
      "ENTRA_DEV_DEFAULT_ROLE=",
      "BYPASS_AUTH=false",
      "PIF_DATA_FILE=target/test-empty-pif/submissions.json",
      "PIF_SERVICE_URL=http://127.0.0.1:1"
    })
class ApplicationStartupTest {
  @Autowired TestRestTemplate http;
  @Autowired RequestMappingHandlerMapping requestMappingHandlerMapping;
  @Autowired WebApplicationContext context;
  @Autowired ApiSecurity apiSecurity;

  @Test
  void legacyWorkflowRouteHasNoControllerMapping() throws Exception {
    for (String method : List.of("GET", "POST")) {
      var request = new MockHttpServletRequest(method, "/api/workflow/process-instances");
      ServletRequestPathUtils.parseAndCache(request);
      assertNull(requestMappingHandlerMapping.getHandler(request));
    }
  }

  @Test
  void alternateRequestPathsCannotReachProtectedHandlers() throws Exception {
    var mvc = MockMvcBuilders.webAppContextSetup(context).addFilters(apiSecurity).build();
    for (String path : List.of("//api/me", "/api/portal/%2e%2e/me")) {
      var result = mvc.perform(MockMvcRequestBuilders.get(URI.create("http://localhost" + path)))
          .andReturn();
      int status = result.getResponse().getStatus();
      assertFalse(status >= 200 && status < 300, path);
      // An unmatched path may fall through to the static-resource handler (404), never to a controller.
      assertFalse(result.getHandler() instanceof HandlerMethod, path);
    }
  }

  @Test
  void disguisedPathsAreRefusedOverHttp() {
    for (String path :
        List.of("/%61pi/me", "/ap%69/me", "/api;x/me", "/%61pi/business-date",
            "/%61pi/workflow/process-definitions", "/api;x/workflow/process-definitions",
            "/api/services/workflow-platform/%61ctuator/health", "/ui;aaaaa@fixture.invalid:81/cases/x"))
      assertEquals(
          HttpStatus.BAD_REQUEST,
          http.getForEntity(URI.create(http.getRootUri() + path), String.class).getStatusCode(),
          path);
  }

  @Test
  void livenessAndPublicKeys() {
    assertEquals(HttpStatus.OK, http.getForEntity("/health", Map.class).getStatusCode());
    assertEquals(HttpStatus.OK, http.getForEntity("/api/uam/jwks.json", Map.class).getStatusCode());
  }

  @Test
  void protectedRoutesRejectMissingOrSpoofedIdentity() {
    for (String path :
        List.of(
            "/api",
            "/api/me",
            "/api/modules",
            "/api/entra/groups",
            "/api/entra/groups/status",
            "/api/entra/groups/11111111-1111-4111-8111-111111111111/users",
            "/api/client-information/clients",
            "/api/inhouse-systems/pdpa/accounts",
            "/api/pif-test/extractions",
            "/api/pif-test/reviews/orders",
            "/api/pif-batch-test/runs",
            "/api/master-search/columns",
            "/api/pif",
            "/api/reporting/reports",
            "/api/exports",
            "/api/notifications/summary",
            "/api/notifications/stream",
            "/api/services/workflow-platform/api/v1/changes",
            "/api/services/pif/pif",
            "/api/services/reporting/reports"))
      assertEquals(
          HttpStatus.UNAUTHORIZED, http.getForEntity(path, String.class).getStatusCode(), path);
  }

  @Test
  void pifMailboxWebhooksAreTheOnlyPublicPifMailboxRoutes() {
    // PIF_SERVICE_URL points at a closed port: reaching the webhook handler unauthenticated gives 503, not 401.
    for (String path : List.of("/api/pif-mailbox/notifications", "/api/pif-mailbox/lifecycle"))
      assertEquals(
          HttpStatus.SERVICE_UNAVAILABLE,
          http.postForEntity(path, Map.of("value", List.of()), String.class).getStatusCode(),
          path);
    assertEquals(
        413,
        http.postForEntity("/api/pif-mailbox/notifications", "x".repeat(256 * 1024 + 1), String.class)
            .getStatusCode()
            .value());
    for (String path :
        List.of("/api/pif-mailbox", "/api/pif-mailbox/subscriptions", "/api/pif-mailbox/notifications/x"))
      assertEquals(
          HttpStatus.UNAUTHORIZED,
          http.postForEntity(path, Map.of(), String.class).getStatusCode(),
          path);
    assertEquals(
        HttpStatus.UNAUTHORIZED,
        http.getForEntity("/api/pif-mailbox/notifications", String.class).getStatusCode());
  }
}
