package com.uobkh.pif.common;

import com.uobkh.pif.config.PifProperties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;

import static org.junit.jupiter.api.Assertions.*;

class GatewayAuthenticationTest {
    private static final String KEY = "k".repeat(43);
    private final JsonMapper json = JsonMapper.builder().findAndAddModules().build();

    @TempDir Path temp;

    @Test void userProofRequiresExactlyOneBoundedBearerHeader() {
        String valid = "Bearer synthetic.proof.token";
        var request = api("POST");
        request.addHeader(GatewayAuthentication.USER_PROOF, valid);
        assertEquals(valid, GatewayAuthentication.userProof(request));
        request.addHeader(GatewayAuthentication.USER_PROOF, valid);
        assertEquals("USER_PROOF_REQUIRED", assertThrows(ApiException.class,
                () -> GatewayAuthentication.userProof(request)).code());

        for (String value : java.util.List.of("", "Bearer ", "Bearer a, Bearer b", "Basic abc",
                "Bearer " + "a".repeat(15_994))) {
            var malformed = api("POST");
            malformed.addHeader(GatewayAuthentication.USER_PROOF, value);
            assertEquals("USER_PROOF_REQUIRED", assertThrows(ApiException.class,
                    () -> GatewayAuthentication.userProof(malformed)).code());
        }
    }

    @Test void admitsTheGatewayAndTakesTheActorFromItsIdentity() throws Exception {
        var request = api("POST");
        request.addHeader(GatewayAuthentication.KEY, KEY);
        request.addHeader(GatewayAuthentication.IDENTITY, identity("{\"oid\":\"o-1\",\"username\":\"tr.one\"}"));
        request.addHeader(GatewayAuthentication.LOCAL_ACTOR, "someone-else");
        var chain = new MockFilterChain();
        filter(true, keyFile(KEY)).doFilter(request, new MockHttpServletResponse(), chain);
        assertNotNull(chain.getRequest(), "the request reached the controller");
        assertEquals("tr.one", request.getAttribute(GatewayAuthentication.ACTOR), "X-Actor is ignored");
        assertThrows(ApiException.class, () -> GatewayAuthentication.workflowActor(request));
    }

    @Test void workflowUsesVerifiedTenantAndObjectIdWhileOwnerChecksUseUsername() throws Exception {
        var request = api("POST");
        request.addHeader(GatewayAuthentication.KEY, KEY);
        request.addHeader(GatewayAuthentication.IDENTITY, identity("""
            {"provider":"entra","oid":"bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb","username":"tr@example.com","claims":{"tid":"11111111-1111-4111-8111-111111111111"}}
            """));
        filter(true, keyFile(KEY)).doFilter(request, new MockHttpServletResponse(), new MockFilterChain());
        assertEquals("entra-11111111-1111-4111-8111-111111111111-bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb", GatewayAuthentication.workflowActor(request));
        assertEquals("tr@example.com", request.getAttribute(GatewayAuthentication.ACTOR));
    }

    @Test void passesOnTheGatewaysRolesAndRefusesMalformedOnes() throws Exception {
        var request = api("POST");
        request.addHeader(GatewayAuthentication.KEY, KEY);
        request.addHeader(GatewayAuthentication.IDENTITY, identity("{\"username\":\"tr.one\",\"roles\":[\"sup\",\"superadmin\"]}"));
        request.addHeader(GatewayAuthentication.LOCAL_ROLES, "forged");
        filter(true, keyFile(KEY)).doFilter(request, new MockHttpServletResponse(), new MockFilterChain());
        assertEquals(java.util.List.of("sup", "superadmin"), GatewayAuthentication.roles(request));

        var malformed = api("POST");
        malformed.addHeader(GatewayAuthentication.KEY, KEY);
        malformed.addHeader(GatewayAuthentication.IDENTITY, identity("{\"username\":\"tr.one\",\"roles\":\"superadmin\"}"));
        assertRejected(filter(true, keyFile(KEY)), malformed, 401, "INVALID_IDENTITY");

        var local = api("POST");
        local.addHeader(GatewayAuthentication.LOCAL_ACTOR, "tr.one");
        local.addHeader(GatewayAuthentication.LOCAL_ROLES, "superadmin, ta");
        filter(false, "").doFilter(local, new MockHttpServletResponse(), new MockFilterChain());
        assertEquals(java.util.List.of("superadmin", "ta"), GatewayAuthentication.roles(local));
    }

    @Test void fallsBackToTheObjectIdWithoutAUsername() throws Exception {
        var request = api("GET");
        request.addHeader(GatewayAuthentication.KEY, KEY);
        request.addHeader(GatewayAuthentication.IDENTITY, identity("{\"oid\":\"o-1\"}"));
        filter(true, keyFile(KEY)).doFilter(request, new MockHttpServletResponse(), new MockFilterChain());
        assertEquals("o-1", request.getAttribute(GatewayAuthentication.ACTOR));
    }

    @Test void graphsMailboxNotificationsNeedTheKeyButNoUser() throws Exception {
        var notification = new MockHttpServletRequest("POST", "/api/v1/mailbox/notifications");
        notification.addHeader(GatewayAuthentication.KEY, KEY);
        var chain = new MockFilterChain();
        filter(true, keyFile(KEY)).doFilter(notification, new MockHttpServletResponse(), chain);
        assertNotNull(chain.getRequest(), "the notification reached the controller");
        assertEquals("microsoft-graph", notification.getAttribute(GatewayAuthentication.ACTOR));

        assertRejected(filter(true, keyFile(KEY)), new MockHttpServletRequest("POST", "/api/v1/mailbox/lifecycle"), 401,
                "GATEWAY_AUTHENTICATION_REQUIRED");
        // Only these two paths: any other mailbox path still needs a user.
        var other = new MockHttpServletRequest("POST", "/api/v1/mailbox/other");
        other.addHeader(GatewayAuthentication.KEY, KEY);
        assertRejected(filter(true, keyFile(KEY)), other, 401, "INVALID_IDENTITY");
    }

    @Test void refusesAMissingOrWrongKey() throws Exception {
        var noKey = api("POST");
        noKey.addHeader(GatewayAuthentication.LOCAL_ACTOR, "tr.one");
        assertRejected(filter(true, keyFile(KEY)), noKey, 401, "GATEWAY_AUTHENTICATION_REQUIRED");

        var wrongKey = api("POST");
        wrongKey.addHeader(GatewayAuthentication.KEY, "x".repeat(43));
        wrongKey.addHeader(GatewayAuthentication.IDENTITY, identity("{\"username\":\"tr.one\"}"));
        assertRejected(filter(true, keyFile(KEY)), wrongKey, 401, "GATEWAY_AUTHENTICATION_REQUIRED");
    }

    @Test void refusesTheGatewayWithoutAValidIdentity() throws Exception {
        var missing = api("POST");
        missing.addHeader(GatewayAuthentication.KEY, KEY);
        assertRejected(filter(true, keyFile(KEY)), missing, 401, "INVALID_IDENTITY");

        var garbage = api("POST");
        garbage.addHeader(GatewayAuthentication.KEY, KEY);
        garbage.addHeader(GatewayAuthentication.IDENTITY, "not base64 json");
        assertRejected(filter(true, keyFile(KEY)), garbage, 401, "INVALID_IDENTITY");
    }

    @Test void failsClosedWithoutAConfiguredKey() throws Exception {
        var request = api("GET");
        request.addHeader(GatewayAuthentication.KEY, KEY);
        assertRejected(filter(true, ""), request, 503, "GATEWAY_CHANNEL_NOT_CONFIGURED");
        assertRejected(filter(true, keyFile("too-short")), api("GET"), 503, "GATEWAY_CHANNEL_NOT_CONFIGURED");
    }

    @Test void localModeStillRequiresAnActor() throws Exception {
        assertRejected(filter(false, ""), api("POST"), 401, "ACTOR_REQUIRED");

        var request = api("POST");
        request.addHeader(GatewayAuthentication.LOCAL_ACTOR, " tr.one ");
        filter(false, "").doFilter(request, new MockHttpServletResponse(), new MockFilterChain());
        assertEquals("tr.one", request.getAttribute(GatewayAuthentication.ACTOR));
    }

    @Test void portalRoutesRequireTheGatewayEvenWhenLocalDevelopmentModeIsSelected() throws Exception {
        for (boolean required : java.util.List.of(true, false)) {
            var request = new MockHttpServletRequest("GET", "/api/portal/tr/session");
            request.addHeader(GatewayAuthentication.LOCAL_ACTOR, "untrusted-local-actor");
            assertRejected(filter(required, keyFile(KEY)), request, 401, "SIGNED_FEATURE_AUTHENTICATION_REQUIRED");
        }
    }

    @Test void leavesHealthAndSwaggerAlone() throws Exception {
        var request = new MockHttpServletRequest("GET", "/actuator/health/readiness");
        var chain = new MockFilterChain();
        filter(true, "").doFilter(request, new MockHttpServletResponse(), chain);
        assertNotNull(chain.getRequest());
    }

    private void assertRejected(GatewayAuthentication filter, MockHttpServletRequest request, int status, String code)
            throws Exception {
        var response = new MockHttpServletResponse();
        var chain = new MockFilterChain();
        filter.doFilter(request, response, chain);
        assertNull(chain.getRequest(), "the request must not reach the controller");
        assertEquals(status, response.getStatus());
        assertEquals(code, json.readTree(response.getContentAsByteArray()).get("code").asString());
        assertNull(request.getAttribute(GatewayAuthentication.ACTOR));
    }

    private GatewayAuthentication filter(boolean required, String keyFile) {
        return new GatewayAuthentication(new PifProperties(null, null, null, null, null, null, null,
                new PifProperties.Gateway(required, keyFile)), json);
    }

    private String keyFile(String key) throws Exception {
        return Files.writeString(temp.resolve("channel-" + key.length() + ".key"), key + "\n").toString();
    }

    private static MockHttpServletRequest api(String method) {
        return new MockHttpServletRequest(method, "/api/v1/orders");
    }

    private static String identity(String jsonText) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(jsonText.getBytes(StandardCharsets.UTF_8));
    }
}
