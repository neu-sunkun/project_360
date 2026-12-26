package com.uobkh.pif.directory;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.crypto.ECDSAVerifier;
import com.nimbusds.jose.jwk.Curve;
import com.nimbusds.jose.jwk.ECKey;
import com.nimbusds.jose.jwk.gen.ECKeyGenerator;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpServer;
import com.uobkh.pif.common.FeatureSigner;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.json.JsonMapper;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Real HTTP calls to a stub of client360_service's {@code GET /internal/accounts/{accountNumber}/contact}, authenticated
 * with a feature protocol v2 assertion signed by pif-service; data and keys are synthetic.
 */
class Client360ClientContactsTest {
    private final JsonMapper json = JsonMapper.builder().build();
    private final List<String> calls = new ArrayList<>();
    private final List<String> assertions = new ArrayList<>();
    private final List<Set<String>> headerNames = new ArrayList<>();
    @TempDir
    Path secrets;
    private ECKey signing;
    private Path keyFile;
    private HttpServer server;
    private String origin;
    private int status = 200;
    private String reply = "{\"found\":false}";
    private long delayMillis;
    private ClientContacts contacts;

    @BeforeEach
    void wire() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            String query = exchange.getRequestURI().getRawQuery();
            calls.add(exchange.getRequestMethod() + " " + exchange.getRequestURI().getRawPath()
                    + (query == null ? "" : "?" + query));
            assertions.add(exchange.getRequestHeaders().getFirst(FeatureSigner.HEADER));
            Set<String> names = new java.util.TreeSet<>(String.CASE_INSENSITIVE_ORDER);
            names.addAll(exchange.getRequestHeaders().keySet());
            headerNames.add(names);
            try {
                Thread.sleep(delayMillis);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
            byte[] response = reply.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, response.length);
            exchange.getResponseBody().write(response);
            exchange.close();
        });
        server.start();
        origin = "http://127.0.0.1:" + server.getAddress().getPort() + "/";
        signing = new ECKeyGenerator(Curve.P_256).keyID("pif-service").generate();
        keyFile = secrets.resolve("feature-signing.jwk");
        Files.writeString(keyFile, signing.toJSONString());
        contacts = contacts("pif-service", keyFile.toString());
    }

    private ClientContacts contacts(String serviceId, String signingKeyFile) {
        return new Client360ClientContacts(new ClientContactsConfiguration.Settings(
                ClientContactsConfiguration.Provider.CLIENT360, origin, Duration.ofSeconds(1), Duration.ofMillis(500)),
                new FeatureSigner(serviceId, signingKeyFile, Clock.systemUTC()), json);
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    @Test
    void aFoundClientIsItsNameAndEmail() {
        reply = """
                {"found":true,"accountNumber":"0012345","clientName":"Tan Ah Kow","email":"tan@example.com"}
                """;

        assertThat(contacts.byClientId("0012345"))
                .contains(new ClientContacts.Contact("Tan Ah Kow", "tan@example.com"));
        assertThat(calls).containsExactly("GET /internal/accounts/0012345/contact");
    }

    @Test
    void theCallCarriesOnlyAPifServiceFeatureAssertionForThisExactRequest() throws Exception {
        contacts.byClientId("0012345");

        assertThat(headerNames.getFirst()).doesNotContain("X-Workbench-Service-Key", "X-Workbench-Identity",
                "X-Service-Authorization", "Authorization");
        String header = assertions.getFirst();
        assertThat(header).startsWith("Bearer ");
        SignedJWT jwt = SignedJWT.parse(header.substring("Bearer ".length()));
        assertThat(jwt.verify(new ECDSAVerifier(signing.toPublicJWK()))).isTrue();
        assertThat(jwt.getHeader().toJSONObject().keySet()).containsExactlyInAnyOrder("alg", "typ", "kid");
        assertThat(jwt.getHeader().getAlgorithm()).isEqualTo(JWSAlgorithm.ES256);
        assertThat(jwt.getHeader().getType().getType()).isEqualTo("workbench-feature+jwt");
        assertThat(jwt.getHeader().getKeyID()).isEqualTo("pif-service");

        var claims = jwt.getJWTClaimsSet();
        assertThat(claims.getClaims().keySet())
                .containsExactlyInAnyOrder("iss", "sub", "aud", "iat", "nbf", "exp", "jti", "method", "target");
        assertThat(claims.getIssuer()).isEqualTo("workbench-feature:pif-service");
        assertThat(claims.getSubject()).isEqualTo("pif-service");
        assertThat(claims.getAudience()).containsExactly("client360");
        assertThat(claims.getNotBeforeTime()).isEqualTo(claims.getIssueTime());
        assertThat(Duration.between(claims.getIssueTime().toInstant(), claims.getExpirationTime().toInstant()))
                .isEqualTo(Duration.ofSeconds(60));
        assertThat(UUID.fromString(claims.getJWTID())).isNotNull();
        assertThat(claims.getStringClaim("method")).isEqualTo("GET");
        assertThat("GET " + claims.getStringClaim("target")).isEqualTo(calls.getFirst());
        assertThat(claims.getClaim("actor")).isNull();
    }

    @Test
    void eachCallHasItsOwnAssertion() throws Exception {
        contacts.byClientId("0012345");
        contacts.byClientId("0012345");

        assertThat(SignedJWT.parse(assertions.get(0).substring(7)).getJWTClaimsSet().getJWTID())
                .isNotEqualTo(SignedJWT.parse(assertions.get(1).substring(7)).getJWTClaimsSet().getJWTID());
    }

    @Test
    void aFoundClientWithoutAnEmailHasANameOnly() {
        reply = "{\"found\":true,\"accountNumber\":\"0012345\",\"clientName\":\"Tan Ah Kow\",\"email\":null}";

        assertThat(contacts.byClientId("0012345")).contains(new ClientContacts.Contact("Tan Ah Kow", null));
    }

    @Test
    void anUnknownClientIsEmpty() {
        reply = "{\"found\":false}";

        assertThat(contacts.byClientId("0099999")).isEqualTo(Optional.empty());
    }

    @Test
    void theAccountNumberIsPathEncodedAndSignedAsSent() throws Exception {
        contacts.byClientId("12 3/4");

        assertThat(calls).containsExactly("GET /internal/accounts/12%203%2F4/contact");
        assertThat(SignedJWT.parse(assertions.getFirst().substring(7)).getJWTClaimsSet().getStringClaim("target"))
                .isEqualTo("/internal/accounts/12%203%2F4/contact");
    }

    @Test
    void anyFailureIsUnavailableNeverNotFound() {
        for (int failing : new int[] {500, 503, 401, 400, 404}) {
            status = failing;
            assertThatThrownBy(() -> contacts.byClientId("0012345")).isInstanceOf(Directory.Unavailable.class);
        }
        status = 200;
        reply = "not json";
        assertThatThrownBy(() -> contacts.byClientId("0012345")).isInstanceOf(Directory.Unavailable.class);
        reply = "{\"found\":true}";
        assertThatThrownBy(() -> contacts.byClientId("0012345")).isInstanceOf(Directory.Unavailable.class);
        reply = "{\"found\":false}";
        delayMillis = 1500;
        assertThatThrownBy(() -> contacts.byClientId("0012345")).isInstanceOf(Directory.Unavailable.class);
    }

    @Test
    void withoutAUsableSigningKeyNothingIsSent() throws Exception {
        Path publicOnly = secrets.resolve("public.jwk");
        Files.writeString(publicOnly, signing.toPublicJWK().toJSONString());
        Path otherCurve = secrets.resolve("p384.jwk");
        Files.writeString(otherCurve, new ECKeyGenerator(Curve.P_384).generate().toJSONString());

        for (ClientContacts unusable : List.of(contacts("pif-service", secrets.resolve("missing.jwk").toString()),
                contacts("pif-service", ""), contacts("pif-service", publicOnly.toString()),
                contacts("pif-service", otherCurve.toString()), contacts("gateway", keyFile.toString()),
                contacts("", keyFile.toString()))) {
            assertThatThrownBy(() -> unusable.byClientId("0012345")).isInstanceOf(Directory.Unavailable.class);
        }
        assertThat(calls).isEmpty();
    }
}
