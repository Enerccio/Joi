package com.github.enerccio.joi.protocol.kotlin;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The Kotlin protocol module of the Android app is written from the schemas, and its generated files are in Git (a Gradle build does
 * not run Maven): a schema changed without a new generation fails here, with the command to run.
 */
class KotlinGeneratorTest {

    /** The module's folder is the working folder of the tests. */
    private static final Path PACKAGE = Path.of("..", "joi-android", "protocol");

    @Test
    void theGeneratedSwiftIsCurrent() throws IOException {
        Assumptions.assumeTrue(Files.isDirectory(PACKAGE.getParent()), "no joi-android folder (a build of the server alone)");
        Map<String, String> files = KotlinGenerator.generate();
        List<String> wrong = new ArrayList<>();
        for (Map.Entry<String, String> file : files.entrySet()) {
            Path path = PACKAGE.resolve(file.getKey());
            if (!Files.isRegularFile(path) || !Files.readString(path, StandardCharsets.UTF_8).equals(file.getValue())) {
                wrong.add(file.getKey());
            }
        }
        for (String directory : List.of(KotlinGenerator.SOURCES, KotlinGenerator.TESTS)) {
            Path path = PACKAGE.resolve(directory);
            if (Files.isDirectory(path)) {
                try (Stream<Path> existing = Files.list(path)) {
                    existing.map(f -> PACKAGE.relativize(f).toString()).filter(f -> !files.containsKey(f)).forEach(f -> wrong.add(f + " (not generated any more)"));
                }
            }
        }
        assertThat(wrong).as("The Kotlin protocol is not what the schemas make. Run: mvn -o -Pkotlin process-test-classes -pl joi-protocol").isEmpty();
    }

    @Test
    void namesAreKotlinNames() {
        assertThat(KotlinGenerator.propertyName("nodeId")).isEqualTo("nodeId");
        assertThat(KotlinGenerator.propertyName("expires_in")).isEqualTo("expiresIn");
        assertThat(KotlinGenerator.constantName("tool_call")).isEqualTo("TOOL_CALL");
        assertThat(KotlinGenerator.constantName("audio-out")).isEqualTo("AUDIO_OUT");
        assertThat(KotlinGenerator.constantName("ALLOW")).isEqualTo("ALLOW");
        assertThat(KotlinGenerator.className("tool_call")).isEqualTo("ToolCall");
        assertThat(KotlinGenerator.identifier("object")).isEqualTo("`object`");
        assertThat(KotlinGenerator.identifier("protocol")).isEqualTo("protocol");
    }

    @Test
    void everySchemaIsGenerated() {
        Map<String, String> files = KotlinGenerator.generate();
        assertThat(files).containsKeys(KotlinGenerator.SOURCES + "Hello.kt", KotlinGenerator.SOURCES + "ToolTier.kt",
                KotlinGenerator.SOURCES + "Frames.kt", KotlinGenerator.TESTS + "FixtureTests.kt");
        assertThat(files.get(KotlinGenerator.SOURCES + "Hello.kt")).contains("val protocol: String");
        assertThat(files.get(KotlinGenerator.SOURCES + "ToolTier.kt")).contains("public value class ToolTier(public val value: String)");
    }
}
