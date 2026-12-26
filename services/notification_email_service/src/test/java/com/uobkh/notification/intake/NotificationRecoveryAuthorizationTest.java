package com.uobkh.notification.intake;

import com.uobkh.notification.common.ApiException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Files;
import java.nio.file.Path;
import static org.assertj.core.api.Assertions.*;

class NotificationRecoveryAuthorizationTest {
    @TempDir Path folder;
    @Test void requiresBothInternalCredentialAndSupervisorAndFailsClosed() throws Exception {
        Path key = folder.resolve("key");
        var authorization = new NotificationRecoveryAuthorization(key.toString());
        String value = "test-only-key-012345678901234567890123456789";
        assertThatThrownBy(() -> authorization.require(value,"sup")).isInstanceOf(ApiException.class);
        Files.writeString(key,value);
        assertThatCode(() -> authorization.require(value,"tr,SUP")).doesNotThrowAnyException();
        assertThatThrownBy(() -> authorization.require(value,"tr")).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> authorization.require("spoofed","sup")).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> authorization.require(null,"sup")).isInstanceOf(ApiException.class);
    }
}
