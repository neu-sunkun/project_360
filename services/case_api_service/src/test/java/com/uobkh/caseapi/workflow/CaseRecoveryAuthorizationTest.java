package com.uobkh.caseapi.workflow;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Path;
import java.nio.file.Files;
import static org.assertj.core.api.Assertions.*;

class CaseRecoveryAuthorizationTest {
    @TempDir Path directory;
    @Test void requiresServerCredentialAndSupervisorRoleAndUsesSeparateCaseKey() throws Exception {
        Path gateway = directory.resolve("gateway.key"), caseKey = directory.resolve("case.key");
        String expected = "test-only-gateway-key-0123456789012345", internal = "test-only-case-api-key-0123456789012345";
        Files.writeString(gateway, expected); Files.writeString(caseKey, internal);
        var authorization = new CaseRecoveryAuthorization(gateway.toString(), caseKey.toString());
        assertThatThrownBy(() -> authorization.requireOperator(null, "sup")).hasMessageContaining("authenticated supervisor");
        assertThatThrownBy(() -> authorization.requireOperator(internal, "sup")).hasMessageContaining("authenticated supervisor");
        assertThatThrownBy(() -> authorization.requireOperator(expected, "tr")).hasMessageContaining("authenticated supervisor");
        authorization.requireOperator(expected, "tr, SUP");
        assertThat(authorization.caseCredential()).isEqualTo(internal);
    }
    @Test void missingCredentialFilesDisableRecovery() {
        var authorization = new CaseRecoveryAuthorization(directory.resolve("missing").toString(), "");
        assertThatThrownBy(() -> authorization.requireOperator("spoofed", "sup")).hasMessageContaining("not configured");
        assertThatThrownBy(authorization::caseCredential).hasMessageContaining("not configured");
    }
}
