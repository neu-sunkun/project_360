package com.workbench.rbac;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.workbench.security.*;
import com.workbench.shared.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

class ConfigurationAuthoringAccessControllerTest {
  private static final String TENANT = "00000000-0000-0000-0000-000000000001";
  private static final String OID = "00000000-0000-0000-0000-000000000002";
  private static final String SESSION = "00000000-0000-0000-0000-000000000003";
  private static final String ACTOR = "entra-" + TENANT + "-" + OID;
  private final TokenVerifier tokens = mock(TokenVerifier.class);
  private final Sessions sessions = mock(Sessions.class);
  private final WorkflowRbacController rbac = mock(WorkflowRbacController.class);
  private final User identity = new User("entra", OID, "Fixture", null,
      List.of("superadmin", "email-template-publisher"), Map.of("tid", TENANT, "oid", OID), OID);
  private final ConfigurationAuthoringAccessController controller =
      new ConfigurationAuthoringAccessController(new Env(new MockEnvironment()), tokens, sessions, rbac);

  private void activeSession() {
    when(tokens.verify("user-token", true)).thenReturn(identity);
    var session = Json.map("sessionId", SESSION);
    when(sessions.read(SESSION)).thenReturn(session);
    when(sessions.valid(session, identity)).thenReturn(true);
  }

  private Map<String,Object> access(String domain) {
    return controller.access("Bearer user-token", SESSION,
        new ConfigurationAuthoringAccessController.AccessRequest(domain));
  }

  @Test void returnsCurrentPermissionsForOnlyTheRequestedDomain() {
    activeSession();
    when(rbac.context(ACTOR)).thenReturn(
        Json.map("actor", ACTOR, "roles", List.of("case-configuration-editor")),
        Json.map("actor", ACTOR, "roles", List.of("superadmin", "case-configuration-publisher")));
    var first = access("CASE_CONFIGURATION");
    assertEquals(ACTOR, first.get("actor"));
    assertEquals(SESSION, first.get("sessionId"));
    assertEquals(true, first.get("editor"));
    assertEquals(false, first.get("publisher"));
    var second = access("EMAIL_TEMPLATE");
    assertEquals("EMAIL_TEMPLATE", second.get("domain"));
    assertEquals(false, second.get("editor"));
    assertEquals(false, second.get("publisher"));
    verify(rbac, times(2)).context(ACTOR);
  }

  @Test void requiresAnExactExistingSessionAndNeverCreatesOne() {
    activeSession();
    when(sessions.valid(any(), eq(identity))).thenReturn(false);
    assertEquals(403, assertThrows(ApiException.class, () -> access("EMAIL_TEMPLATE")).status);
    verifyNoInteractions(rbac);
    verify(sessions, never()).authenticate(any(), any(), anyBoolean());
    verify(sessions, never()).authenticateBound(any(), any(), anyBoolean());
  }

  @Test void rejectsMissingBearerSessionAndDomainBeforeResolvingAccess() {
    var email = new ConfigurationAuthoringAccessController.AccessRequest("EMAIL_TEMPLATE");
    assertEquals(401, assertThrows(ApiException.class, () -> controller.access(null, SESSION, email)).status);
    assertEquals(403, assertThrows(ApiException.class, () -> controller.access("Bearer user-token", null, email)).status);
    assertEquals(400, assertThrows(ApiException.class, () -> access(null)).status);
    assertEquals(400, assertThrows(ApiException.class, () -> access("WORKFLOW")).status);
    verifyNoInteractions(tokens, sessions, rbac);
  }

  @Test void authorizationFailureCannotFallBackToTokenRoles() {
    activeSession();
    when(rbac.context(ACTOR)).thenThrow(new ApiException(503, "RBAC unavailable"));
    assertEquals(503, assertThrows(ApiException.class, () -> access("EMAIL_TEMPLATE")).status);
  }
}
