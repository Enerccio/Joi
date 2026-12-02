package com.github.enerccio.joi.protocol.kotlin;

import com.github.enerccio.joi.protocol.JoiProtocol;
import com.github.enerccio.llm.commons.protocol.auth.AuthProtocol;
import com.github.enerccio.joi.protocol.ProtocolSamples;
import com.github.enerccio.joi.protocol.swift.SwiftGenerator;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Writes the Kotlin protocol types of the Android app ({@code joi-android/protocol}) from the JSON Schemas and {@code asyncapi.yaml},
 * as {@link SwiftGenerator} does for the iOS app: the schemas are the source, not the Java records (which are compiled for a Java
 * that Android does not load).
 * <p>
 * What it writes, all in a {@code generated} folder of the package {@code io.github.enerccio.joi.protocol}: a {@code @Serializable}
 * data class per object schema (kotlinx.serialization), a value class over the string per enum schema (its values as constants, so a
 * value of a newer server is kept, not a failed decode), {@code Frames.kt} (the typed data of a frame and a constructor per type),
 * the constants of {@link JoiProtocol}, and a test with a decode and an encode of each sample of {@link ProtocolSamples}. The hand-written
 * files ({@code JoiJson.kt}...) are not touched.
 * <p>
 * Run by {@code mvn -o -Pkotlin process-test-classes -pl joi-protocol}; {@code KotlinGeneratorTest} fails when the files differ.
 */
public final class KotlinGenerator {

    static final String PACKAGE = "io.github.enerccio.joi.protocol";
    static final String SOURCES = "src/main/kotlin/io/github/enerccio/joi/protocol/generated/";
    static final String TESTS = "src/test/kotlin/io/github/enerccio/joi/protocol/generated/";

    private static final Pattern PLAIN_NAME = Pattern.compile("[a-z][A-Za-z0-9]*");
    private static final Gson GSON = new GsonBuilder().serializeNulls().create();

    /** Words Kotlin does not take as a name without backticks (the hard keywords). */
    private static final Set<String> KEYWORDS = Set.of("as", "break", "class", "continue", "do", "else", "false", "for", "fun", "if",
            "in", "interface", "is", "null", "object", "package", "return", "super", "this", "throw", "true", "try", "typealias", "typeof",
            "val", "var", "when", "while");

    private final Map<String, JsonObject> schemas;
    private final Set<String> enums = new TreeSet<>();
    private final Map<String, String> files = new LinkedHashMap<>();

    private KotlinGenerator(Map<String, JsonObject> schemas) {
        this.schemas = schemas;
    }

    /** Runs with the module folder as the argument (else {@code ../joi-android/protocol}). */
    public static void main(String[] args) throws IOException {
        Path folder = Path.of(args.length > 0 ? args[0] : "../joi-android/protocol");
        Map<String, String> files = generate();
        write(folder, files);
        System.out.println("Kotlin: " + files.size() + " files written to " + folder.toAbsolutePath().normalize());
    }

    /** The generated files: the path from the module folder, and the text. */
    public static Map<String, String> generate() {
        try {
            return new KotlinGenerator(SwiftGenerator.readSchemas()).run();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Writes the files and removes the ones of the generated folders that are not generated any more. */
    static void write(Path folder, Map<String, String> files) throws IOException {
        for (String directory : List.of(SOURCES, TESTS)) {
            Path path = folder.resolve(directory);
            if (Files.isDirectory(path)) {
                try (Stream<Path> existing = Files.list(path)) {
                    for (Path file : existing.toList()) {
                        if (!files.containsKey(folder.relativize(file).toString())) {
                            Files.delete(file);
                        }
                    }
                }
            }
        }
        for (Map.Entry<String, String> file : files.entrySet()) {
            Path path = folder.resolve(file.getKey());
            Files.createDirectories(path.getParent());
            Files.writeString(path, file.getValue(), StandardCharsets.UTF_8);
        }
    }

    private Map<String, String> run() throws IOException {
        for (Map.Entry<String, JsonObject> schema : schemas.entrySet()) {
            if (isEnum(schema.getValue())) {
                enums.add(schema.getKey());
            }
        }
        for (Map.Entry<String, JsonObject> schema : schemas.entrySet()) {
            String name = schema.getKey();
            JsonObject object = schema.getValue();
            if (enums.contains(name)) {
                files.put(SOURCES + name + ".kt", enumSource(name, object));
            } else if ("object".equals(string(object, "type")) && object.has("properties")) {
                files.put(SOURCES + name + ".kt", classSource(name, object));
            } else {
                throw new IllegalStateException(name + ": a schema of this shape is not known to the Kotlin generator");
            }
        }
        files.put(SOURCES + "Frames.kt", framesSource());
        files.put(SOURCES + "JoiProtocolInfo.kt", infoSource());
        files.put(SOURCES + "AuthProtocolInfo.kt", authInfoSource());
        files.put(TESTS + "FixtureTests.kt", fixturesSource());
        return files;
    }

    // ---------------------------------------------------------------- enums and classes

    private static boolean isEnum(JsonObject schema) {
        return "string".equals(string(schema, "type")) && schema.has("enum");
    }

    private String enumSource(String name, JsonObject schema) {
        List<String> values = new ArrayList<>();
        schema.getAsJsonArray("enum").forEach(v -> values.add(v.getAsString()));
        List<String> constants = values.stream().map(KotlinGenerator::constantName).toList();
        StringBuilder out = header(name, "import kotlinx.serialization.Serializable\n");
        out.append("/**\n");
        doc(out, "", string(schema, "description"));
        out.append(" *\n * A value of a newer server that this version does not know is kept as it is (minor versions only add things): see `isKnown`.\n */\n");
        out.append("@Serializable\n@JvmInline\npublic value class ").append(name).append("(public val value: String) {\n");
        out.append("    public val isKnown: Boolean get() = this in known\n\n");
        out.append("    override fun toString(): String = value\n\n");
        out.append("    public companion object {\n");
        for (int i = 0; i < values.size(); i++) {
            out.append("        public val ").append(constants.get(i)).append(": ").append(name).append(" = ").append(name).append("(")
                    .append(literal(values.get(i))).append(")\n");
        }
        out.append("\n        /** The values of this version. */\n        public val known: List<").append(name).append("> = listOf(")
                .append(String.join(", ", constants)).append(")\n    }\n}\n");
        return out.toString();
    }

    private String classSource(String name, JsonObject schema) {
        JsonObject properties = schema.getAsJsonObject("properties");
        Set<String> required = new TreeSet<>();
        if (schema.has("required")) {
            schema.getAsJsonArray("required").forEach(r -> required.add(r.getAsString()));
        }
        record Property(String json, String kotlin, Type type, boolean optional, String description) {
        }
        List<Property> list = new ArrayList<>();
        for (Map.Entry<String, JsonElement> entry : properties.entrySet()) {
            Type type = type(name + "." + entry.getKey(), entry.getValue().getAsJsonObject());
            boolean optional = type.nullable || !required.contains(entry.getKey());
            list.add(new Property(entry.getKey(), propertyName(entry.getKey()), type, optional, string(entry.getValue().getAsJsonObject(), "description")));
        }
        boolean names = list.stream().anyMatch(p -> !p.json.equals(p.kotlin));
        boolean json = list.stream().anyMatch(p -> p.type.kotlin.contains("JsonObject"));
        StringBuilder imports = new StringBuilder();
        if (json) {
            imports.append("import kotlinx.serialization.json.JsonObject\n");
        }
        if (names) {
            imports.append("import kotlinx.serialization.SerialName\n");
        }
        imports.append("import kotlinx.serialization.Serializable\n");
        StringBuilder out = header(name, imports.toString());
        StringBuilder text = new StringBuilder();
        doc(text, "", string(schema, "description"));
        for (Property p : list) {
            if (p.description != null && !p.description.isBlank()) {
                text.append(" * @property ").append(identifier(p.kotlin)).append(" ").append(oneLine(p.description)).append("\n");
            }
        }
        if (!text.isEmpty()) {
            out.append("/**\n").append(text).append(" */\n");
        }
        out.append("@Serializable\npublic data class ").append(name).append("(\n");
        for (Property p : list) {
            out.append("    ");
            if (!p.json.equals(p.kotlin)) {
                out.append("@SerialName(").append(literal(p.json)).append(") ");
            }
            if (p.type.annotation != null) {
                out.append(p.type.annotation).append(" ");
            }
            out.append("val ").append(identifier(p.kotlin)).append(": ").append(p.type.kotlin).append(p.optional ? "? = null" : "").append(",\n");
        }
        out.append(")\n");
        return out.toString();
    }

    /** A Kotlin type, the annotation its property needs (a serializer), and whether the schema lets the value be null. */
    private record Type(String kotlin, String annotation, boolean nullable) {
        Type nullable(boolean value) {
            return new Type(kotlin, annotation, value);
        }
    }

    private Type type(String where, JsonObject schema) {
        if (schema.has("$ref")) {
            return new Type(SwiftGenerator.schemaName(schemas, where, schema.get("$ref").getAsString()), null, false);
        }
        if (schema.has("oneOf")) {
            JsonArray choices = schema.getAsJsonArray("oneOf");
            JsonObject other = null;
            boolean nullable = false;
            for (JsonElement choice : choices) {
                if ("null".equals(string(choice.getAsJsonObject(), "type"))) {
                    nullable = true;
                } else {
                    other = choice.getAsJsonObject();
                }
            }
            if (choices.size() != 2 || !nullable || other == null) {
                throw new IllegalStateException(where + ": only oneOf of null and one type is known");
            }
            return type(where, other).nullable(true);
        }
        JsonElement declared = schema.get("type");
        if (declared == null) {
            throw new IllegalStateException(where + ": no type");
        }
        boolean nullable = false;
        String base = null;
        if (declared.isJsonArray()) {
            for (JsonElement t : declared.getAsJsonArray()) {
                if ("null".equals(t.getAsString())) {
                    nullable = true;
                } else if (base == null) {
                    base = t.getAsString();
                } else {
                    throw new IllegalStateException(where + ": more than one type is not known");
                }
            }
        } else {
            base = declared.getAsString();
        }
        if (base == null) {
            throw new IllegalStateException(where + ": no type but null");
        }
        Type type = switch (base) {
            case "string" -> switch (string(schema, "format") == null ? "" : string(schema, "format")) {
                case "date-time" -> new Type("java.time.Instant", "@Serializable(with = InstantSerializer::class)", false);
                case "" -> "base64".equals(string(schema, "contentEncoding"))
                        ? new Type("ByteArray", "@Serializable(with = Base64Serializer::class)", false)
                        : new Type("String", null, false);
                default -> throw new IllegalStateException(where + ": the format " + string(schema, "format") + " is not known");
            };
            case "integer" -> new Type("Long", null, false);
            case "number" -> new Type("Double", null, false);
            case "boolean" -> new Type("Boolean", null, false);
            case "array" -> {
                if (!schema.has("items")) {
                    throw new IllegalStateException(where + ": an array without items");
                }
                Type item = type(where + "[]", schema.getAsJsonObject("items"));
                if (item.nullable) {
                    throw new IllegalStateException(where + ": null items are not known");
                }
                if (item.annotation != null) {
                    throw new IllegalStateException(where + ": a list of dates or binary is not known");
                }
                yield new Type("List<" + item.kotlin + ">", null, false);
            }
            case "object" -> {
                if (schema.has("properties")) {
                    throw new IllegalStateException(where + ": an object inside an object is not known (give it a schema)");
                }
                yield new Type("JsonObject", null, false);
            }
            default -> throw new IllegalStateException(where + ": the type " + base + " is not known");
        };
        return type.nullable(nullable);
    }

    // ---------------------------------------------------------------- frames

    private String framesSource() throws IOException {
        Map<String, String> data = SwiftGenerator.frameData(schemas);
        List<String> types = new ArrayList<>();
        schemas.get("NodeMessage").getAsJsonArray("enum").forEach(t -> types.add(t.getAsString()));
        if (!new TreeSet<>(types).equals(new TreeSet<>(data.keySet()))) {
            throw new IllegalStateException("The types of NodeMessage.schema.json and of asyncapi.yaml differ: " + types + " and " + data.keySet());
        }
        StringBuilder out = new StringBuilder(HEADER_LINE);
        out.append("// The frames of the node WebSocket: the data of each type, typed (from asyncapi.yaml).\n\n");
        out.append("package ").append(PACKAGE).append("\n\nimport kotlinx.serialization.json.JsonObject\n\n");
        out.append("/** The data of a frame, by its type. A type this version does not know is `Unknown`, as the protocol says ignore it. */\n");
        out.append("public sealed interface NodeFrameData {\n");
        for (String type : types) {
            String schema = data.get(type);
            String name = className(type);
            if (schema == null) {
                out.append("    public data object ").append(name).append(" : NodeFrameData\n");
            } else {
                out.append("    public data class ").append(name).append("(val data: ").append(PACKAGE).append(".").append(schema).append(") : NodeFrameData\n");
            }
        }
        out.append("    public data class Unknown(val type: String, val data: JsonObject?) : NodeFrameData\n}\n\n");
        out.append("/** What the type says it is: a value that is not known for a type of a newer version. */\n");
        out.append("public val Frame.messageType: NodeMessage get() = NodeMessage(type)\n\n");
        out.append("/** The data as its type. Throws when a type that carries data has none, or it does not decode. */\n");
        out.append("public fun Frame.typedData(): NodeFrameData = when (type) {\n");
        for (String type : types) {
            String schema = data.get(type);
            String name = className(type);
            out.append("    ").append(literal(type)).append(" -> ");
            out.append(schema == null ? "NodeFrameData." + name : "NodeFrameData.%s(decodeData(%s.serializer()))".formatted(name, schema)).append("\n");
        }
        out.append("    else -> NodeFrameData.Unknown(type, data)\n}\n");
        for (String type : types) {
            String schema = data.get(type);
            String name = identifier(SwiftGenerator.camel(type));
            out.append("\n/** A `").append(type).append("` frame. */\n");
            if (schema == null) {
                out.append("public fun Frame.Companion.").append(name).append("(id: String? = null, ref: String? = null): Frame =\n");
                out.append("    Frame(type = ").append(literal(type)).append(", id = id, ref = ref)\n");
            } else {
                out.append("public fun Frame.Companion.").append(name).append("(data: ").append(schema).append(", id: String? = null, ref: String? = null): Frame =\n");
                out.append("    Frame(type = ").append(literal(type)).append(", id = id, ref = ref, data = encodeData(").append(schema).append(".serializer(), data))\n");
            }
        }
        return out.toString();
    }

    // ---------------------------------------------------------------- constants and tests

    private String infoSource() {
        return infoSource(JoiProtocol.class, "JoiProtocolInfo", "The version and the paths of Joi's API.");
    }

    private String authInfoSource() {
        return infoSource(AuthProtocol.class, "AuthProtocolInfo", "The version and the paths of the login of clients (the platform's).");
    }

    private String infoSource(Class<?> type, String name, String doc) {
        StringBuilder out = new StringBuilder(HEADER_LINE);
        out.append("// The constants of ").append(type.getSimpleName()).append(".java.\n\n");
        out.append("package ").append(PACKAGE).append("\n\n");
        out.append("/** ").append(doc).append(" */\npublic object ").append(name).append(" {\n");
        for (Field field : type.getFields()) {
            if (Modifier.isStatic(field.getModifiers()) && field.getType() == String.class) {
                try {
                    out.append("    public const val ").append(field.getName()).append(": String = ")
                            .append(literal((String) field.get(null))).append("\n");
                } catch (IllegalAccessException e) {
                    throw new IllegalStateException(e);
                }
            }
        }
        out.append("}\n");
        return out.toString();
    }

    private String fixturesSource() {
        StringBuilder out = new StringBuilder(HEADER_LINE);
        out.append("// A decode and an encode of each sample of ProtocolSamples (the samples the schemas are tested with).\n\n");
        out.append("package ").append(PACKAGE).append("\n\nimport kotlin.test.Test\n\nclass FixtureTests {\n");
        Map<String, Integer> counts = new TreeMap<>();
        List<Record> samples = new ArrayList<>(ProtocolSamples.http());
        samples.addAll(ProtocolSamples.node());
        for (Record sample : samples) {
            String type = sample.getClass().getSimpleName();
            int n = counts.merge(type, 1, Integer::sum);
            String json = GSON.toJson(sample);
            if (json.contains("\"\"\"")) {
                throw new IllegalStateException("a sample with a raw string end in it");
            }
            out.append("\n    @Test fun ").append(Character.toLowerCase(type.charAt(0))).append(type.substring(1)).append(n).append("() {\n");
            out.append("        val json = \"\"\"\n").append(json.replace("$", "${'$'}")).append("\n\"\"\"\n");
            out.append("        roundTrip(").append(type).append(".serializer(), json)\n");
            if (type.equals("Frame")) {
                out.append("        typedFrame(json)\n");
            }
            out.append("    }\n");
        }
        out.append("}\n");
        return out.toString();
    }

    // ---------------------------------------------------------------- text

    private static final String HEADER_LINE = "// Generated by KotlinGenerator (joi-protocol, src/test) from the JSON Schemas. Do not edit: change the schema and run\n"
            + "// mvn -o -Pkotlin process-test-classes -pl joi-protocol\n";

    private static StringBuilder header(String name, String imports) {
        StringBuilder out = new StringBuilder(HEADER_LINE);
        out.append("// From ").append(name).append(".schema.json.\n\npackage ").append(PACKAGE).append("\n\n").append(imports).append("\n");
        return out;
    }

    private static void doc(StringBuilder out, String indent, String text) {
        if (text == null || text.isBlank()) {
            return;
        }
        for (String line : text.strip().split("\n")) {
            out.append(indent).append(" * ").append(line.strip().replace("*/", "*&#47;")).append("\n");
        }
    }

    private static String oneLine(String text) {
        return text.strip().replaceAll("\\s*\n\\s*", " ").replace("*/", "*&#47;");
    }

    private static String literal(String value) {
        return "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"").replace("$", "\\$") + "\"";
    }

    /** The name in Kotlin of a property of the schema: as it is when it is a plain lower camel case, else camel-cased (with a serial name). */
    static String propertyName(String json) {
        return PLAIN_NAME.matcher(json).matches() ? json : SwiftGenerator.camel(json);
    }

    /** The constant of an enum value: {@code tool_call} is {@code TOOL_CALL}, {@code audio-out} is {@code AUDIO_OUT}. */
    static String constantName(String value) {
        String camel = SwiftGenerator.camel(value);
        StringBuilder out = new StringBuilder();
        for (char c : camel.toCharArray()) {
            if (Character.isUpperCase(c) && !out.isEmpty()) {
                out.append('_');
            }
            out.append(Character.toUpperCase(c));
        }
        return out.toString();
    }

    /** The class of a type of frame: {@code tool_call} is {@code ToolCall}. */
    static String className(String value) {
        String camel = SwiftGenerator.camel(value);
        return Character.toUpperCase(camel.charAt(0)) + camel.substring(1);
    }

    /** A name as an identifier: with backticks when it is a keyword of Kotlin. */
    static String identifier(String name) {
        return KEYWORDS.contains(name) ? "`" + name + "`" : name;
    }

    private static String string(JsonObject object, String key) {
        JsonElement value = object.get(key);
        return value == null || value.isJsonNull() ? null : value.getAsString();
    }
}
