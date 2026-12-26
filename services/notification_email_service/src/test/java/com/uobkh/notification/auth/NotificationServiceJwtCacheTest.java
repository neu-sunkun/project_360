package com.uobkh.notification.auth;

import com.fasterxml.jackson.databind.ObjectMapper;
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
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Date;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class NotificationServiceJwtCacheTest {
    private final Instant start = Instant.now();
    private final AtomicReference<Instant> now = new AtomicReference<>(start);
    private final AtomicInteger fetches = new AtomicInteger();
    private final CountDownLatch fetchStarted = new CountDownLatch(1);
    private final CountDownLatch releaseFetch = new CountDownLatch(1);
    private final CountDownLatch failedFetch = new CountDownLatch(1);
    private volatile boolean blockFetch;
    private volatile boolean unavailable;
    private ECKey signing;
    private HttpServer server;
    private NotificationServiceJwt verifier;

    @BeforeEach
    void startJwksServer() throws Exception {
        signing = new ECKeyGenerator(Curve.P_256).keyID("cache-test").generate();
        byte[] jwks = new JWKSet(signing.toPublicJWK()).toString().getBytes(StandardCharsets.UTF_8);
        var clock = mock(Clock.class);
        when(clock.instant()).thenAnswer(invocation -> now.get());
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/service-auth/jwks.json", exchange -> {
            try (exchange) {
                fetches.incrementAndGet();
                if (blockFetch) {
                    fetchStarted.countDown();
                    if (!releaseFetch.await(4, TimeUnit.SECONDS)) return;
                }
                if (!unavailable) {
                    exchange.sendResponseHeaders(200, jwks.length);
                    exchange.getResponseBody().write(jwks);
                } else {
                    exchange.sendResponseHeaders(503, -1);
                    failedFetch.countDown();
                }
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
        });
        server.start();
        var origin = "http://127.0.0.1:" + server.getAddress().getPort();
        var env = new MockEnvironment()
                .withProperty("notification.service-auth.mode", "jwt")
                .withProperty("notification.service-auth.issuer", "cache-test")
                .withProperty("notification.service-auth.transport", "insecure-http-test")
                .withProperty("notification.service-auth.jwks-url", origin + "/api/service-auth/jwks.json")
                .withProperty("SERVICE_AUTH_HTTP_TEST_NAMESPACE", "dev")
                .withProperty("SERVICE_AUTH_HTTP_TEST_ALLOWED_ORIGINS", origin);
        verifier = new NotificationServiceJwt(env, clock);
    }

    @AfterEach
    void stopJwksServer() {
        server.stop(0);
    }

    @Test
    void failedScheduledRefreshRetainsKeysOnlyForTenMinutesFromTheirLastSuccess() throws Exception {
        assertThat(verifier.verify(token(signing.getKeyID()))).isNotNull();
        unavailable = true;
        now.set(start.plusSeconds(60));
        assertThat(verifier.verify(token(signing.getKeyID()))).isNotNull();
        assertThat(failedFetch.await(3, TimeUnit.SECONDS)).isTrue();
        now.set(start.plusSeconds(599));
        assertThat(verifier.verify(token(signing.getKeyID()))).isNotNull();
        now.set(start.plusSeconds(600));
        assertThat(verifier.verify(token(signing.getKeyID()))).isNull();
    }

    @Test
    void refreshesAnExpiredKnownKeyOnTheSameCall() throws Exception {
        assertThat(verifier.verify(token(signing.getKeyID()))).isNotNull();
        now.set(start.plusSeconds(601));
        assertThat(verifier.verify(token(signing.getKeyID()))).isNotNull();
        assertThat(fetches.get()).isEqualTo(2);
    }

    @Test
    void concurrentFirstCallsUseTheSameFetchResult() throws Exception {
        blockFetch = true;
        String jwt = token(signing.getKeyID());
        try (var callers = Executors.newFixedThreadPool(8)) {
            var first = callers.submit(() -> verifier.verify(jwt));
            var others = new ArrayList<Future<NotificationServiceJwt.Caller>>();
            try {
                assertThat(fetchStarted.await(3, TimeUnit.SECONDS)).isTrue();
                var calling = new CountDownLatch(7);
                for (int i = 0; i < 7; i++) {
                    others.add(callers.submit(() -> {
                        calling.countDown();
                        return verifier.verify(jwt);
                    }));
                }
                assertThat(calling.await(2, TimeUnit.SECONDS)).isTrue();
                assertThrows(TimeoutException.class, () -> others.getFirst().get(250, TimeUnit.MILLISECONDS));
            } finally {
                releaseFetch.countDown();
            }
            assertThat(first.get(3, TimeUnit.SECONDS)).isNotNull();
            for (var caller : others) assertThat(caller.get(3, TimeUnit.SECONDS)).isNotNull();
            assertThat(fetches.get()).isEqualTo(1);
        }
    }

    @Test
    void randomKeyIdsShareTheFiveSecondBackoff() throws Exception {
        for (int i = 0; i < 20; i++) assertThat(verifier.verify(token("unknown-" + i))).isNull();
        assertThat(fetches.get()).isEqualTo(1);
        now.set(start.plusSeconds(5));
        for (int i = 0; i < 20; i++) assertThat(verifier.verify(token("another-unknown-" + i))).isNull();
        assertThat(fetches.get()).isEqualTo(2);
    }

    private String token(String kid) throws Exception {
        return signed(kid, claims("workflow-service", "notification.templates.read").build());
    }

    @ParameterizedTest
    @CsvSource({
            "test-actor, Bearer synthetic-bound-user, 200",
            "other-actor, Bearer synthetic-bound-user, 403",
            "test-actor, Bearer synthetic-different-user, 403",
            "test-actor, , 403"
    })
    void checksActorAndAuthorizationBinding(String actor, String authorization, int status) throws Exception {
        String path = "/api/v1/templates";
        var claims = claims("workbench-api", "notification.gateway")
                .claim("method", "GET").claim("path", path).claim("query", "")
                .claim("actor", "test-actor")
                .claim("user_token_hash", "5db2190c5bb6067b1daaa2d6f1031918cc9ab769ccd5c8b495a8214a1d6d072e")
                .build();
        var request = new MockHttpServletRequest("GET", path);
        request.addHeader("X-Service-Authorization", signed(signing.getKeyID(), claims));
        request.addHeader("X-Actor", actor);
        if (authorization != null) request.addHeader("Authorization", authorization);
        var chain = new MockFilterChain();
        var response = new MockHttpServletResponse();
        var json = new ObjectMapper().findAndRegisterModules();
        new NotificationServiceAuthFilter(verifier, json).doFilter(request, response, chain);
        assertThat(response.getStatus()).isEqualTo(status);
        if (status == 200) {
            assertThat(chain.getRequest()).isSameAs(request);
        } else {
            assertThat(chain.getRequest()).isNull();
            assertThat(json.readTree(response.getContentAsByteArray()).path("code").asText())
                    .isEqualTo("NOTIFICATION_SERVICE_SCOPE_FORBIDDEN");
        }
    }

    private JWTClaimsSet.Builder claims(String subject, String scope) {
        var now = this.now.get();
        return new JWTClaimsSet.Builder().issuer("cache-test").audience("notification")
                .subject(subject).jwtID("cache-test").issueTime(Date.from(now))
                .notBeforeTime(Date.from(now)).expirationTime(Date.from(now.plusSeconds(60)))
                .claim("scope", scope);
    }

    private String signed(String kid, JWTClaimsSet claims) throws Exception {
        var header = new JWSHeader.Builder(JWSAlgorithm.ES256)
                .type(new JOSEObjectType("workbench-service+jwt")).keyID(kid).build();
        var jwt = new SignedJWT(header, claims);
        jwt.sign(new ECDSASigner(signing));
        return "Bearer " + jwt.serialize();
    }
}
