package com.uobkh.workflowplatform.serviceoperation;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.nimbusds.jose.*;
import com.nimbusds.jose.crypto.ECDSASigner;
import com.nimbusds.jose.jwk.Curve;
import com.nimbusds.jose.jwk.ECKey;
import com.nimbusds.jose.jwk.gen.ECKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.uobkh.workflowplatform.common.api.ApiException;
import java.nio.file.Path;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;
import static org.assertj.core.api.Assertions.*;

class UserProofVerifierTest {
    private static final Instant NOW = Instant.parse("2026-12-08T00:00:00Z");
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);
    private static final String OID = "AAAAAAAA-AAAA-4AAA-8AAA-AAAAAAAAAAAA";
    private static final String TID = "BBBBBBBB-BBBB-4BBB-8BBB-BBBBBBBBBBBB";
    private static final String TYPE = "workbench-user-proof+jwt";
    @TempDir Path directory;
    ECKey key;
    JdbcTemplate jdbc;
    TransactionTemplate transaction;
    UserProofVerifier verifier;

    @BeforeEach void setup() throws Exception {
        key = new ECKeyGenerator(Curve.P_256).generate();
        var trust = directory.resolve("trust.json");
        var json = new ObjectMapper();
        json.writeValue(trust.toFile(), Map.of("gateway", key.toPublicJWK().toJSONObject()));
        var ds = new DriverManagerDataSource("jdbc:h2:mem:" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1", "sa", "");
        jdbc = new JdbcTemplate(ds);
        jdbc.execute("CREATE SCHEMA application");
        jdbc.execute("CREATE TABLE application.used_user_proof(jti VARCHAR(64) PRIMARY KEY, expires_at TIMESTAMP WITH TIME ZONE)");
        transaction = new TransactionTemplate(new DataSourceTransactionManager(ds));
        verifier = new UserProofVerifier(trust.toString(), json, jdbc, CLOCK);
    }

    @Test void validProofReturnsCanonicalActor() throws Exception {
        var proof = verifier.verify(signed(header(), claims(NOW, NOW.plusSeconds(60)), key));
        assertThat(proof.actor()).isEqualTo("entra-" + TID.toLowerCase(Locale.ROOT) + "-" + OID.toLowerCase(Locale.ROOT));
        assertThat(proof.application()).isEqualTo("pif-tr");
    }

    @Test void missingOrNonBearerHeaderIsRequired() {
        for (String header : new String[] {null, "", "Token x", "Bearer " + "x".repeat(16000)}) {
            refused(header, "USER_PROOF_REQUIRED", 401);
        }
    }

    @Test void wrongTypOrAudienceIsRequired() throws Exception {
        refused(signed(header().type(new JOSEObjectType("workbench-feature+jwt")),
                claims(NOW, NOW.plusSeconds(60)), key), "USER_PROOF_REQUIRED", 401);
        refused(signed(header(), claims(NOW, NOW.plusSeconds(60)).audience("pif-service"), key),
                "USER_PROOF_REQUIRED", 401);
    }

    @Test void symmetricAndUnsignedProofsAreRefused() throws Exception {
        var claims = claims(NOW, NOW.plusSeconds(60)).build();
        var mac = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.HS256).keyID("gateway")
                .type(new JOSEObjectType(TYPE)).build(), claims);
        mac.sign(new com.nimbusds.jose.crypto.MACSigner(new byte[32]));
        refused("Bearer " + mac.serialize(), "USER_PROOF_REQUIRED", 401);
        refused("Bearer " + new com.nimbusds.jwt.PlainJWT(claims).serialize(), "USER_PROOF_REQUIRED", 401);
    }

    @Test void wrongKidIsRefused() throws Exception {
        refused(signed(header().keyID("other"), claims(NOW, NOW.plusSeconds(60)), key), "USER_PROOF_REQUIRED", 401);
    }

    @Test void wrongIssuerOrSubjectIsRefused() throws Exception {
        refused(signed(header(), claims(NOW, NOW.plusSeconds(60)).issuer("other"), key), "USER_PROOF_REQUIRED", 401);
        refused(signed(header(), claims(NOW, NOW.plusSeconds(60)).subject("other"), key), "USER_PROOF_REQUIRED", 401);
    }

    @Test void differingNotBeforeAndIssueTimesAreRefused() throws Exception {
        refused(signed(header(), claims(NOW, NOW.plusSeconds(60)).notBeforeTime(Date.from(NOW.minusSeconds(1))), key),
                "USER_PROOF_REQUIRED", 401);
    }

    @Test void privateTrustKeyIsRefused() throws Exception {
        new ObjectMapper().writeValue(directory.resolve("trust.json").toFile(), Map.of("gateway", key.toJSONObject()));
        refused(signed(header(), claims(NOW, NOW.plusSeconds(60)), key), "USER_PROOF_NOT_CONFIGURED", 503);
    }

    @Test void badSignatureIsRequired() throws Exception {
        refused(signed(header(), claims(NOW, NOW.plusSeconds(60)), new ECKeyGenerator(Curve.P_256).generate()),
                "USER_PROOF_REQUIRED", 401);
    }

    @Test void expiredProofIsExpired() throws Exception {
        refused(signed(header(), claims(NOW.minusSeconds(60), NOW.minusSeconds(1)), key), "USER_PROOF_EXPIRED", 401);
    }

    @Test void lifetimeOver60sIsRequired() throws Exception {
        refused(signed(header(), claims(NOW, NOW.plusSeconds(61)), key), "USER_PROOF_REQUIRED", 401);
    }

    @Test void futureIssuedBeyondSkewIsRequired() throws Exception {
        refused(signed(header(), claims(NOW.plusSeconds(6), NOW.plusSeconds(60)), key), "USER_PROOF_REQUIRED", 401);
    }

    @Test void extraHeaderParamIsRequired() throws Exception {
        refused(signed(header().jwkURL(java.net.URI.create("https://invalid.example")), claims(NOW, NOW.plusSeconds(60)), key),
                "USER_PROOF_REQUIRED", 401);
    }

    @Test void consumeTwiceIsReplayed() throws Exception {
        var proof = verifier.verify(signed(header(), claims(NOW, NOW.plusSeconds(60)), key));
        transaction.executeWithoutResult(status -> verifier.consume(proof));
        assertThatThrownBy(() -> transaction.executeWithoutResult(status -> verifier.consume(proof)))
                .isInstanceOfSatisfying(ApiException.class, ex -> assertThat(ex.getCode()).isEqualTo("USER_PROOF_REPLAYED"));
    }

    @Test void consumeDeletesExpiredRows() throws Exception {
        jdbc.update("INSERT INTO application.used_user_proof VALUES (?,?)", "expired",
                OffsetDateTime.ofInstant(NOW.minusSeconds(301), ZoneOffset.UTC));
        var proof = verifier.verify(signed(header(), claims(NOW, NOW.plusSeconds(60)), key));
        transaction.executeWithoutResult(status -> verifier.consume(proof));
        assertThat(jdbc.queryForList("SELECT jti FROM application.used_user_proof", String.class)).containsExactly(proof.jti());
    }

    @Test void unconfiguredTrustFileFailsClosed() throws Exception {
        verifier = new UserProofVerifier("", new ObjectMapper(), jdbc, CLOCK);
        refused(signed(header(), claims(NOW, NOW.plusSeconds(60)), key), "USER_PROOF_NOT_CONFIGURED", 503);
    }

    private void refused(String value, String code, int status) {
        assertThatThrownBy(() -> verifier.verify(value)).isInstanceOfSatisfying(ApiException.class, ex -> {
            assertThat(ex.getCode()).isEqualTo(code);
            assertThat(ex.getStatus().value()).isEqualTo(status);
        });
    }

    private static JWSHeader.Builder header() {
        return new JWSHeader.Builder(JWSAlgorithm.ES256).keyID("gateway").type(new JOSEObjectType(TYPE));
    }

    private static JWTClaimsSet.Builder claims(Instant iat, Instant exp) {
        return new JWTClaimsSet.Builder().issuer("workbench-feature:gateway").subject("gateway")
                .audience("workflow-service").jwtID(UUID.randomUUID().toString())
                .issueTime(Date.from(iat)).notBeforeTime(Date.from(iat)).expirationTime(Date.from(exp))
                .claim("actor", Map.of("oid", OID, "tid", TID, "application", "pif-tr"))
                .claim("action", Map.of("method", "POST", "target", "/command"));
    }

    private static String signed(JWSHeader.Builder header, JWTClaimsSet.Builder claims, ECKey signingKey) throws Exception {
        var token = new SignedJWT(header.build(), claims.build());
        token.sign(new ECDSASigner(signingKey));
        return "Bearer " + token.serialize();
    }
}
