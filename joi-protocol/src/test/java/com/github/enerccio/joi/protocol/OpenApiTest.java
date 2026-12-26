package com.github.enerccio.joi.protocol;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.dataformat.yaml.YAMLMapper;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URL;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Joi's protocol is the core's and what the assistant adds: {@code openapi.yaml} has every call of {@code openapi-core.yaml} by
 * {@code $ref}, all that the descriptions refer to is there, and the two JARs, which share the folder {@code joi-protocol/} of the class path, have no
 * file in common (the first one on the class path would hide the other).
 */
class OpenApiTest {

    private static final String JOI = "/joi-protocol/openapi.yaml";
    private static final String CORE = "/joi-protocol/openapi-core.yaml";

    private final Map<String, JsonNode> documents = new HashMap<>();

    @Test
    void joisApiHasEveryCallOfTheCore() {
        JsonNode paths = document(JOI).path("paths");
        Set<String> core = names(document(CORE).path("paths"));
        assertThat(core).isNotEmpty();
        for (String path : core) {
            String pointer = path.replace("~", "~0").replace("/", "~1").replace("{", "%7B").replace("}", "%7D");
            assertThat(paths.path(path).path("$ref").asText()).as("the core's call " + path + " in Joi's openapi.yaml").isEqualTo("openapi-core.yaml#/paths/" + pointer);
        }
        assertThat(names(paths)).hasSizeGreaterThan(core.size());
        assertThat(document(JOI).at("/info/version").asText()).isEqualTo(JoiProtocol.VERSION).isEqualTo(document(CORE).at("/info/version").asText());
        assertThat(document(JOI).path("security")).isEqualTo(document(CORE).path("security"));
    }

    @Test
    void everythingTheDescriptionsReferToIsThere() {
        Set<String> seen = new HashSet<>();
        follow(JOI, document(JOI), seen);
        follow("/joi-protocol/asyncapi.yaml", document("/joi-protocol/asyncapi.yaml"), seen);
        assertThat(seen).contains(CORE + "#/components/parameters/JoiId", "/joi-protocol/schemas/JoiInfo.schema.json", "/joi-protocol/schemas/TaskInfo.schema.json",
                "/llm-commons-protocol/schemas/TokenResponse.schema.json");
    }

    @Test
    void noFileIsInBothProtocols() throws Exception {
        Set<String> files = new HashSet<>();
        List<URL> folders = Collections.list(getClass().getClassLoader().getResources("joi-protocol"));
        assertThat(folders).as("the core's and Joi's").hasSize(2);
        for (URL folder : folders) {
            URI uri = folder.toURI();
            FileSystem jar = "jar".equals(uri.getScheme()) ? FileSystems.newFileSystem(uri, Map.of()) : null;
            Path root = Path.of(uri);
            try (Stream<Path> list = Files.walk(root)) {
                for (Path file : list.filter(Files::isRegularFile).toList()) {
                    assertThat(files.add(root.relativize(file).toString())).as(file + " is in both (or left in target/ of an earlier build: mvn clean)").isTrue();
                }
            } finally {
                if (jar != null) {
                    jar.close();
                }
            }
        }
    }

    /** Follows the references of a part of a document, into the other documents too. */
    private void follow(String file, JsonNode node, Set<String> seen) {
        for (String reference : node.findValuesAsText("$ref")) {
            String[] parts = reference.split("#", 2);
            String target = parts[0].isEmpty() ? file : URI.create(file).resolve(parts[0]).toString();
            String pointer = parts.length < 2 ? "" : URLDecoder.decode(parts[1], StandardCharsets.UTF_8);
            if (seen.add(target + (pointer.isEmpty() ? "" : "#" + pointer))) {
                JsonNode found = document(target).at(pointer);
                assertThat(found.isMissingNode()).as(file + ": " + reference).isFalse();
                follow(target, found, seen);
            }
        }
    }

    /** A document or a schema (JSON is YAML too). The {@code $ref}s of a schema are by its {@code $id}: the absolute ones are the platform's. */
    private JsonNode document(String file) {
        return documents.computeIfAbsent(file.replace(SchemaContractTest.PLATFORM_BASE, "/llm-commons-protocol/schemas/"), name -> {
            try (InputStream in = getClass().getResourceAsStream(name)) {
                assertThat(in).as(name).isNotNull();
                return new YAMLMapper().readTree(in);
            } catch (IOException e) {
                throw new IllegalStateException(name, e);
            }
        });
    }

    private static Set<String> names(JsonNode object) {
        Set<String> names = new HashSet<>();
        object.fieldNames().forEachRemaining(names::add);
        return names;
    }
}
