package com.uobkh.notification;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * SQL and JDBC live only in {@code *Repository} classes annotated {@code @Repository}. Services, controllers,
 * listeners and schedulers call repositories and keep the rules; repositories keep the queries and row mapping.
 */
class DataAccessBoundaryTest {
    private static final Path MAIN = Path.of("src/main/java");
    private static final Pattern JDBC = Pattern.compile("\\b(org\\.springframework\\.jdbc|java\\.sql|javax\\.sql)\\.");
    private static final Pattern SQL_LITERAL = Pattern.compile(
            "(\"|\"\"\"\\s*)(SELECT|INSERT INTO|UPDATE|DELETE FROM|WITH \\w+ AS)\\s");
    private static final Pattern REPOSITORY_ANNOTATION = Pattern.compile("^@Repository\\b", Pattern.MULTILINE);

    private static Map<Path, String> sources;

    @BeforeAll
    static void readSources() throws IOException {
        try (Stream<Path> files = Files.walk(MAIN)) {
            sources = files.filter(file -> file.toString().endsWith(".java"))
                    .collect(Collectors.toMap(Function.identity(), DataAccessBoundaryTest::read));
        }
        assertThat(sources).as("sources found under %s", MAIN.toAbsolutePath()).isNotEmpty();
    }

    @Test
    void onlyRepositoriesUseJdbc() {
        assertThat(offenders(JDBC)).as("classes outside a *Repository that use JDBC types").isEmpty();
    }

    @Test
    void onlyRepositoriesContainSql() {
        assertThat(offenders(SQL_LITERAL)).as("classes outside a *Repository that contain SQL").isEmpty();
    }

    @Test
    void repositoriesAreAnnotated() {
        List<Path> unannotated = sources.entrySet().stream()
                .filter(source -> isRepository(source.getKey()))
                .filter(source -> !REPOSITORY_ANNOTATION.matcher(source.getValue()).find())
                .map(Map.Entry::getKey)
                .sorted()
                .toList();
        assertThat(unannotated).as("*Repository classes without @Repository").isEmpty();
    }

    private static List<Path> offenders(Pattern pattern) {
        return sources.entrySet().stream()
                .filter(source -> !isRepository(source.getKey()))
                .filter(source -> pattern.matcher(source.getValue()).find())
                .map(Map.Entry::getKey)
                .sorted()
                .toList();
    }

    private static boolean isRepository(Path file) {
        return file.getFileName().toString().endsWith("Repository.java");
    }

    private static String read(Path file) {
        try {
            return Files.readString(file);
        } catch (IOException exception) {
            throw new IllegalStateException("Cannot read " + file, exception);
        }
    }
}
