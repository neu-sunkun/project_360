package com.uobkh.notification;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.ECDSASigner;
import com.nimbusds.jose.jwk.Curve;
import com.nimbusds.jose.jwk.ECKey;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.gen.ECKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpServer;
import com.uobkh.notification.common.ApiException;
import com.uobkh.notification.delivery.ClaimedDelivery;
import com.uobkh.notification.delivery.DeliveryDispatcher;
import com.uobkh.notification.intake.NotificationDtos.AcceptResult;
import com.uobkh.notification.intake.NotificationDtos.CopyResponse;
import com.uobkh.notification.intake.NotificationDtos.Correlation;
import com.uobkh.notification.intake.NotificationDtos.DeliveryResponse;
import com.uobkh.notification.intake.NotificationDtos.IntakeChannel;
import com.uobkh.notification.intake.NotificationDtos.NotificationCommand;
import com.uobkh.notification.intake.NotificationDtos.Recipients;
import com.uobkh.notification.intake.NotificationDtos.TemplateRef;
import com.uobkh.notification.intake.NotificationIntakeService;
import com.uobkh.notification.intake.NotificationQueryService;
import com.uobkh.notification.intake.NotificationStatus;
import com.uobkh.notification.recipient.RecipientDtos.Recipient;
import com.uobkh.notification.recipient.RecipientDtos.ReplaceRecipientGroupRequest;
import com.uobkh.notification.recipient.RecipientGroupService;
import com.uobkh.notification.template.TemplateDtos.CreateTemplateVersionRequest;
import com.uobkh.notification.template.TemplateService;
import com.uobkh.notification.template.TemplateDraftService;
import com.uobkh.notification.template.TemplateDtos.SaveDraftRequest;
import com.uobkh.notification.template.TemplateDtos.PublishDraftRequest;
import jakarta.mail.Address;
import jakarta.mail.Message;
import jakarta.mail.MessagingException;
import jakarta.mail.SendFailedException;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.AmqpAdmin;
import org.springframework.amqp.core.MessageBuilder;
import org.springframework.amqp.rabbit.connection.CachingConnectionFactory;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.rabbitmq.RabbitMQContainer;

import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.flyway.enabled=true",
        "notification.delivery.mode=ALLOWLIST",
        "notification.delivery.allowlist=*@example.com",
        "notification.delivery.max-attempts=2",
        // The test drives the dispatcher itself.
        "notification.delivery.poll-interval-ms=3600000",
        "spring.rabbitmq.listener.simple.retry.initial-interval=100ms",
        "notification.messaging.producers[" + NotificationFlowIntegrationTest.PRODUCER_USER + "]=pif-test"
})
class NotificationFlowIntegrationTest {
    private static final String SERVICE_HEADER = "X-Service-Authorization";
    private static final String SERVICE_ISSUER = "notification-test-issuer";
    private static final String GATEWAY_SCOPE = "notification.gateway";
    private static final String TEMPLATES_SCOPE = "notification.templates.read";
    private static final String RECIPIENTS_SCOPE = "notification.recipient-groups.read";
    private static final String OUTCOMES_SCOPE = "notification.outcomes.read";
    private static final String SEND_SCOPE = "notification.send";
    private static final String READ_SCOPE = "notification.read";
    private static final ECKey SIGNING_KEY = serviceKey();
    private static final AtomicInteger JWKS_FETCHES = new AtomicInteger();
    private static final HttpClient SERVICE_HTTP = HttpClient.newHttpClient();
    private record JwksRotation(JWKSet keys, CountDownLatch started, CountDownLatch release) { }
    private static volatile JwksRotation jwksRotation;
    static final String PRODUCER_USER = "pif-test-producer";
    static final String RECOVERY_KEY = "test-only-notification-recovery-key-0123456789";
    private static final String EDITOR = "entra-11111111-1111-1111-1111-111111111111-22222222-2222-2222-2222-222222222222";
    private static final String EDITOR_SESSION = "synthetic-authoring-session";
    private static final String UNAVAILABLE_SESSION = "synthetic-unavailable-authoring-session";
    private static final HttpServer AUTHORING_GATEWAY = authoringGateway();
    static final java.nio.file.Path RECOVERY_FILE = recoveryFile();
    static java.nio.file.Path recoveryFile() {
        try { var file=java.nio.file.Files.createTempFile("notification-recovery-", ".key"); java.nio.file.Files.writeString(file,RECOVERY_KEY); file.toFile().deleteOnExit(); return file; }
        catch(java.io.IOException error) { throw new IllegalStateException(error); }
    }

    private static HttpServer authoringGateway() {
        try {
            var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/api/service-auth/jwks.json", exchange -> {
                try (exchange) {
                    JWKS_FETCHES.incrementAndGet();
                    var rotation = jwksRotation;
                    JWKSet keys = new JWKSet(SIGNING_KEY.toPublicJWK());
                    if (rotation != null) {
                        rotation.started().countDown();
                        if (!rotation.release().await(4, TimeUnit.SECONDS)) return;
                        keys = rotation.keys();
                    }
                    byte[] body = keys.toString().getBytes(StandardCharsets.UTF_8);
                    exchange.getResponseHeaders().set("Content-Type", "application/json");
                    exchange.sendResponseHeaders(200, body.length);
                    exchange.getResponseBody().write(body);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                }
            });
            server.createContext("/api/rbac/authoring-access", exchange -> {
                try (exchange) {
                    var headers = exchange.getRequestHeaders();
                    String bearer = headers.getFirst("Authorization");
                    String session = headers.getFirst("X-Session-Id");
                    boolean editor = "Bearer synthetic-editor".equals(bearer);
                    boolean publisher = "Bearer synthetic-publisher".equals(bearer);
                    if (editor && UNAVAILABLE_SESSION.equals(session)) {
                        exchange.sendResponseHeaders(503, -1);
                        return;
                    }
                    if (!EDITOR_SESSION.equals(session)
                            || (!editor && !publisher && !"Bearer synthetic-superadmin".equals(bearer))) {
                        exchange.sendResponseHeaders(403, -1);
                        return;
                    }
                    byte[] body = """
                            {"domain":"EMAIL_TEMPLATE","sessionId":"%s","actor":"%s","editor":%b,"publisher":%b}
                            """.formatted(session, EDITOR, editor, publisher).getBytes(StandardCharsets.UTF_8);
                    exchange.getResponseHeaders().set("Content-Type", "application/json");
                    exchange.sendResponseHeaders(200, body.length);
                    exchange.getResponseBody().write(body);
                }
            });
            return server;
        } catch (java.io.IOException failure) {
            throw new IllegalStateException(failure);
        }
    }
    private static final String PRODUCER_PASSWORD = "pif-test-password";

    @Container
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:18.6-alpine3.23");

    @Container
    static final RabbitMQContainer RABBIT = new RabbitMQContainer("rabbitmq:4.1-management-alpine");

    /** Publishes as a restricted producer user, like pif-service in production: write to the exchange, nothing else. */
    private static CachingConnectionFactory producerConnections;
    private static RabbitTemplate producer;

    @BeforeAll
    static void registerProducerUser() throws Exception {
        AUTHORING_GATEWAY.start();
        RABBIT.execInContainer("rabbitmqctl", "add_user", PRODUCER_USER, PRODUCER_PASSWORD);
        RABBIT.execInContainer("rabbitmqctl", "set_permissions", "-p", "/", PRODUCER_USER, "^$", "^notification$", "^$");
        producerConnections = new CachingConnectionFactory(RABBIT.getHost(), RABBIT.getAmqpPort());
        producerConnections.setUsername(PRODUCER_USER);
        producerConnections.setPassword(PRODUCER_PASSWORD);
        producer = new RabbitTemplate(producerConnections);
    }

    @AfterAll
    static void closeProducer() {
        AUTHORING_GATEWAY.stop(0);
        producerConnections.destroy();
    }

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        String gatewayOrigin = "http://127.0.0.1:" + AUTHORING_GATEWAY.getAddress().getPort();
        registry.add("authoring.gateway-url", () -> gatewayOrigin);
        registry.add("SERVICE_AUTH_TRANSPORT", () -> "insecure-http-test");
        registry.add("SERVICE_AUTH_HTTP_TEST_NAMESPACE", () -> "dev");
        registry.add("SERVICE_AUTH_HTTP_TEST_ALLOWED_ORIGINS", () -> gatewayOrigin);
        registry.add("notification.service-auth.mode", () -> "jwt");
        registry.add("notification.service-auth.issuer", () -> SERVICE_ISSUER);
        registry.add("notification.service-auth.jwks-url", () -> gatewayOrigin + "/api/service-auth/jwks.json");
        registry.add("notification.service-auth.transport", () -> "insecure-http-test");
        registry.add("notification.recovery.gateway-key-file", RECOVERY_FILE::toString);
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.rabbitmq.host", RABBIT::getHost);
        registry.add("spring.rabbitmq.port", RABBIT::getAmqpPort);
        registry.add("spring.rabbitmq.username", RABBIT::getAdminUsername);
        registry.add("spring.rabbitmq.password", RABBIT::getAdminPassword);
    }

    @Autowired NotificationIntakeService intake;
    @Autowired NotificationQueryService queries;
    @Autowired com.uobkh.notification.intake.NotificationOutcomeService outcomes;
    @Autowired TemplateService templates;
    @Autowired TemplateDraftService templateDrafts;
    @Autowired RecipientGroupService groups;
    @Autowired DeliveryDispatcher dispatcher;
    @Autowired RabbitTemplate rabbit;
    @Autowired AmqpAdmin admin;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper objectMapper;
    @Autowired RecordingMailSender mail;
    @Autowired MutableClock clock;
    @Value("${local.server.port}") int port;

    @Test
    void requiresServiceJwtForApiRequests() throws Exception {
        for (String path : List.of("/api/v1/templates", "/api/v1/unknown", "/api/v1",
                "/%61pi/v1/tem%70lates", "/api;test=1/v1/templates")) {
            assertServiceError(serviceRequest("GET", path), 401, "NOTIFICATION_SERVICE_AUTH_REQUIRED");
        }
        assertThat(serviceRequest("GET", "/actuator/health/liveness").statusCode()).isEqualTo(200);
    }

    @Test
    void rejectsInvalidServiceCredentials() throws Exception {
        String path = "/api/v1/templates";
        var claims = serviceClaims("workflow-service", TEMPLATES_SCOPE);
        var header = serviceHeader().build();
        var now = Instant.now();
        assertServiceError(serviceRequest("GET", path, "Bearer invalid"), 401, "NOTIFICATION_SERVICE_AUTH_REQUIRED");
        for (String invalid : List.of(
                signed(serviceKey(), header, claims),
                signed(SIGNING_KEY, serviceHeader().type(new JOSEObjectType("JWT")).build(), claims),
                signed(SIGNING_KEY, serviceHeader().type(new JOSEObjectType("WORKBENCH-SERVICE+JWT")).build(), claims),
                signed(SIGNING_KEY, serviceHeader().keyID("unknown-test-key").build(), claims),
                signed(SIGNING_KEY, header, new JWTClaimsSet.Builder(claims).issuer("unknown-test-issuer").build()),
                signed(SIGNING_KEY, header, new JWTClaimsSet.Builder(claims).audience("workflow").build()),
                signed(SIGNING_KEY, header, new JWTClaimsSet.Builder(claims).audience(List.of("notification", "workflow")).build()),
                signed(SIGNING_KEY, header, new JWTClaimsSet.Builder(claims).issueTime(Date.from(now.minusSeconds(65)))
                        .notBeforeTime(Date.from(now.minusSeconds(65))).expirationTime(Date.from(now.minusSeconds(5))).build()),
                signed(SIGNING_KEY, header, new JWTClaimsSet.Builder(claims).notBeforeTime(Date.from(now.plusSeconds(20))).build()),
                signed(SIGNING_KEY, header, new JWTClaimsSet.Builder(claims).expirationTime(Date.from(now.plusSeconds(90))).build()))) {
            assertServiceError(serviceRequest("GET", path, invalid), 401, "NOTIFICATION_SERVICE_AUTH_REQUIRED");
        }
        String valid = serviceToken("workflow-service", TEMPLATES_SCOPE);
        assertServiceError(serviceRequest("GET", path, valid, valid), 401, "NOTIFICATION_SERVICE_AUTH_REQUIRED");
        assertServiceError(serviceRequest("GET", path, valid + ", " + valid), 401, "NOTIFICATION_SERVICE_AUTH_REQUIRED");
        assertServiceError(serviceRequest("GET", path, valid + ","), 401, "NOTIFICATION_SERVICE_AUTH_REQUIRED");
        assertThat(serviceRequest("GET", path, valid).statusCode()).isEqualTo(200);
    }

    @Test
    void refreshesAnUnknownKeyWithoutBlockingCachedKeysAndLimitsFurtherFetches() throws Exception {
        String path = "/api/v1/templates";
        String existing = serviceToken("workflow-service", TEMPLATES_SCOPE);
        assertThat(serviceRequest("GET", path, existing).statusCode()).isEqualTo(200);
        var rotated = new ECKeyGenerator(Curve.P_256).keyID("notification-test-rotation").generate();
        var claims = serviceClaims("workflow-service", TEMPLATES_SCOPE);
        String newToken = signed(rotated, serviceHeader().keyID(rotated.getKeyID()).build(), claims);
        var rotation = new JwksRotation(new JWKSet(List.of(SIGNING_KEY.toPublicJWK(), rotated.toPublicJWK())),
                new CountDownLatch(1), new CountDownLatch(1));
        jwksRotation = rotation;
        try (var requests = Executors.newFixedThreadPool(3)) {
            var refreshing = requests.submit(() -> await().atMost(Duration.ofSeconds(12))
                    .pollInterval(Duration.ofMillis(200)).until(() -> serviceRequest("GET", path, newToken).statusCode() == 200));
            java.util.concurrent.Future<HttpResponse<String>> waiting;
            try {
                assertThat(rotation.started().await(9, TimeUnit.SECONDS)).isTrue();
                var cached = requests.submit(() -> serviceRequest("GET", path, existing));
                assertThat(cached.get(2, TimeUnit.SECONDS).statusCode()).isEqualTo(200);
                waiting = requests.submit(() -> serviceRequest("GET", path, newToken));
            } finally {
                rotation.release().countDown();
            }
            assertThat(waiting.get(6, TimeUnit.SECONDS).statusCode()).isEqualTo(200);
            refreshing.get(6, TimeUnit.SECONDS);
            int fetches = JWKS_FETCHES.get();
            String unknown = signed(rotated, serviceHeader().keyID("notification-test-unpublished").build(), claims);
            assertServiceError(serviceRequest("GET", path, unknown), 401, "NOTIFICATION_SERVICE_AUTH_REQUIRED");
            assertThat(JWKS_FETCHES.get()).isEqualTo(fetches);
        } finally {
            jwksRotation = null;
        }
    }

    @Test
    void bindsGatewayTokensToTheExactMethodAndRawRequestTarget() throws Exception {
        String path = "/api/v1/tem%70lates";
        String rawTarget = path + "?probe=%61+%2F";
        String token = gatewayToken("GET", rawTarget);
        assertThat(serviceRequest("GET", rawTarget, token).statusCode()).isEqualTo(200);
        String forbidden = "NOTIFICATION_SERVICE_SCOPE_FORBIDDEN";
        assertServiceError(serviceRequest("GET", "/api/v1/templates?probe=%61+%2F", token), 403, forbidden);
        assertServiceError(serviceRequest("GET", path + "?probe=a+%2F", token), 403, forbidden);
        assertServiceError(serviceRequest("GET", path, token), 403, forbidden);
        assertServiceError(serviceRequest("GET", "/api/v1/templates/published-page?probe=%61+%2F", token), 403, forbidden);
        assertServiceError(serviceRequest("POST", rawTarget, token), 403, forbidden);
        assertServiceError(serviceRequest("GET", path, serviceToken("workbench-api", TEMPLATES_SCOPE)), 403, forbidden);
    }

    @Test
    void limitsEachGrantedScopeToItsRoutes() throws Exception {
        var tokens = Map.of(
                TEMPLATES_SCOPE, serviceToken("workflow-service", TEMPLATES_SCOPE),
                RECIPIENTS_SCOPE, serviceToken("pif-service", RECIPIENTS_SCOPE),
                OUTCOMES_SCOPE, serviceToken("workflow-service", OUTCOMES_SCOPE));
        record Route(String method, String path, String scope) {
            boolean allows(String grant) {
                return scope.equals(grant) || GATEWAY_SCOPE.equals(grant) && !List.of(SEND_SCOPE, READ_SCOPE).contains(scope);
            }
        }
        for (var route : List.of(
                new Route("GET", "/templates", TEMPLATES_SCOPE),
                new Route("GET", "/templates/published-page", TEMPLATES_SCOPE),
                new Route("GET", "/templates/pif.client-trade-notice/versions", TEMPLATES_SCOPE),
                new Route("GET", "/templates/pif.client-trade-notice/versions/1", TEMPLATES_SCOPE),
                new Route("GET", "/recipient-groups", RECIPIENTS_SCOPE),
                new Route("GET", "/recipient-groups/pif.trade-ops", RECIPIENTS_SCOPE),
                new Route("POST", "/notifications/outcomes", OUTCOMES_SCOPE),
                new Route("POST", "/notifications", SEND_SCOPE),
                new Route("GET", "/notifications/test:id", READ_SCOPE),
                new Route("HEAD", "/notifications/test:id", READ_SCOPE),
                new Route("GET", "/templates/pif.client-trade-notice/draft", GATEWAY_SCOPE),
                new Route("PUT", "/templates/pif.client-trade-notice/draft", GATEWAY_SCOPE),
                new Route("POST", "/templates/pif.client-trade-notice/draft/publish", GATEWAY_SCOPE),
                new Route("POST", "/templates/pif.client-trade-notice/versions", GATEWAY_SCOPE),
                new Route("GET", "/template-authoring/access", GATEWAY_SCOPE),
                new Route("PUT", "/recipient-groups/pif.trade-ops", GATEWAY_SCOPE),
                new Route("GET", "/deliveries", GATEWAY_SCOPE),
                new Route("POST", "/deliveries/1/retry", GATEWAY_SCOPE),
                new Route("GET", "/unknown", GATEWAY_SCOPE))) {
            String path = "/api/v1" + route.path();
            var routeTokens = new java.util.HashMap<>(tokens);
            routeTokens.put(GATEWAY_SCOPE, gatewayToken(route.method(), path));
            for (var token : routeTokens.entrySet()) {
                var result = serviceRequest(route.method(), path, token.getValue());
                if (route.allows(token.getKey())) {
                    assertThat(result.statusCode()).as("%s %s", route, token.getKey()).isNotEqualTo(401);
                    assertThat(result.body()).doesNotContain("NOTIFICATION_SERVICE_SCOPE_FORBIDDEN");
                } else {
                    assertThat(result.statusCode()).as("%s %s", route, token.getKey()).isEqualTo(403);
                    if (!"HEAD".equals(route.method())) {
                        assertServiceError(result, 403, "NOTIFICATION_SERVICE_SCOPE_FORBIDDEN");
                    }
                }
            }
        }
        assertServiceError(serviceRequest("GET", "/api/v1/templates", serviceToken("workflow-service", GATEWAY_SCOPE)),
                403, "NOTIFICATION_SERVICE_SCOPE_FORBIDDEN");
        assertServiceError(serviceRequest("GET", "/api/v1/templates", serviceToken("workflow-service", TEMPLATES_SCOPE + ".other")),
                403, "NOTIFICATION_SERVICE_SCOPE_FORBIDDEN");
        assertThat(serviceRequest("GET", "/api/v1/recipient-groups",
                serviceToken("pif-service", TEMPLATES_SCOPE + " " + RECIPIENTS_SCOPE)).statusCode()).isEqualTo(200);
        assertServiceError(gatewayServiceRequest("GET", "/api/v1/%6eotifications/test:id"),
                403, "NOTIFICATION_SERVICE_SCOPE_FORBIDDEN");
        assertServiceError(gatewayServiceRequest("GET", "/api/v1/template-authoring/access"),
                403, "TEMPLATE_AUTHORING_FORBIDDEN");
        assertServiceError(gatewayServiceRequest("GET", "/api/v1/deliveries"),
                403, "NOTIFICATION_DELIVERY_LIST_FORBIDDEN");
        assertServiceError(gatewayServiceRequest("POST", "/api/v1/deliveries/1/retry"),
                403, "NOTIFICATION_RECOVERY_FORBIDDEN");
    }

    private HttpResponse<String> gatewayServiceRequest(String method, String path) throws Exception {
        return serviceRequest(method, path, gatewayToken(method, path));
    }

    private HttpResponse<String> serviceRequest(String method, String path, String... headers) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header("Content-Type", "application/json")
                .method(method, "POST".equals(method) || "PUT".equals(method)
                        ? HttpRequest.BodyPublishers.ofString(path.endsWith("/outcomes") ? "{\"notificationIds\":[]}" : "{}")
                        : HttpRequest.BodyPublishers.noBody());
        for (String header : headers) request.header(SERVICE_HEADER, header);
        return SERVICE_HTTP.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    private void assertServiceError(HttpResponse<String> result, int status, String code) throws Exception {
        assertThat(result.statusCode()).describedAs(code).isEqualTo(status);
        assertThat(objectMapper.readTree(result.body()).path("code").asText()).isEqualTo(code);
    }

    private static ECKey serviceKey() {
        try {
            return new ECKeyGenerator(Curve.P_256).keyID("notification-test-key").generate();
        } catch (JOSEException failure) {
            throw new IllegalStateException(failure);
        }
    }

    private static String gatewayToken(String method, String target) throws JOSEException {
        return gatewayToken(method, target, null);
    }

    private static String gatewayToken(String method, String target, String actor) throws JOSEException {
        URI uri = URI.create(target);
        var claims = new JWTClaimsSet.Builder(serviceClaims("workbench-api", GATEWAY_SCOPE))
                .claim("method", method).claim("path", uri.getRawPath())
                .claim("query", java.util.Objects.toString(uri.getRawQuery(), "")).claim("actor", actor).build();
        return signed(SIGNING_KEY, serviceHeader().build(), claims);
    }

    private static String serviceToken(String subject, String scope) throws JOSEException {
        return signed(SIGNING_KEY, serviceHeader().build(), serviceClaims(subject, scope));
    }

    private static JWSHeader.Builder serviceHeader() {
        return new JWSHeader.Builder(JWSAlgorithm.ES256)
                .type(new JOSEObjectType("workbench-service+jwt")).keyID(SIGNING_KEY.getKeyID());
    }

    private static JWTClaimsSet serviceClaims(String subject, String scope) {
        var now = Instant.now();
        return new JWTClaimsSet.Builder().issuer(SERVICE_ISSUER).audience("notification").subject(subject)
                .jwtID(UUID.randomUUID().toString()).issueTime(Date.from(now)).notBeforeTime(Date.from(now))
                .expirationTime(Date.from(now.plusSeconds(60))).claim("scope", scope).build();
    }

    private static String signed(ECKey key, JWSHeader header, JWTClaimsSet claims) throws JOSEException {
        var jwt = new SignedJWT(header, claims);
        jwt.sign(new ECDSASigner(key));
        return "Bearer " + jwt.serialize();
    }

    @BeforeEach
    void reset() {
        admin.purgeQueue("notification.send.v1.dlq", false);
        jdbc.execute("TRUNCATE notification_dead_letter_event, notification_dead_letter, notification_dead_letter_rejection, notification_intake_outcome");
        mail.sent.clear();
        mail.failing.set(false);
        mail.refusing.clear();
        mail.deferring.clear();
        clock.set(Instant.parse("2026-09-22T00:00:00Z"));
        jdbc.update("DELETE FROM notification_delivery");
        jdbc.update("DELETE FROM notification");
        if (templates.list().stream().noneMatch(t -> t.key().equals("pif.client-trade-notice"))) {
            templates.createVersion("pif.client-trade-notice", new CreateTemplateVersionRequest("PIF client notice",
                    "Trade notification - {{instrument}}",
                    "Dear {{recipient.name}},\n{{orderType}} {{quantity}} {{instrument}}. Ref {{caseNumber}}",
                    "<p>Dear {{recipient.name}}, {{orderType}} {{quantity}} {{instrument}}</p>"), "test");
        }
        groups.replace("pif.trade-ops", new ReplaceRecipientGroupRequest("Trade ops",
                List.of(new Recipient("ops@example.com", "Trade Ops"), new Recipient("desk@bank.test", "Desk"))), "test");
    }

    @Test
    void legacyDraftFixturesAreHiddenFromPublishedReadsAndUnauthenticatedAuthoring() throws Exception {
        String key = "test.draft-" + UUID.randomUUID();
        var saved = templateDrafts.save(key, new SaveDraftRequest(0L, null, null, "", "Half written {{", null), "fixture");
        assertThat(saved.lockVersion()).isPositive();
        assertThat(templateDrafts.get(key).textBody()).contains("Half written {{");
        assertThat(templateHttp("GET", "/templates/" + key + "/draft", null).statusCode()).isEqualTo(403);
        assertThat(templateHttp("GET", "/templates?includeDrafts=true", null).statusCode()).isEqualTo(403);
        assertThat(templateHttp("GET", "/templates", null).body()).doesNotContain(key, "hasDraft");
        assertThat(templateHttp("GET", "/templates/published-page?size=100", null).body()).doesNotContain(key);
        assertThat(templateHttp("GET", "/templates/" + key + "/versions", null).statusCode()).isEqualTo(404);
        assertThat(templateHttp("POST", "/templates/" + key + "/draft/publish", Map.of("lockVersion", saved.lockVersion())).statusCode()).isEqualTo(403);
        assertThatThrownBy(() -> intake.accept(commandForTemplate(id(), key), IntakeChannel.HTTP, "tester"))
                .isInstanceOfSatisfying(ApiException.class, error -> assertThat(error.code()).isEqualTo("TEMPLATE_NOT_FOUND"));
        var ready = templateDrafts.save(key, new SaveDraftRequest(saved.lockVersion(), null, null, "Ready", "Complete body", null), "fixture");
        var published = templateDrafts.publish(key, new PublishDraftRequest(ready.lockVersion()), "fixture");
        assertThat(published.version()).isEqualTo(1);
        assertThat(templates.resolve(key, null).version()).isEqualTo(1);
        assertThat(templates.resolve(key, 1).textBody()).isEqualTo("Complete body");
        assertThat(templateHttp("GET", "/templates/published-page?size=100", null).body()).contains(key);
        assertThat(templateHttp("GET", "/templates/published-page?afterKey="+key+"&size=100", null).body()).doesNotContain(key);
        assertThat(templateHttp("GET", "/templates/published-page?size=101", null).statusCode()).isEqualTo(400);
        assertThatThrownBy(() -> templateDrafts.get(key)).isInstanceOfSatisfying(ApiException.class,
                error -> assertThat(error.status().value()).isEqualTo(404));
        assertThatThrownBy(() -> templateDrafts.publish(key, new PublishDraftRequest(ready.lockVersion()), "fixture"))
                .isInstanceOfSatisfying(ApiException.class, error -> assertThat(error.status().value()).isEqualTo(409));
        assertThat(templates.versions(key)).hasSize(1);
    }

    @Test
    void draftChangesCannotChangePinnedOrLatestPublishedEmailsAndRejectStaleEditors() {
        String key = "test.pinned-" + UUID.randomUUID();
        templates.createVersion(key, new CreateTemplateVersionRequest("original", "Original", "Original body", null), "author");
        var draft = templateDrafts.save(key, new SaveDraftRequest(0L, 1, "next", "Next", "Next body", null), "author");
        assertThat(templates.resolve(key, null).subject()).isEqualTo("Original");
        assertThat(templates.resolve(key, 1).subject()).isEqualTo("Original");
        assertThatThrownBy(() -> templates.resolve(key, 2)).isInstanceOf(ApiException.class);
        var edited = templateDrafts.save(key, new SaveDraftRequest(draft.lockVersion(), 1, "next", "Final", "Final body", null), "editor");
        assertThatThrownBy(() -> templateDrafts.save(key, new SaveDraftRequest(draft.lockVersion(), 1, "stale", "Lost", "Lost", null), "other"))
                .isInstanceOfSatisfying(ApiException.class, error -> assertThat(error.code()).isEqualTo("TEMPLATE_DRAFT_CHANGED"));
        assertThatThrownBy(() -> templateDrafts.publish(key, new PublishDraftRequest(draft.lockVersion()), "other"))
                .isInstanceOf(ApiException.class);
        assertThat(templateDrafts.get(key).subject()).isEqualTo("Final");
        var published = templateDrafts.publish(key, new PublishDraftRequest(edited.lockVersion()), "publisher");
        assertThat(published.version()).isEqualTo(2);
        assertThat(templates.resolve(key, null).subject()).isEqualTo("Final");
        assertThat(templates.resolve(key, 1).subject()).isEqualTo("Original");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM configuration_audit WHERE entity_key=? AND action='VERSION_PUBLISHED'", Integer.class, key)).isEqualTo(1);
    }

    @Test
    void legacyHttpWritesAndPersonalDraftCreationRejectSpoofedActor() throws Exception {
        String key = "test.validation-" + UUID.randomUUID();
        String path = "/templates/" + key;
        assertThat(templateHttp("PUT", path + "/draft", Map.of("lockVersion", 0, "subject", "Title", "textBody", "Body")).statusCode()).isEqualTo(403);
        assertThat(templateHttp("POST", path + "/draft/publish", Map.of("lockVersion", 1)).statusCode()).isEqualTo(403);
        assertThat(templateHttp("POST", path + "/versions", Map.of("subject", "Title", "textBody", "Body")).statusCode()).isEqualTo(403);
        assertThat(templateHttp("POST", "/template-authoring/drafts", Map.of("resourceKey", key)).statusCode()).isEqualTo(403);
        assertThat(templateHttp("GET", path + "/versions", null).statusCode()).isEqualTo(404);
    }

    private HttpResponse<String> templateHttp(String method, String path, Object body) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/v1" + path))
                .header(SERVICE_HEADER, gatewayToken(method, "/api/v1" + path, "template-test"))
                .header("Content-Type", "application/json").header("X-Actor", "template-test")
                .method(method, body == null ? HttpRequest.BodyPublishers.noBody()
                        : HttpRequest.BodyPublishers.ofString(objectMapper.writeValueAsString(body))).build();
        return HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString());
    }

    @Test
    void anOldEditorCannotSaveOrPublishANewDraftAfterItsOriginalDraftWasPublished() {
        String key = "test.successor-" + UUID.randomUUID();
        var original = templateDrafts.save(key, new SaveDraftRequest(0L, null, null, "First", "First body", null), "author");
        templateDrafts.publish(key, new PublishDraftRequest(original.lockVersion()), "author");
        var successor = templateDrafts.save(key, new SaveDraftRequest(0L, null, null, "Second", "Second body", null), "author");
        assertThat(successor.lockVersion()).isGreaterThan(original.lockVersion());
        assertThatThrownBy(() -> templateDrafts.publish(key, new PublishDraftRequest(original.lockVersion()), "stale"))
                .isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> templateDrafts.save(key,
                new SaveDraftRequest(original.lockVersion(), null, null, "Overwrite", "Overwrite", null), "stale"))
                .isInstanceOf(ApiException.class);
        assertThat(templateDrafts.get(key).subject()).isEqualTo("Second");
        assertThat(templates.versions(key)).hasSize(1);
    }

    @Test
    void concurrentEditorsCannotBothSaveTheSameDraftRevision() throws Exception {
        String key = "test.concurrent-" + UUID.randomUUID();
        var original = templateDrafts.save(key, new SaveDraftRequest(0L, null, null, "Original", "Body", null), "author");
        var barrier = new java.util.concurrent.CyclicBarrier(2);
        try (var executor = java.util.concurrent.Executors.newFixedThreadPool(2)) {
            var tasks = java.util.stream.Stream.of("First", "Second").<java.util.concurrent.Callable<String>>map(subject -> () -> {
                barrier.await(10, java.util.concurrent.TimeUnit.SECONDS);
                try {
                    templateDrafts.save(key, new SaveDraftRequest(original.lockVersion(), null, null, subject, "Body", null), "editor");
                    return "SAVED";
                } catch (ApiException error) { return error.code(); }
            }).toList();
            var futures = executor.invokeAll(tasks, 20, java.util.concurrent.TimeUnit.SECONDS);
            assertThat(List.of(futures.get(0).get(), futures.get(1).get()))
                    .containsExactlyInAnyOrder("SAVED", "TEMPLATE_DRAFT_CHANGED");
        }
        assertThat(templateDrafts.get(key).subject()).isIn("First", "Second");
        assertThat(templates.list()).noneMatch(item -> item.key().equals(key));
    }

    @Test
    void rendersOnePerRecipientSendsAllowlistedAddressesAndSuppressesTheRest() {
        AcceptResult result = intake.accept(command(id(), List.of(new Recipient("Client@Example.com", "Acme")),
                List.of("pif.trade-ops")), IntakeChannel.HTTP, "tester");

        assertThat(result.created()).isTrue();
        assertThat(result.notification().deliveries()).extracting(DeliveryResponse::address, DeliveryResponse::status)
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple("client@example.com", "PENDING"),
                        org.assertj.core.groups.Tuple.tuple("desk@bank.test", "SUPPRESSED"),
                        org.assertj.core.groups.Tuple.tuple("ops@example.com", "PENDING"));

        dispatcher.dispatchDue();

        assertThat(mail.sent).hasSize(2);
        assertThat(subjects()).containsOnly("Trade notification - AAPL");
        assertThat(queries.get(result.notification().notificationId()).status()).isEqualTo(NotificationStatus.SENT);
    }

    @Test
    void copiesAreAttachedToEveryEmailWithoutDuplicatesAndRespectTheAllowlist() throws Exception {
        String id = id();
        Recipients recipients = new Recipients(List.of(new Recipient("client@example.com", "Acme")), List.of(),
                List.of(new Recipient("tr@example.com", "TR"), new Recipient("client@example.com", "Acme"),
                        new Recipient("outsider@bank.test", "Outsider")),
                List.of(new Recipient("TR@example.com", "TR"), new Recipient("audit@example.com", "Audit")));
        AcceptResult result = intake.accept(command(id, recipients), IntakeChannel.HTTP, "tester");

        assertThat(result.notification().deliveries().getFirst().copies())
                .extracting(CopyResponse::kind, CopyResponse::address, CopyResponse::status)
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple("CC", "outsider@bank.test", "SUPPRESSED"),
                        org.assertj.core.groups.Tuple.tuple("CC", "tr@example.com", "PENDING"),
                        org.assertj.core.groups.Tuple.tuple("BCC", "audit@example.com", "PENDING"));

        dispatcher.dispatchDue();

        assertThat(mail.sent).hasSize(1);
        MimeMessage sent = mail.sent.getFirst();
        assertThat(addresses(sent, Message.RecipientType.TO)).containsExactly("client@example.com");
        assertThat(addresses(sent, Message.RecipientType.CC)).containsExactly("tr@example.com");
        assertThat(addresses(sent, Message.RecipientType.BCC)).containsExactly("audit@example.com");
        assertThat(queries.get(id).status()).isEqualTo(NotificationStatus.SENT);
        assertThat(queries.get(id).deliveries().getFirst().copies())
                .extracting(CopyResponse::address, CopyResponse::status)
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple("outsider@bank.test", "SUPPRESSED"),
                        org.assertj.core.groups.Tuple.tuple("tr@example.com", "SENT"),
                        org.assertj.core.groups.Tuple.tuple("audit@example.com", "SENT"));
    }

    @Test
    void copiesOfASuppressedEmailAreSuppressedToo() {
        String id = id();
        AcceptResult result = intake.accept(command(id, new Recipients(
                List.of(new Recipient("desk@bank.test", "Desk")), List.of(),
                List.of(new Recipient("tr@example.com", "TR")), List.of())), IntakeChannel.HTTP, "tester");

        DeliveryResponse delivery = result.notification().deliveries().getFirst();
        assertThat(delivery.status()).isEqualTo("SUPPRESSED");
        assertThat(delivery.copies()).extracting(CopyResponse::address, CopyResponse::status)
                .containsExactly(org.assertj.core.groups.Tuple.tuple("tr@example.com", "SUPPRESSED"));

        dispatcher.dispatchDue();
        assertThat(mail.sent).isEmpty();
    }

    @Test
    void aWorkerWhoseRowWasReclaimedDoesNotAlsoSendIt() {
        String id = id();
        intake.accept(command(id, List.of(new Recipient("client@example.com", "Acme")), List.of()),
                IntakeChannel.HTTP, "tester");
        List<ClaimedDelivery> stalled = dispatcher.claim();
        assertThat(stalled).hasSize(1);

        clock.advance(Duration.ofMinutes(6));
        dispatcher.dispatchDue();
        dispatcher.deliver(stalled.getFirst());

        assertThat(mail.sent).hasSize(1);
        DeliveryResponse delivery = queries.get(id).deliveries().getFirst();
        assertThat(delivery.status()).isEqualTo("SENT");
        assertThat(delivery.attempts()).isEqualTo(2);
    }

    @Test
    void aLeaseThatExpiresOnTheLastAttemptEndsAsFailed() {
        String id = id();
        intake.accept(command(id, List.of(new Recipient("client@example.com", "Acme")), List.of()),
                IntakeChannel.HTTP, "tester");
        jdbc.update("UPDATE notification_delivery SET status='SENDING', attempts=2, lease_until=?",
                Timestamp.from(clock.instant().minus(Duration.ofMinutes(1))));

        dispatcher.dispatchDue();

        DeliveryResponse delivery = queries.get(id).deliveries().getFirst();
        assertThat(delivery.status()).isEqualTo("FAILED");
        assertThat(delivery.lastError()).contains("Lease expired on the last attempt");
        assertThat(mail.sent).isEmpty();
    }

    @Test
    void copiesThatGotTheEmailAreNotSentItAgainWhenThePrimaryIsRetried() throws Exception {
        String id = id();
        mail.deferring.add("client@example.com");
        intake.accept(command(id, new Recipients(List.of(new Recipient("client@example.com", "Acme")), List.of(),
                List.of(new Recipient("tr@example.com", "TR")), List.of())), IntakeChannel.HTTP, "tester");

        dispatcher.dispatchDue();

        DeliveryResponse afterDeferral = queries.get(id).deliveries().getFirst();
        assertThat(afterDeferral.status()).as("a 4xx for the primary is temporary").isEqualTo("PENDING");
        assertThat(afterDeferral.copies()).extracting(CopyResponse::status).containsExactly("SENT");

        mail.deferring.clear();
        clock.advance(Duration.ofHours(1));
        dispatcher.dispatchDue();

        assertThat(queries.get(id).deliveries().getFirst().status()).isEqualTo("SENT");
        assertThat(mail.sent).hasSize(2);
        assertThat(addresses(mail.sent.get(1), Message.RecipientType.CC)).isEmpty();
    }

    @Test
    void aRefusedCopyDoesNotMakeATemporaryPrimaryFailurePermanent() {
        String id = id();
        mail.deferring.add("client@example.com");
        mail.refusing.add("tr@example.com");
        intake.accept(command(id, new Recipients(List.of(new Recipient("client@example.com", "Acme")), List.of(),
                List.of(new Recipient("tr@example.com", "TR")), List.of())), IntakeChannel.HTTP, "tester");

        dispatcher.dispatchDue();

        DeliveryResponse delivery = queries.get(id).deliveries().getFirst();
        assertThat(delivery.status()).isEqualTo("PENDING");
        assertThat(delivery.copies()).extracting(CopyResponse::status).containsExactly("REJECTED");
    }

    @Test
    void aCopyTheServerRefusesDoesNotBlockThePrimaryRecipient() {
        String id = id();
        mail.refusing.add("tr@example.com");
        intake.accept(command(id, new Recipients(List.of(new Recipient("client@example.com", "Acme")), List.of(),
                List.of(new Recipient("tr@example.com", "TR")), List.of())), IntakeChannel.HTTP, "tester");

        dispatcher.dispatchDue();

        DeliveryResponse delivery = queries.get(id).deliveries().getFirst();
        assertThat(delivery.status()).isEqualTo("SENT");
        assertThat(delivery.copies()).extracting(CopyResponse::address, CopyResponse::status)
                .containsExactly(org.assertj.core.groups.Tuple.tuple("tr@example.com", "REJECTED"));
    }

    @Test
    void sameCommandIsIdempotentAndConflictingReuseIsRejected() {
        String id = id();
        NotificationCommand command = command(id, List.of(new Recipient("client@example.com", "Acme")), List.of());
        assertThat(intake.accept(command, IntakeChannel.HTTP, "tester").created()).isTrue();
        assertThat(intake.accept(command, IntakeChannel.AMQP, "tester").created()).isFalse();
        assertThat(queries.get(id).deliveries()).hasSize(1);

        NotificationCommand different = command(id, List.of(new Recipient("other@example.com", "Other")), List.of());
        assertThatThrownBy(() -> intake.accept(different, IntakeChannel.HTTP, "tester"))
                .isInstanceOf(ApiException.class)
                .extracting(e -> ((ApiException) e).code()).isEqualTo("IDEMPOTENCY_CONFLICT");
    }

    @Test
    void transientFailuresBackOffThenFailAndCanBeRetriedByAnOperator() {
        String id = id();
        intake.accept(command(id, List.of(new Recipient("client@example.com", "Acme")), List.of()), IntakeChannel.HTTP, "tester");
        mail.failing.set(true);

        dispatcher.dispatchDue();
        DeliveryResponse afterFirst = queries.get(id).deliveries().getFirst();
        assertThat(afterFirst.status()).isEqualTo("PENDING");
        assertThat(afterFirst.nextAttemptAt()).isAfter(clock.instant());
        assertThat(outcomes.get(List.of(id)).getFirst().failed()).isTrue();
        assertThat(outcomes.get(List.of(id)).getFirst().settled()).isFalse();

        dispatcher.dispatchDue();
        assertThat(queries.get(id).deliveries().getFirst().status()).as("not due yet").isEqualTo("PENDING");

        clock.advance(Duration.ofHours(1));
        dispatcher.dispatchDue();
        DeliveryResponse exhausted = queries.get(id).deliveries().getFirst();
        assertThat(exhausted.status()).isEqualTo("FAILED");
        assertThat(exhausted.attempts()).isEqualTo(2);

        mail.failing.set(false);
        mail.refusing.clear();
        queries.retry(exhausted.id(), "operator");
        assertThat(outcomes.get(List.of(id)).getFirst().failed()).isTrue();
        dispatcher.dispatchDue();
        assertThat(queries.get(id).status()).isEqualTo(NotificationStatus.SENT);
        assertThat(outcomes.get(List.of(id)).getFirst().settled()).isTrue();
        assertThat(outcomes.get(List.of(id)).getFirst().failed()).isFalse();
    }

    @Test
    void consumesCommandsFromRabbitMqAndDeadLettersInvalidOnes() throws Exception {
        String id = id();
        publishAsProducer(objectMapper.writeValueAsBytes(
                command(id, List.of(new Recipient("client@example.com", "Acme")), List.of())));

        awaitStored(id);
        assertThat(queries.get(id).intakeChannel()).isEqualTo(IntakeChannel.AMQP);
        dispatcher.dispatchDue();
        assertThat(queries.get(id).status()).isEqualTo(NotificationStatus.SENT);
        assertThat(mail.sent).hasSize(1);

        long before = admin.getQueueInfo("notification.send.v1.dlq").getMessageCount();
        publishAsProducer(objectMapper.writeValueAsBytes(commandForTemplate(id(), "does.not.exist")));
        publishAsProducer("not json".getBytes(StandardCharsets.UTF_8));

        await().atMost(Duration.ofSeconds(20)).untilAsserted(() ->
                assertThat(admin.getQueueInfo("notification.send.v1.dlq").getMessageCount()).isGreaterThanOrEqualTo(before + 2));
    }

    @Test
    void acceptsOnlyRegisteredProducersWhoseCommandsCarryTheirOwnKey() throws Exception {
        long before = admin.getQueueInfo("notification.send.v1.dlq").getMessageCount();
        String anonymous = id();
        rabbit.send("notification", "notification.send.v1", MessageBuilder.withBody(objectMapper.writeValueAsBytes(
                command(anonymous, List.of(new Recipient("client@example.com", "Acme")), List.of()))).build());
        String wrongSource = id();
        publishAsProducer(objectMapper.writeValueAsBytes(new NotificationCommand(wrongSource,
                new TemplateRef("pif.client-trade-notice", null),
                new Recipients(List.of(new Recipient("client@example.com", null)), List.of()),
                Map.of(), new Correlation("workflow", null, null, null, null, null, null))));
        String wrongPrefix = "workflow:" + UUID.randomUUID();
        publishAsProducer(objectMapper.writeValueAsBytes(
                command(wrongPrefix, List.of(new Recipient("client@example.com", "Acme")), List.of())));

        await().atMost(Duration.ofSeconds(20)).untilAsserted(() ->
                assertThat(admin.getQueueInfo("notification.send.v1.dlq").getMessageCount()).isGreaterThanOrEqualTo(before + 3));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM notification WHERE notification_id IN (?, ?, ?)",
                Integer.class, anonymous, wrongSource, wrongPrefix)).isZero();
    }

    @Test
    void httpApiReturns202ThenAnIdempotent200() throws Exception {
        String json = objectMapper.writeValueAsString(
                command(id(), List.of(new Recipient("client@example.com", "Acme")), List.of()));
        HttpClient http = HttpClient.newHttpClient();
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/v1/notifications"))
                .header(SERVICE_HEADER, serviceToken("test-sender", SEND_SCOPE))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json)).build();

        HttpResponse<String> first = http.send(request, HttpResponse.BodyHandlers.ofString());
        HttpResponse<String> second = http.send(request, HttpResponse.BodyHandlers.ofString());

        assertThat(first.statusCode()).isEqualTo(202);
        assertThat(first.body()).contains("\"status\":\"IN_PROGRESS\"");
        assertThat(second.statusCode()).isEqualTo(200);
        String id = objectMapper.readTree(first.body()).path("notificationId").asText();
        assertThat(serviceRequest("GET", "/api/v1/notifications/" + id,
                serviceToken("test-reader", READ_SCOPE)).statusCode()).isEqualTo(200);
    }

    @Test
    void httpRejectsUnknownFieldsLikeTheListenerDoes() throws Exception {
        String json = objectMapper.writeValueAsString(
                        command(id(), List.of(new Recipient("client@example.com", "Acme")), List.of()))
                .replace("\"recipients\":{", "\"recipients\":{\"Bcc\":[{\"email\":\"audit@example.com\"}],");

        HttpResponse<String> response = send("POST", "/api/v1/notifications", json);

        assertThat(response.statusCode()).isEqualTo(400);
        assertThat(response.body()).contains("INVALID_REQUEST");
    }

    @Test
    void requestMistakesAreClientErrorsNotServerErrors() throws Exception {
        assertThat(send("POST", "/api/v1/deliveries/not-a-number/retry", "").statusCode()).isEqualTo(400);
        assertThat(send("GET", "/api/v1/deliveries?page=x", null).statusCode()).isEqualTo(400);
        assertThat(send("GET", "/api/v1/there-is-no-such-path", null).statusCode()).isEqualTo(404);
    }

    @Test
    void outcomeBatchIsBoundedReadOnlyAndDoesNotExposePrivateEmailOrSmtpErrors() throws Exception {
        String id = id();
        intake.accept(command(id, List.of(new Recipient("private@example.com", "Private")), List.of()), IntakeChannel.HTTP, "tester");
        mail.failing.set(true);
        dispatcher.dispatchDue();
        var response = send("POST", "/api/v1/notifications/outcomes", objectMapper.writeValueAsString(Map.of("notificationIds", List.of(id, id, "unknown:id"))));
        assertThat(response.statusCode()).isEqualTo(200);
        var data = objectMapper.readTree(response.body());
        assertThat(data).hasSize(2);
        assertThat(data.get(0).get("failed").asBoolean()).isTrue();
        assertThat(data.get(1).get("settled").asBoolean()).isFalse();
        assertThat(response.body()).doesNotContain("private@example.com", "Private", "subject", "textBody", "lastError", "SMTP");
        assertThat(send("POST", "/api/v1/notifications/outcomes", objectMapper.writeValueAsString(Map.of("notificationIds", java.util.Collections.nCopies(101, id)))).statusCode()).isEqualTo(400);
        assertThat(send("POST", "/api/v1/notifications/outcomes", "{\"notificationIds\":[\"\"]}").statusCode()).isEqualTo(400);
        assertThat(outcomes.get(List.of())).isEmpty();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM notification_dead_letter", Integer.class)).isZero();
        assertThat(mail.sent).isEmpty();
    }

    @Test
    void rejectedOwnedIntakeIsReportedWithoutApplicationDlqCapture() throws Exception {
        String id = id();
        String templateKey = "pif.intake-recovery-" + UUID.randomUUID();
        publishAsProducer(objectMapper.writeValueAsBytes(commandForTemplate(id, templateKey)));
        await().atMost(Duration.ofSeconds(20)).untilAsserted(() -> {
            var outcome = outcomes.get(List.of(id)).getFirst();
            assertThat(outcome.status()).isEqualTo("REJECTED");
            assertThat(outcome.failed()).isTrue();
            assertThat(outcome.settled()).isFalse();
            assertThat(outcome.recoveryAction()).isEqualTo("NOTIFICATION_DELIVERY");
        });
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM notification_dead_letter", Integer.class)).isZero();
        // Let bounded listener attempts finish before correcting the template or resetting fixtures.
        await().atMost(Duration.ofSeconds(20)).untilAsserted(() ->
                assertThat(admin.getQueueInfo("notification.send.v1.dlq").getMessageCount()).isEqualTo(1));
        templates.createVersion(templateKey, new CreateTemplateVersionRequest("Intake recovery", "Recovered", "Hello", null), "test");
        intake.accept(commandForTemplate(id, templateKey), IntakeChannel.HTTP, "operator");
        dispatcher.dispatchDue();
        assertThat(outcomes.get(List.of(id)).getFirst().settled()).isTrue();
        assertThat(outcomes.get(List.of(id)).getFirst().failed()).isFalse();
    }

    @Test
    void conflictingCommandDoesNotPoisonAnAcceptedDeliveryOutcome() throws Exception {
        String id = id();
        intake.accept(command(id, List.of(new Recipient("client@example.com", "Client")), List.of()), IntakeChannel.HTTP, "tester");
        dispatcher.dispatchDue();
        publishAsProducer(objectMapper.writeValueAsBytes(commandForTemplate(id, "pif.missing-conflict")));
        await().atMost(Duration.ofSeconds(20)).untilAsserted(() ->
                assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM notification_intake_outcome WHERE notification_id=? AND status='REJECTED'", Integer.class, id)).isEqualTo(1));
        await().atMost(Duration.ofSeconds(20)).untilAsserted(() ->
                assertThat(admin.getQueueInfo("notification.send.v1.dlq").getMessageCount()).isEqualTo(1));
        assertThat(outcomes.get(List.of(id)).getFirst().settled()).isTrue();
        assertThat(outcomes.get(List.of(id)).getFirst().failed()).isFalse();
        assertThat(mail.sent).hasSize(1);
    }

    @Test
    void historicalParkedFailuresRemainVisibleAndSettleOnlyAfterMatchingDelivery() throws Exception {
        String id = id();
        var command = command(id, List.of(new Recipient("client@example.com", "Client")), List.of());
        jdbc.update("""
                INSERT INTO notification_dead_letter(id,fingerprint,notification_id,original_user,source,body,status,reason,first_seen_at,last_seen_at)
                VALUES (?,repeat('a',64),?,?,?,?,'AWAITING_RETRY','Historical intake failure',?,?)
                """, UUID.randomUUID(), id, PRODUCER_USER, "pif-test", objectMapper.writeValueAsBytes(command),
                Timestamp.from(clock.instant()), Timestamp.from(clock.instant()));
        assertThat(outcomes.get(List.of(id)).getFirst().failed()).isTrue();
        assertThat(outcomes.get(List.of(id)).getFirst().recoveryAction()).isEqualTo("NOTIFICATION_DELIVERY");
        intake.accept(command, IntakeChannel.HTTP, "operator");
        assertThat(outcomes.get(List.of(id)).getFirst().settled()).isFalse();
        dispatcher.dispatchDue();
        assertThat(outcomes.get(List.of(id)).getFirst().settled()).isTrue();
        assertThat(outcomes.get(List.of(id)).getFirst().failed()).isFalse();
        assertThat(jdbc.queryForObject("SELECT status FROM notification_dead_letter WHERE notification_id=?", String.class, id)).isEqualTo("AWAITING_RETRY");
    }

    @Test
    void recipientGroupReplacementRequiresVerifiedEditorAndAuditsTheirIdentity() throws Exception {
        String key = "test.group-" + UUID.randomUUID();
        String path = "/api/v1/recipient-groups/" + key;
        String body = """
                {"description":"Test recipients","members":[{"email":"editor@example.com","name":"Editor"}]}
                """;
        var replacement = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header(SERVICE_HEADER, gatewayToken("PUT", path, "forged-actor"))
                .header("Content-Type", "application/json").header("X-Actor", "forged-actor")
                .header("X-User-Roles", "email-template-editor")
                .PUT(HttpRequest.BodyPublishers.ofString(body));
        var client = HttpClient.newHttpClient();
        var unverified = client.send(replacement.build(), HttpResponse.BodyHandlers.ofString());
        assertThat(unverified.statusCode()).isEqualTo(403);
        assertThat(unverified.body()).contains("TEMPLATE_AUTHORING_FORBIDDEN");
        var blankSession = client.send(replacement.copy().header("Authorization", "Bearer synthetic-editor")
                .header("X-Session-Id", "").build(), HttpResponse.BodyHandlers.ofString());
        assertThat(blankSession.statusCode()).isEqualTo(403);
        assertThat(blankSession.body()).contains("A verified user token and active Workbench session are required");
        var publisher = client.send(replacement.copy().header("Authorization", "Bearer synthetic-publisher")
                .header("X-Session-Id", EDITOR_SESSION).build(), HttpResponse.BodyHandlers.ofString());
        assertThat(publisher.statusCode()).isEqualTo(403);
        assertThat(publisher.body()).contains("TEMPLATE_AUTHORING_FORBIDDEN");
        var superadmin = client.send(replacement.copy().header("Authorization", "Bearer synthetic-superadmin")
                .header("X-Session-Id", EDITOR_SESSION).build(), HttpResponse.BodyHandlers.ofString());
        assertThat(superadmin.statusCode()).isEqualTo(403);
        assertThat(superadmin.body()).contains("TEMPLATE_AUTHORING_FORBIDDEN", "Email Template authoring role required");
        var unavailable = client.send(replacement.copy().header("Authorization", "Bearer synthetic-editor")
                .header("X-Session-Id", UNAVAILABLE_SESSION).build(), HttpResponse.BodyHandlers.ofString());
        assertThat(unavailable.statusCode()).isEqualTo(503);
        assertThat(unavailable.body()).contains("TEMPLATE_AUTHORING_ACCESS_UNAVAILABLE");
        assertThat(send("GET", path, null).statusCode()).isEqualTo(404);
        assertThat(jdbc.queryForList("SELECT actor FROM configuration_audit WHERE entity_key=?", String.class, key)).isEmpty();

        var editor = client.send(replacement.header("Authorization", "Bearer synthetic-editor")
                .header("X-Session-Id", EDITOR_SESSION).build(), HttpResponse.BodyHandlers.ofString());
        assertThat(editor.statusCode()).isEqualTo(200);
        assertThat(groups.get(key).updatedBy()).isEqualTo(EDITOR);
        assertThat(jdbc.queryForList("SELECT actor FROM configuration_audit WHERE entity_key=?", String.class, key))
                .containsExactly(EDITOR);
        assertThat(send("GET", path, null).body()).contains("editor@example.com");
        assertThat(send("GET", "/api/v1/recipient-groups", null).statusCode()).isEqualTo(200);
        assertThat(send("GET", "/api/v1/templates/pif.client-trade-notice/versions", null).statusCode()).isEqualTo(200);
    }

    @Test
    void deliveryListRequiresRecoveryKeyAndSupervisorOrSuperadmin() throws Exception {
        var denied = deliveries(null, "sup");
        assertThat(denied.statusCode()).isEqualTo(403);
        assertThat(denied.body()).contains("NOTIFICATION_DELIVERY_LIST_FORBIDDEN",
                "Supervisor or superadmin access through Workbench is required.");
        assertThat(deliveries("", "sup").statusCode()).isEqualTo(403);
        assertThat(deliveries("wrong-test-key", "sup").statusCode()).isEqualTo(403);
        assertThat(deliveries(RECOVERY_KEY, null).statusCode()).isEqualTo(403);
        assertThat(deliveries(RECOVERY_KEY, "").statusCode()).isEqualTo(403);
        assertThat(deliveries(RECOVERY_KEY, "tr, superadministrator").statusCode()).isEqualTo(403);
        assertThat(deliveries(RECOVERY_KEY, "tr, SUP").statusCode()).isEqualTo(200);
        assertThat(deliveries(RECOVERY_KEY, "superadmin").statusCode()).isEqualTo(200);
    }

    private HttpResponse<String> deliveries(String key, String roles) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/v1/deliveries"))
                .header(SERVICE_HEADER, gatewayToken("GET", "/api/v1/deliveries"));
        if (key != null) request.header("X-Notification-Recovery-Key", key);
        if (roles != null) request.header("X-User-Roles", roles);
        return HttpClient.newHttpClient().send(request.GET().build(), HttpResponse.BodyHandlers.ofString());
    }

    @Test
    void retiredDlqEndpointsAreAbsentAndSmtpRetryStillRequiresSupervisor() throws Exception {
        String id = id();
        intake.accept(command(id, List.of(new Recipient("client@example.com", "Client"), new Recipient("other@example.com", "Other")), List.of()), IntakeChannel.HTTP, "tester");
        mail.failing.set(true);
        dispatcher.dispatchDue();
        clock.advance(Duration.ofMinutes(1));
        dispatcher.dispatchDue();
        var delivery = queries.get(id).deliveries().getFirst();
        assertThat(delivery.status()).isEqualTo("FAILED");
        assertThat(send("GET", "/api/v1/dead-letters/page", null).statusCode()).isEqualTo(404);
        assertThat(send("POST", "/api/v1/dead-letters/replay", "{}").statusCode()).isEqualTo(404);
        String route = "/api/v1/deliveries/" + delivery.id() + "/retry";
        var denied = send("POST", route, "{}");
        assertThat(denied.statusCode()).isEqualTo(403);
        assertThat(denied.body()).contains("NOTIFICATION_RECOVERY_FORBIDDEN",
                "Authenticated supervisor delivery recovery through Workbench is required.");
        assertThat(recoveryPost(route, "tr").statusCode()).isEqualTo(403);
        assertThat(recoveryPost(route, "superadmin").statusCode()).isEqualTo(403);
        assertThat(recoveryPost(route, "sup").statusCode()).isEqualTo(200);
        assertThat(queries.get(id).deliveries().getFirst().status()).isEqualTo("PENDING");
        var other = queries.get(id).deliveries().get(1);
        var legacy = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/v1/deliveries/" + other.id() + "/retry"))
                .header(SERVICE_HEADER, gatewayToken("POST", "/api/v1/deliveries/" + other.id() + "/retry"))
                .header("X-Notification-DLQ-Key", RECOVERY_KEY).header("X-User-Roles", "sup")
                .POST(HttpRequest.BodyPublishers.noBody()).build();
        assertThat(HttpClient.newHttpClient().send(legacy, HttpResponse.BodyHandlers.ofString()).statusCode()).isEqualTo(200);
        assertThat(queries.get(id).deliveries().get(1).status()).isEqualTo("PENDING");
    }

    private HttpResponse<String> recoveryPost(String path, String roles) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header(SERVICE_HEADER, gatewayToken("POST", path))
                .header("X-Notification-Recovery-Key", RECOVERY_KEY).header("X-User-Roles", roles)
                .header("X-User-Name", "verified-supervisor").POST(HttpRequest.BodyPublishers.noBody()).build();
        return HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> send(String method, String path, String body) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header(SERVICE_HEADER, "/api/v1/notifications".equals(path)
                        ? serviceToken("test-sender", SEND_SCOPE) : gatewayToken(method, path, "tester"))
                .header("Content-Type", "application/json").header("X-Actor", "tester")
                .method(method, body == null ? HttpRequest.BodyPublishers.noBody()
                        : HttpRequest.BodyPublishers.ofString(body))
                .build();
        return HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString());
    }

    private List<String> subjects() {
        return mail.sent.stream().map(message -> {
            try { return message.getSubject(); }
            catch (MessagingException exception) { throw new IllegalStateException(exception); }
        }).toList();
    }

    /** Publishes with user_id set to the producer's own user, which the broker validates. */
    private static void publishAsProducer(byte[] body) {
        producer.send("notification", "notification.send.v1",
                MessageBuilder.withBody(body).setUserId(PRODUCER_USER).build());
    }

    private void awaitStored(String notificationId) {
        await().atMost(Duration.ofSeconds(15)).untilAsserted(() ->
                assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM notification WHERE notification_id=?",
                        Integer.class, notificationId)).isEqualTo(1));
    }

    private static NotificationCommand commandForTemplate(String id, String templateKey) {
        return new NotificationCommand(id, new TemplateRef(templateKey, null),
                new Recipients(List.of(new Recipient("client@example.com", null)), List.of()),
                Map.of(), new Correlation("pif-test", null, null, null, null, null, null));
    }

    private static String id() {
        return "pif-test:" + UUID.randomUUID();
    }

    private static List<String> addresses(MimeMessage message, Message.RecipientType type) throws MessagingException {
        Address[] recipients = message.getRecipients(type);
        return recipients == null ? List.of()
                : Arrays.stream(recipients).map(address -> ((InternetAddress) address).getAddress()).toList();
    }

    private static NotificationCommand command(String id, List<Recipient> to, List<String> groupKeys) {
        return command(id, new Recipients(to, groupKeys));
    }

    private static NotificationCommand command(String id, Recipients recipients) {
        return new NotificationCommand(id, new TemplateRef("pif.client-trade-notice", null),
                recipients,
                Map.of("instrument", "AAPL", "orderType", "buy", "quantity", 1000, "caseNumber", "PIF-202609-0000001"),
                new Correlation("pif-test", "42", "PIF-202609-0000001", "proc-1", "notifyClients", null, null));
    }

    @TestConfiguration
    static class TestBeans {
        @Bean
        @Primary
        RecordingMailSender recordingMailSender() {
            return new RecordingMailSender();
        }

        @Bean
        @Primary
        MutableClock mutableClock() {
            return new MutableClock();
        }
    }

    /**
     * Captures messages instead of talking to SMTP. It can fail like an unreachable server, or turn addresses away
     * the way an SMTP server with {@code mail.smtp.sendpartial} does: send to every accepted address, then report
     * the {@code refusing} ones (5xx, invalid) and the {@code deferring} ones (4xx, valid but unsent).
     */
    static class RecordingMailSender extends JavaMailSenderImpl {
        final List<MimeMessage> sent = new CopyOnWriteArrayList<>();
        final AtomicBoolean failing = new AtomicBoolean();
        final Set<String> refusing = ConcurrentHashMap.newKeySet();
        final Set<String> deferring = ConcurrentHashMap.newKeySet();

        @Override
        protected void doSend(MimeMessage[] mimeMessages, Object[] originalMessages) {
            if (failing.get()) throw new MailSendException("Connection refused");
            for (MimeMessage message : mimeMessages) {
                try {
                    message.saveChanges();
                    Address[] all = message.getAllRecipients();
                    Address[] refused = Arrays.stream(all).filter(a -> in(refusing, a)).toArray(Address[]::new);
                    Address[] deferred = Arrays.stream(all).filter(a -> in(deferring, a)).toArray(Address[]::new);
                    Address[] accepted = Arrays.stream(all)
                            .filter(a -> !in(refusing, a) && !in(deferring, a)).toArray(Address[]::new);
                    if (accepted.length > 0) sent.add(message);
                    if (refused.length > 0 || deferred.length > 0) {
                        throw new MailSendException(Map.of(message,
                                new SendFailedException("recipients turned away", null, accepted, deferred, refused)));
                    }
                } catch (MessagingException exception) {
                    throw new IllegalStateException(exception);
                }
            }
        }

        private static boolean in(Set<String> addresses, Address address) {
            return addresses.contains(((InternetAddress) address).getAddress());
        }
    }

    static class MutableClock extends Clock {
        private volatile Instant now = Instant.now();

        void set(Instant instant) { now = instant; }
        void advance(Duration duration) { now = now.plus(duration); }

        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
    }
}
