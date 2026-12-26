package com.uobkh.workflowplatform.groupvoting;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.FileTime;
import java.util.Collections;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

@ExtendWith(OutputCaptureExtension.class)
class TrustedCaseCreatorsTest {
    private static final String PIF = "service:pif-service";
    private static final String PIF_ENTRY = "\"" + PIF + "\"";
    private static final String PIF_LIST = "[" + PIF_ENTRY + "]";

    @TempDir Path directory;

    @Test void blankConfigurationIsEmptyAndSilent(CapturedOutput output) {
        assertThat(new TrustedCaseCreators("").contains(PIF)).isFalse();
        assertThat(output).doesNotContain("Trusted case creator file");
    }

    @Test void unresolvablePathFailsConstruction() {
        assertThatIllegalArgumentException().isThrownBy(() -> new TrustedCaseCreators("file:relative.json"))
                .withMessage("Invalid trusted-case-creators.file path");
    }

    @Test void oversizedFileClearsTrustAndLogsOncePerFailure(CapturedOutput output) throws IOException {
        String atLimit = PIF_LIST + " ".repeat(16 * 1024 - PIF_LIST.length());
        Path file = Files.writeString(directory.resolve("creators.json"), atLimit + " ");
        var creators = new TrustedCaseCreators(file.toString());
        assertThat(creators.contains(PIF)).isFalse();
        assertThat(output.getAll().split("file exceeds 16 KB", -1)).hasSize(2);

        Files.writeString(file, atLimit);
        assertThat(creators.contains(PIF)).isTrue();
        Files.writeString(file, atLimit + " ");
        assertThat(creators.contains(PIF)).isFalse();
        assertThat(creators.contains(PIF)).isFalse();
        assertThat(output.getAll().split("file exceeds 16 KB", -1)).hasSize(3);
    }

    @Test void missingFileClearsTrustAndLogsOncePerFailure(CapturedOutput output) throws IOException {
        Path file = directory.resolve("creators.json");
        var creators = new TrustedCaseCreators(file.toString());
        assertThat(creators.contains(PIF)).isFalse();
        assertThat(output.getAll().split("file is missing", -1)).hasSize(2);

        Files.writeString(file, PIF_LIST);
        assertThat(creators.contains(PIF)).isTrue();
        Files.delete(file);
        assertThat(creators.contains(PIF)).isFalse();
        assertThat(creators.contains(PIF)).isFalse();
        assertThat(output.getAll().split("file is missing", -1)).hasSize(3);
    }

    @Test void replacementIsReadEvenWhenSizeAndModificationTimeMatch() throws IOException {
        Path file = Files.writeString(directory.resolve("creators.json"), PIF_LIST);
        var creators = new TrustedCaseCreators(file.toString());
        assertThat(creators.contains(PIF)).isTrue();
        FileTime prior = Files.getLastModifiedTime(file);
        long size = Files.size(file);
        Path replacement = Files.writeString(directory.resolve("replacement.json"), PIF_LIST.replace("service:pif", "service:PIF"));
        Files.setLastModifiedTime(replacement, prior);
        Files.move(replacement, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        assertThat(Files.size(file)).isEqualTo(size);
        assertThat(Files.getLastModifiedTime(file)).isEqualTo(prior);
        assertThat(creators.contains(PIF)).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {"null", "98765432123456", "{}", "\"local-alice\"", "\"service:UPPER\"", "\"service:-leading\""})
    void anyInvalidEntryClearsTheListAndLogsOnlyItsPosition(String invalid, CapturedOutput output) throws IOException {
        Path file = Files.writeString(directory.resolve("creators.json"), "[" + PIF_ENTRY + "," + invalid + "]");
        var creators = new TrustedCaseCreators(file.toString());
        assertThat(creators.contains(PIF)).isFalse();
        assertThat(creators.contains(PIF)).isFalse();
        assertThat(output.getAll().split("invalid service id at entry 2", -1)).hasSize(2);
        assertThat(output).doesNotContain(PIF, invalid);
    }

    @Test void repeatedErrorReasonIsSuppressedAcrossEdits(CapturedOutput output) throws IOException {
        Path file = Files.writeString(directory.resolve("creators.json"), "[");
        var creators = new TrustedCaseCreators(file.toString());
        assertThat(creators.contains(PIF)).isFalse();
        Files.writeString(file, "[  ");
        assertThat(creators.contains(PIF)).isFalse();
        assertThat(output.getAll().split("invalid JSON", -1)).hasSize(2);

        Files.writeString(file, "{}");
        assertThat(creators.contains(PIF)).isFalse();
        assertThat(output.getAll().split("expected a JSON array", -1)).hasSize(2);
    }

    @Test void moreThanFiftyEntriesOrTrailingContentRejectTheWholeFile() throws IOException {
        String fifty = String.join(",", Collections.nCopies(50, PIF_ENTRY));
        Path file = Files.writeString(directory.resolve("creators.json"), "[" + fifty + "]");
        var creators = new TrustedCaseCreators(file.toString());
        assertThat(creators.contains(PIF)).isTrue();
        Files.writeString(file, "[" + fifty + "," + PIF_ENTRY + "]");
        assertThat(creators.contains(PIF)).isFalse();
        Files.writeString(file, PIF_LIST + " []");
        assertThat(creators.contains(PIF)).isFalse();
    }
}
