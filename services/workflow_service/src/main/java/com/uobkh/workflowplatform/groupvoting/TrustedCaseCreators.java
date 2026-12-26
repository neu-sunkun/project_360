package com.uobkh.workflowplatform.groupvoting;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.JsonToken;
import java.io.IOException;
import java.net.URI;
import java.nio.file.FileSystemNotFoundException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.HashSet;
import java.util.Set;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class TrustedCaseCreators {
    private static final int MAX_FILE_BYTES = 16 * 1024;
    private static final Logger log = LoggerFactory.getLogger(TrustedCaseCreators.class);
    private static final Pattern SERVICE_ID = Pattern.compile("service:[a-z0-9][a-z0-9-]{0,79}");
    private static final JsonFactory JSON = new JsonFactory();

    private final Path path;
    private String previousFailure;

    public TrustedCaseCreators(@Value("${trusted-case-creators.file:}") String file) {
        path = resolve(file);
        readCurrent();
    }

    synchronized boolean contains(String creator) {
        return creator != null && readCurrent().contains(creator);
    }

    private static Path resolve(String file) {
        if (file.isBlank()) return null;
        try {
            return file.startsWith("file:") ? Path.of(URI.create(file)) : Path.of(file);
        } catch (IllegalArgumentException | FileSystemNotFoundException | SecurityException failure) {
            throw new IllegalArgumentException("Invalid trusted-case-creators.file path");
        }
    }

    private Set<String> readCurrent() {
        if (path == null) return Set.of();
        try {
            if (!Files.readAttributes(path, BasicFileAttributes.class).isRegularFile())
                throw new InvalidList("not a regular file");
            Set<String> loaded = read();
            previousFailure = null;
            return loaded;
        } catch (NoSuchFileException failure) {
            logFailure("file is missing");
        } catch (InvalidList failure) {
            logFailure(failure.getMessage());
        } catch (JsonProcessingException failure) {
            logFailure("invalid JSON");
        } catch (IOException | SecurityException failure) {
            logFailure("file could not be read");
        }
        return Set.of();
    }

    private void logFailure(String reason) {
        if (reason.equals(previousFailure)) return;
        log.error("Trusted case creator file {}: {}", path, reason);
        previousFailure = reason;
    }

    private Set<String> read() throws IOException, InvalidList {
        if (Files.size(path) > MAX_FILE_BYTES) throw new InvalidList("file exceeds 16 KB");
        byte[] content;
        try (var input = Files.newInputStream(path)) {
            // Bound the actual read if an edit or replacement races the size check.
            content = input.readNBytes(MAX_FILE_BYTES + 1);
        }
        if (content.length > MAX_FILE_BYTES) throw new InvalidList("file exceeds 16 KB");
        try (var parser = JSON.createParser(content)) {
            if (parser.nextToken() != JsonToken.START_ARRAY) throw new InvalidList("expected a JSON array");
            Set<String> loaded = new HashSet<>();
            for (int position = 1; parser.nextToken() != JsonToken.END_ARRAY; position++) {
                if (position > 50) throw new InvalidList("at most 50 entries are supported");
                if (parser.currentToken() != JsonToken.VALUE_STRING || !SERVICE_ID.matcher(parser.getText()).matches())
                    throw new InvalidList("invalid service id at entry " + position);
                loaded.add(parser.getText());
            }
            if (parser.nextToken() != null) throw new InvalidList("unexpected content after the JSON array");
            return loaded;
        }
    }

    private static class InvalidList extends Exception {
        InvalidList(String reason) { super(reason); }
    }
}
