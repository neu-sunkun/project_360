package com.uobkh.notification.auth;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.crypto.ECDSAVerifier;
import com.nimbusds.jose.jwk.Curve;
import com.nimbusds.jose.jwk.ECKey;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jwt.SignedJWT;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpMethod;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.regex.Pattern;

@Component
final class NotificationServiceJwt {
    private static final Logger LOG = LoggerFactory.getLogger(NotificationServiceJwt.class);
    private static final String JWKS_PATH = "/api/service-auth/jwks.json";
    private static final String TYPE = "workbench-service+jwt";
    private static final Pattern BEARER = Pattern.compile("Bearer [A-Za-z0-9_-]+\\.[A-Za-z0-9_-]+\\.[A-Za-z0-9_-]+");
    private static final int MAX_JWKS_BYTES = 32768;
    private static final int MAX_TOKEN_LIFETIME_SECONDS = 60;
    private static final int CLOCK_SKEW_SECONDS = 5;
    private final Clock clock;
    private final String issuer;
    private final URI jwks;
    private final JdkClientHttpRequestFactory requests;
    private volatile KeySet keys = new KeySet(Map.of(), Instant.EPOCH, Instant.EPOCH);
    private CompletableFuture<Void> inFlight;
    private Instant nextAttempt = Instant.EPOCH;

    @Autowired
    NotificationServiceJwt(Environment env) {
        this(env, Clock.systemUTC());
    }

    NotificationServiceJwt(Environment env, Clock clock) {
        this.clock = clock;
        String mode = env.getProperty("notification.service-auth.mode", "off").trim();
        switch (mode) {
            case "off" -> {
                LOG.warn("Notification API service authentication is disabled");
                issuer = "";
                jwks = null;
                requests = null;
            }
            case "jwt" -> {
                issuer = env.getProperty("notification.service-auth.issuer", "").trim();
                if (!issuer.matches("[!-~]{1,200}")) {
                    throw new IllegalStateException("A valid notification.service-auth.issuer is required in JWT mode");
                }
                jwks = jwksUri(env);
                requests = new JdkClientHttpRequestFactory(HttpClient.newBuilder()
                        .connectTimeout(Duration.ofSeconds(3)).followRedirects(HttpClient.Redirect.NEVER).build());
                requests.setReadTimeout(Duration.ofSeconds(5));
            }
            default -> throw new IllegalStateException("notification.service-auth.mode must be off or jwt");
        }
    }

    boolean enabled() {
        return jwks != null;
    }

    record Caller(String subject, List<String> scopes, Object method, Object path, Object query,
                  Object actor, Object userTokenHash) { }

    private record KeySet(Map<String, ECKey> byId, Instant refreshAt, Instant expires) {
        ECKey usableKey(String kid, Instant now) {
            return now.isBefore(expires) ? byId.get(kid) : null;
        }
    }

    Caller verify(String authorization) {
        if (authorization == null || authorization.length() > 16384 || !BEARER.matcher(authorization).matches()) {
            return null;
        }
        try {
            var jwt = SignedJWT.parse(authorization.substring(7));
            var header = jwt.getHeader();
            String kid = header.getKeyID();
            if (!JWSAlgorithm.ES256.equals(header.getAlgorithm()) || header.getType() == null
                    || !TYPE.equals(header.getType().toString())
                    || kid == null || kid.isBlank() || header.getJWKURL() != null || header.getJWK() != null
                    || header.getX509CertURL() != null || header.getCriticalParams() != null) {
                return null;
            }
            ECKey key = key(kid);
            if (key == null || !jwt.verify(new ECDSAVerifier(key))) return null;

            var claims = jwt.getJWTClaimsSet();
            var now = clock.instant();
            var issued = claims.getIssueTime();
            var notBefore = claims.getNotBeforeTime();
            var expires = claims.getExpirationTime();
            String subject = claims.getSubject();
            if (!issuer.equals(claims.getIssuer()) || !List.of("notification").equals(claims.getAudience())
                    || subject == null || !subject.matches("[a-z][a-z0-9-]{0,62}")
                    || claims.getJWTID() == null || claims.getJWTID().isBlank()
                    || issued == null || notBefore == null || expires == null
                    || !expires.after(issued) || expires.toInstant().isAfter(issued.toInstant().plusSeconds(MAX_TOKEN_LIFETIME_SECONDS))
                    || !expires.toInstant().isAfter(now) || !notBefore.before(expires)
                    || issued.toInstant().isAfter(now.plusSeconds(CLOCK_SKEW_SECONDS))
                    || notBefore.toInstant().isAfter(now.plusSeconds(CLOCK_SKEW_SECONDS))) {
                return null;
            }
            String scope = claims.getStringClaim("scope");
            return new Caller(subject, scope == null ? List.of() : List.of(scope.split(" ")),
                    claims.getClaim("method"), claims.getClaim("path"), claims.getClaim("query"),
                    claims.getClaim("actor"), claims.getClaim("user_token_hash"));
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return null;
        } catch (Exception invalid) {
            return null;
        }
    }

    private ECKey key(String kid) throws InterruptedException, ExecutionException {
        var now = clock.instant();
        var snapshot = keys;
        ECKey cached = snapshot.usableKey(kid, now);
        if (cached != null && now.isBefore(snapshot.refreshAt())) return cached;
        CompletableFuture<Void> fetch;
        boolean initiate;
        synchronized (this) {
            now = clock.instant();
            snapshot = keys;
            cached = snapshot.usableKey(kid, now);
            if (cached != null && now.isBefore(snapshot.refreshAt())) return cached;
            initiate = inFlight == null;
            if (initiate) {
                if (now.isBefore(nextAttempt)) return cached;
                inFlight = new CompletableFuture<>();
            }
            fetch = inFlight;
        }
        if (cached != null) {
            if (initiate) Thread.startVirtualThread(() -> refresh(fetch));
            return cached;
        }
        if (initiate) refresh(fetch);
        fetch.get();
        return keys.usableKey(kid, clock.instant());
    }

    private void refresh(CompletableFuture<Void> fetch) {
        try {
            var updated = fetchKeys();
            if (!updated.isEmpty()) {
                Instant fetchedAt = clock.instant();
                keys = new KeySet(updated, fetchedAt.plusSeconds(60), fetchedAt.plusSeconds(600));
            }
        } catch (Exception unavailable) {
            // The last successful refresh sets the hard expiry, including during outages.
        } finally {
            synchronized (this) {
                nextAttempt = clock.instant().plusSeconds(5);
                inFlight = null;
            }
            fetch.complete(null);
        }
    }

    private Map<String, ECKey> fetchKeys() throws Exception {
        byte[] bytes;
        try (var response = requests.createRequest(jwks, HttpMethod.GET).execute();
                var body = response.getBody()) {
            if (response.getStatusCode().value() != 200) return Map.of();
            bytes = body.readNBytes(MAX_JWKS_BYTES + 1);
        }
        if (bytes.length > MAX_JWKS_BYTES) return Map.of();

        var published = JWKSet.parse(new String(bytes, StandardCharsets.UTF_8)).getKeys();
        if (published.isEmpty() || published.size() > 4) return Map.of();
        var updated = new HashMap<String, ECKey>();
        for (var candidate : published) {
            if (!(candidate instanceof ECKey ec) || ec.isPrivate() || !Curve.P_256.equals(ec.getCurve())
                    || ec.getKeyID() == null || ec.getKeyID().isBlank()
                    || updated.putIfAbsent(ec.getKeyID(), ec) != null) {
                return Map.of();
            }
        }
        return Map.copyOf(updated);
    }

    private static URI jwksUri(Environment env) {
        String transport = env.getProperty("notification.service-auth.transport", "").trim();
        if (!List.of("tls", "insecure-http-test").contains(transport)) {
            throw new IllegalStateException("notification.service-auth.transport must be tls or insecure-http-test in JWT mode");
        }
        try {
            URI url = URI.create(env.getProperty("notification.service-auth.jwks-url", "").trim());
            if (validOrigin(url) && JWKS_PATH.equals(url.getRawPath())
                    && ("https".equals(url.getScheme()) || ("insecure-http-test".equals(transport)
                    && allowedDevelopmentOrigin(env, url)))) {
                return url;
            }
        } catch (IllegalArgumentException invalid) {
            // Configuration values are omitted from startup errors.
        }
        throw new IllegalStateException("notification.service-auth.jwks-url must be a Gateway JWKS URL on an allowed origin");
    }

    private static boolean allowedDevelopmentOrigin(Environment env, URI url) {
        if (!"http".equals(url.getScheme()) || url.getPort() < 1
                || !"dev".equals(env.getProperty("SERVICE_AUTH_HTTP_TEST_NAMESPACE", ""))) return false;
        var allowed = new HashSet<String>();
        for (String entry : env.getProperty("SERVICE_AUTH_HTTP_TEST_ALLOWED_ORIGINS", "").split(",", -1)) {
            URI origin = URI.create(entry.trim());
            if (!validOrigin(origin) || !"http".equals(origin.getScheme())
                    || origin.getPort() < 1 || !origin.getRawPath().isEmpty()) return false;
            allowed.add(originKey(origin));
        }
        return allowed.size() <= 10 && allowed.contains(originKey(url));
    }

    private static boolean validOrigin(URI uri) {
        return uri.getHost() != null && uri.getUserInfo() == null && uri.getRawQuery() == null
                && uri.getRawFragment() == null && uri.getPort() != 0 && uri.getPort() <= 65535;
    }

    private static String originKey(URI uri) {
        return uri.getHost().toLowerCase(Locale.ROOT) + ":" + uri.getPort();
    }
}
