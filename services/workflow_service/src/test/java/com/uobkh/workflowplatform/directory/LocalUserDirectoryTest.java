package com.uobkh.workflowplatform.directory;

import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import static org.assertj.core.api.Assertions.*;

class LocalUserDirectoryTest {
    @Test void searchesPagesAndRejectsUnavailableRecipients() throws Exception {
        var directory = new LocalUserDirectory("local", new ClassPathResource("directory/local-users.json"));
        assertThat(directory.search("", 0, 2).items()).extracting(DirectoryUser::id).containsExactly("local-alice", "local-bob");
        assertThat(directory.search("BOB", 0, 25).items()).extracting(DirectoryUser::email).containsExactly("bob@example.com");
        assertThat(directory.search("", Integer.MAX_VALUE, 100).items()).isEmpty();
        assertThat(directory.search("disabled", 0, 25).items()).isEmpty();
        assertThat(directory.requireAvailable("local-alice").email()).isEqualTo("alice@example.com");
        assertThatThrownBy(() -> directory.requireAvailable("local-disabled")).hasMessageContaining("unavailable");
        assertThatThrownBy(() -> directory.requireAvailable("local-missing")).hasMessageContaining("unavailable");
        assertThatThrownBy(() -> directory.requireAvailable("local-no-email")).hasMessageContaining("no email");
        assertThatThrownBy(() -> directory.search("", -1, 25)).hasMessageContaining("nonnegative");
        assertThatThrownBy(() -> directory.search("", 0, 101)).hasMessageContaining("size 1");
    }
    @Test void defaultsToDisabledAndDoesNotLoadFixtureFile() throws Exception {
        var directory = new LocalUserDirectory("disabled", new ClassPathResource("missing.json"));
        assertThatThrownBy(() -> directory.search("", 0, 25)).hasMessageContaining("not configured");
        assertThatThrownBy(() -> directory.requireAvailable("local-alice")).hasMessageContaining("not configured");
    }
}
