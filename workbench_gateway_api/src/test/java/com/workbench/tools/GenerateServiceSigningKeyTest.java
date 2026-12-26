package com.workbench.tools;

import com.nimbusds.jose.jwk.ECKey;
import java.nio.file.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class GenerateServiceSigningKeyTest {
  @TempDir Path directory;
  @Test void createsPrivateSigningKeyWithoutOverwritingExistingFile()throws Exception {
    Path file=directory.resolve("signing.jwk");GenerateServiceSigningKey.main(new String[]{file.toString()});
    String original=Files.readString(file);assertTrue(ECKey.parse(original).isPrivate());
    assertThrows(FileAlreadyExistsException.class,()->GenerateServiceSigningKey.main(new String[]{file.toString()}));
    assertEquals(original,Files.readString(file));
  }
}
