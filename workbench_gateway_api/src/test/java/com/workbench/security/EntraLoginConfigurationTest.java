package com.workbench.security;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import com.workbench.rbac.RbacService;
import com.workbench.shared.Env;
import com.workbench.shared.Json;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class EntraLoginConfigurationTest {
  private MockMvc application(String mode) {
    var env = new Env(new MockEnvironment().withProperty("ENTRA_AUTH_MODE", mode));
    var entra = new EntraServiceClient(env);
    var security = new ApiSecurity(env, mock(TokenVerifier.class), mock(Sessions.class), mock(RbacService.class));
    security.entra = entra;
    return MockMvcBuilders.standaloneSetup(new EntraLoginController(entra)).addFilters(security).build();
  }

  @Test void browserCanDiscoverExistingMsalModeBeforeItHasABearerToken() throws Exception {
    var response = application("bearer").perform(get("/api/auth/config")).andReturn().getResponse();
    assertEquals(200, response.getStatus());
    assertEquals(Map.of("mode", "msal", "application", "workbench"), Json.object(Json.decode(response.getContentAsString())));
    assertEquals("no-store", response.getHeader("Cache-Control"));
  }

  @Test void backendModeIsSelectedOnlyByServerConfiguration() throws Exception {
    var response = application("service").perform(get("/api/auth/config")).andReturn().getResponse();
    assertEquals(200, response.getStatus());
    assertEquals(Map.of("mode", "backend", "application", "workbench"), Json.object(Json.decode(response.getContentAsString())));
  }

  @Test void modeDiscoveryDoesNotOpenProtectedNotificationReads() throws Exception {
    var response = application("bearer").perform(get("/api/notifications/summary")).andReturn().getResponse();
    assertEquals(401, response.getStatus());
  }
}
