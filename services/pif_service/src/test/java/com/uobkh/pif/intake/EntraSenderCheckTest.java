package com.uobkh.pif.intake;

import com.sun.net.httpserver.HttpServer;
import com.uobkh.pif.common.ServiceTokens;
import com.uobkh.pif.directory.Directory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.json.JsonMapper;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class EntraSenderCheckTest {
    private static final String USER_ID = "10000000-0000-0000-0000-000000000001";
    private record Reply(int status, String body) { }
    private record Request(String method, String path, String query, String token, String contentType, String email) { }

    private final JsonMapper json = JsonMapper.builder().build();
    private final ServiceTokens tokens = mock(ServiceTokens.class);
    private final Map<String, Reply> replies = new HashMap<>();
    private final List<Request> requests = new ArrayList<>();
    private HttpServer server;
    private String origin;
    private EntraSenderCheck check;

    @BeforeEach
    void start() throws Exception {
        when(tokens.authorization("entra", "directory.lookup.service")).thenReturn("Bearer synthetic-service-token");
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            String email = json.readTree(exchange.getRequestBody().readAllBytes()).path("email").asString();
            requests.add(new Request(exchange.getRequestMethod(), exchange.getRequestURI().getPath(),
                    exchange.getRequestURI().getQuery(), exchange.getRequestHeaders().getFirst(ServiceTokens.HEADER),
                    exchange.getRequestHeaders().getFirst("Content-Type"), email));
            Reply reply = replies.getOrDefault(email, new Reply(200, "{\"found\":false}"));
            byte[] body = reply.body().getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(reply.status(), body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
        origin = "http://127.0.0.1:" + server.getAddress().getPort();
        check = new EntraSenderCheck(settings(true, origin, true), tokens, json);
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    @Test
    void activeUserUsesPrivatePostBodyAndNarrowServiceCredential() {
        user("tr@example.com", "ACTIVE", USER_ID);
        assertThat(check.check("TR@example.com")).isEmpty();
        assertThat(requests).containsExactly(new Request("POST", "/internal/directory/users/lookup", null,
                "Bearer synthetic-service-token", "application/json", "tr@example.com"));
        verify(tokens).authorization("entra", "directory.lookup.service");
    }

    @Test
    void verifierUsesTheResolvedActiveDirectoryObject() {
        user("tr@example.com", "ACTIVE", USER_ID);
        assertThat(check.workflowVerifier("tr@example.com")).isEqualTo("entra-11111111-1111-4111-8111-111111111111-" + USER_ID);
        assertThatThrownBy(() -> check.workflowVerifier("missing@example.com")).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void displayNameIsTheLookedUpUsersName() {
        replies.put("synthetic.tr@uobkayhian.com", new Reply(200, json.writeValueAsString(Map.of("found", true,
                "status", "ACTIVE", "entraObjectId", USER_ID, "name", " Synthetic Trader ",
                "email", "synthetic.tr@uobkayhian.com", "userPrincipalName", "synthetic.tr@uobkayhian.com"))));

        assertThat(check.enabled()).isTrue();
        assertThat(check.displayName("synthetic.tr@uobkh.com")).contains("Synthetic Trader");
        assertThat(check.displayName("missing@example.com")).isEmpty();
        user("noname@example.com", "ACTIVE", USER_ID);
        assertThat(check.displayName("noname@example.com")).isEmpty();
    }

    @Test
    void displayNameLookupFailureIsUnavailable() {
        replies.put("tr@example.com", new Reply(503, "{}"));
        assertThatThrownBy(() -> check.displayName("tr@example.com")).isInstanceOf(Directory.Unavailable.class);
        assertThat(new EntraSenderCheck(settings(false, "", false), tokens, json).enabled()).isFalse();
    }

    @Test
    void missingDirectoryUserIsDistinctFromMissingDealerCode() {
        assertThat(check.check("missing@example.com")).get().extracting(SenderCheck.Rejected::code)
                .isEqualTo("SENDER_NOT_IN_DIRECTORY");
    }

    @ParameterizedTest
    @ValueSource(strings = {"DISABLED", "SUSPENDED", "DELETED"})
    void inactiveDirectoryUserCannotPass(String status) {
        user("tr@example.com", status, USER_ID);
        assertThat(check.check("tr@example.com")).get().extracting(SenderCheck.Rejected::code)
                .isEqualTo("SENDER_" + status);
    }

    @ParameterizedTest
    @ValueSource(strings = {"uobkh.com", "uobkayhian.com"})
    void corporateAliasMatchesOnlyTheSameFullLocalPart(String domain) {
        String other = domain.equals("uobkh.com") ? "uobkayhian.com" : "uobkh.com";
        user("synthetic.tr@" + other, "ACTIVE", USER_ID);
        assertThat(check.check("synthetic.tr@" + domain)).isEmpty();
        assertThat(requests).extracting(Request::email).containsExactly("synthetic.tr@" + domain, "synthetic.tr@" + other);
    }

    @Test
    void unrelatedDomainNeverUsesCorporateAliases() {
        user("tr@uobkh.com", "ACTIVE", USER_ID);
        assertThat(check.check("tr@other.example.com")).isPresent();
        assertThat(requests).extracting(Request::email).containsExactly("tr@other.example.com");
    }

    @Test
    void twoAliasesForTheSameIdentityAreAccepted() {
        user("tr@uobkh.com", "ACTIVE", USER_ID);
        user("tr@uobkayhian.com", "ACTIVE", USER_ID);
        assertThat(check.check("tr@uobkh.com")).isEmpty();
    }

    @Test
    void twoDifferentIdentitiesAcrossCorporateAliasesAreRejected() {
        user("tr@uobkh.com", "ACTIVE", USER_ID);
        user("tr@uobkayhian.com", "ACTIVE", "20000000-0000-0000-0000-000000000002");
        assertThat(check.check("tr@uobkh.com")).get().extracting(SenderCheck.Rejected::code)
                .isEqualTo("SENDER_AMBIGUOUS");
    }

    @Test
    void activeAliasCannotOverrideDisabledAccount() {
        user("tr@uobkh.com", "DISABLED", USER_ID);
        user("tr@uobkayhian.com", "ACTIVE", USER_ID);
        assertThatThrownBy(() -> check.check("tr@uobkh.com")).isInstanceOf(Directory.Unavailable.class);
    }

    @Test
    void ambiguousEmailResponseIsRejected() {
        replies.put("tr@example.com", new Reply(409, "{\"code\":\"AMBIGUOUS_EMAIL\"}"));
        assertThat(check.check("tr@example.com")).get().extracting(SenderCheck.Rejected::code)
                .isEqualTo("SENDER_AMBIGUOUS");
    }

    @ParameterizedTest
    @ValueSource(ints = {301, 401, 403, 500, 503})
    void serviceFailuresNeverBecomeMissingUsers(int status) {
        replies.put("tr@example.com", new Reply(status, "private downstream details"));
        assertThatThrownBy(() -> check.check("tr@example.com")).isInstanceOf(Directory.Unavailable.class)
                .hasMessageNotContaining("tr@example.com").hasMessageNotContaining("private downstream details");
    }

    @ParameterizedTest
    @ValueSource(strings = {"not-json", "null", "{}", "{\"found\":\"false\"}", "{\"found\":true}",
            "{\"found\":true,\"status\":\"UNKNOWN\"}", "{\"found\":true,\"status\":\"ACTIVE\",\"entraObjectId\":\"invalid\"}"})
    void malformedResponsesNeverPassOrRejectAsNotFound(String body) {
        replies.put("tr@example.com", new Reply(200, body));
        assertThatThrownBy(() -> check.check("tr@example.com")).isInstanceOf(Directory.Unavailable.class);
    }

    @Test
    void missingServiceCredentialCannotBypassTheGate() {
        when(tokens.authorization("entra", "directory.lookup.service"))
                .thenThrow(new ServiceTokens.ServiceUnavailable("not configured"));
        assertThatThrownBy(() -> check.check("tr@example.com")).isInstanceOf(Directory.Unavailable.class);
        assertThat(requests).isEmpty();
    }

    @Test
    void connectionFailureIsRetryable() {
        server.stop(0);
        assertThatThrownBy(() -> check.check("tr@example.com")).isInstanceOf(Directory.Unavailable.class);
    }

    @Test
    void localFixturesCanExplicitlyLeaveEntraDisabled() {
        var disabled = new EntraSenderCheck(settings(false, "", false), tokens, json);
        assertThat(disabled.check("tr@example.com")).isEmpty();
        verifyNoInteractions(tokens);
        assertThat(requests).isEmpty();
    }

    @Test
    void plainHttpNeedsExplicitOptIn() {
        assertThatThrownBy(() -> new EntraSenderCheck(settings(true, origin, false), tokens, json))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "https://user:password@example.com", "https://example.com/api", "https://example.com?q=1",
            "https://example.com#fragment", "file:///tmp/directory"})
    void invalidServiceOriginsFailAtStartup(String origin) {
        assertThatThrownBy(() -> new EntraSenderCheck(settings(true, origin, false), tokens, json))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private void user(String email, String status, String id) {
        replies.put(email, new Reply(200, json.writeValueAsString(Map.of("found", true, "status", status, "entraObjectId", id))));
    }

    private EntraSenderCheck.Settings settings(boolean enabled, String url, boolean http) {
        return new EntraSenderCheck.Settings(enabled, url, http, Duration.ofSeconds(1), Duration.ofSeconds(2),
                java.util.UUID.fromString("11111111-1111-4111-8111-111111111111"));
    }
}
