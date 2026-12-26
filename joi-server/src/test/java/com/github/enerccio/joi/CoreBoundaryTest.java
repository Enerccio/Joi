package com.github.enerccio.joi;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The core never refers to the assistant ({@code DESIGN.md}, Core and assistant). Reads the sources of joi-server, not its classes: a
 * constant that is inlined and a class of the same package leave no import and no trace in the bytecode. Every class is on a side in
 * {@code boundary/classification.txt}; what core classes still name of the assistant is in {@code boundary/violations.txt}, which has to
 * be exactly what the sources say, so it only shrinks. A type that is used without being named ({@code var}, a chained call) is not seen.
 */
class CoreBoundaryTest {

    private static final String ROOT = "com.github.enerccio.joi";
    private static final Pattern IMPORT = Pattern.compile("\\bimport\\s+(?:static\\s+)?([\\w.]+?)(\\.\\*)?\\s*;");
    /** A class of Joi by its full name, in an import or in the code: the packages, then the outer class. */
    private static final Pattern QUALIFIED = Pattern.compile("\\b" + ROOT.replace(".", "\\.") + "\\.((?:[a-z]\\w*\\.)*)([A-Z]\\w*)");
    /** A type by its simple name: not a member of something ({@code Outer.Inner} is a use of {@code Outer}). */
    private static final Pattern SIMPLE = Pattern.compile("(?<![\\w.$])[A-Z]\\w*");

    /** The sources without comments and literals, by class ({@code domain/chat/ChatService}). */
    private static final Map<String, String> SOURCES = readSources();

    @Test
    void everyClassIsOnASide() throws Exception {
        Classification classification = Classification.read();
        List<String> unknown = SOURCES.keySet().stream().filter(name -> classification.side(name) == null).toList();
        assertThat(unknown).as("classes that are neither core nor assistant: add them to boundary/classification.txt").isEmpty();
        List<String> gone = classification.classes.keySet().stream().filter(name -> !SOURCES.containsKey(name)).toList();
        assertThat(gone).as("classes of boundary/classification.txt that do not exist: take them out").isEmpty();
        List<String> empty = classification.packages.keySet().stream()
                .filter(name -> SOURCES.keySet().stream().noneMatch(source -> packageOf(source).equals(name))).toList();
        assertThat(empty).as("packages of boundary/classification.txt with no class: take them out").isEmpty();
    }

    @Test
    void theCoreNamesNoAssistantClassButTheKnownOnes() throws Exception {
        Classification classification = Classification.read();
        Set<String> found = new TreeSet<>();
        SOURCES.forEach((name, source) -> {
            if (!"assistant".equals(classification.side(name))) {
                references(name, source).stream().filter(used -> "assistant".equals(classification.side(used)))
                        .forEach(used -> found.add(name + " names " + used));
            }
        });
        Set<String> known = readViolations();

        Set<String> added = new TreeSet<>(found);
        added.removeAll(known);
        assertThat(added).as("core classes that name an assistant class: the core never refers to the assistant, use one of its "
                + "extension points (DESIGN.md, Core and assistant)").isEmpty();
        Set<String> gone = new TreeSet<>(known);
        gone.removeAll(found);
        assertThat(gone).as("references that are gone: take them out of boundary/violations.txt").isEmpty();
    }

    @Test
    void theScannerSeesEveryWayToNameAClassAndNoText() {
        String source = strip("""
                package com.github.enerccio.joi.domain.chat;
                import com.github.enerccio.joi.domain.alerts.Alert;
                import com.github.enerccio.joi.domain.web.*;
                /* TaskLoop */ // WebTools
                class Sample { // "
                    String text = "a \\" WebLookup"; char quote = '"';
                    WebResults results; String block = \"""
                        AlertTools "quoted" \"""; TurnInput input;
                    com.github.enerccio.joi.domain.service.NodeService nodes;
                    Object page = PageFetcher.Page.class, other = Unknown.WorkspaceTools;
                }
                """);
        assertThat(references("domain/chat/Sample", source)).containsExactlyInAnyOrder("domain/alerts/Alert", "domain/chat/WebResults",
                "domain/service/NodeService", "domain/web/PageFetcher");
    }

    // ---- the scanner -----------------------------------------------------------------------------------------------

    /** The classes of Joi the source names: by full name, by an import, from its own package or from a package imported whole. */
    private static Set<String> references(String name, String source) {
        Set<String> used = new TreeSet<>();
        Matcher qualified = QUALIFIED.matcher(source);
        while (qualified.find()) {
            used.add(qualified.group(1).replace('.', '/') + qualified.group(2));
        }
        Set<String> imported = new TreeSet<>();
        List<String> packages = new ArrayList<>(List.of(packageOf(name)));
        Matcher imports = IMPORT.matcher(source);
        while (imports.find()) {
            String target = imports.group(1);
            if (imports.group(2) == null) {
                imported.add(target.substring(target.lastIndexOf('.') + 1));
            } else if (target.startsWith(ROOT + ".")) {
                packages.add(target.substring(ROOT.length() + 1).replace('.', '/'));
            }
        }
        Matcher simple = SIMPLE.matcher(source);
        while (simple.find()) {
            // one imported by name is what its import says, counted above
            if (!imported.contains(simple.group())) {
                packages.stream().map(in -> in.equals(".") ? simple.group() : in + "/" + simple.group())
                        .filter(SOURCES::containsKey).findFirst().ifPresent(used::add);
            }
        }
        used.remove(name);
        used.retainAll(SOURCES.keySet());
        return used;
    }

    /** The source without its comments, texts and characters. */
    private static String strip(String source) {
        StringBuilder code = new StringBuilder(source.length());
        int i = 0;
        while (i < source.length()) {
            char c = source.charAt(i);
            if (source.startsWith("//", i)) {
                i = end(source.indexOf('\n', i), 0, source);
            } else if (source.startsWith("/*", i)) {
                i = end(source.indexOf("*/", i + 2), 2, source);
                code.append(' ');
            } else if (c == '"' || c == '\'') {
                String quote = source.startsWith("\"\"\"", i) ? "\"\"\"" : String.valueOf(c);
                i += quote.length();
                while (i < source.length() && !source.startsWith(quote, i)) {
                    i += source.charAt(i) == '\\' ? 2 : 1;
                }
                i += quote.length();
                code.append("\"\"");
            } else {
                code.append(c);
                i++;
            }
        }
        return code.toString();
    }

    private static int end(int found, int length, String source) {
        return found < 0 ? source.length() : found + length;
    }

    private static String packageOf(String name) {
        int slash = name.lastIndexOf('/');
        return slash < 0 ? "." : name.substring(0, slash);
    }

    // ---- the files -------------------------------------------------------------------------------------------------

    private static Map<String, String> readSources() {
        // the module's folder: given by Surefire; else a run from an IDE, in the module or in the root of the repository
        String basedir = System.getProperty("basedir");
        Path root = Stream.of(basedir == null ? "." : basedir, "joi-server")
                .map(dir -> Path.of(dir, "src", "main", "java").resolve(ROOT.replace('.', '/'))).filter(Files::isDirectory).findFirst()
                .orElseThrow(() -> new IllegalStateException("The sources of joi-server are not found from " + Path.of("").toAbsolutePath()));
        Map<String, String> sources = new TreeMap<>();
        try (Stream<Path> files = Files.walk(root)) {
            for (Path file : files.filter(f -> f.toString().endsWith(".java")).toList()) {
                String name = root.relativize(file).toString().replace('\\', '/');
                sources.put(name.substring(0, name.length() - ".java".length()), strip(Files.readString(file)));
            }
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        return sources;
    }

    /** The lines of a list without comments and empty ones. */
    private static List<String> lines(String resource) throws IOException {
        try (InputStream in = CoreBoundaryTest.class.getResourceAsStream("boundary/" + resource)) {
            assertThat(in).as(resource).isNotNull();
            return new String(in.readAllBytes(), StandardCharsets.UTF_8).lines().filter(line -> !line.isBlank() && !line.startsWith("#")).toList();
        }
    }

    private static Set<String> readViolations() throws IOException {
        Set<String> violations = new TreeSet<>();
        String core = null;
        for (String line : lines("violations.txt")) {
            if (!line.startsWith(" ")) {
                core = line.strip();
            } else {
                assertThat(violations.add(core + " names " + line.strip())).as("twice in violations.txt: " + core + ", " + line.strip()).isTrue();
            }
        }
        return violations;
    }

    /** The side of a class: its own, else that of its package. */
    private record Classification(Map<String, String> classes, Map<String, String> packages) {

        private static final Pattern RULE = Pattern.compile("(core|split|assistant) (\\S+?)(/\\*|:)");

        static Classification read() throws IOException {
            Classification read = new Classification(new HashMap<>(), new HashMap<>());
            String side = null;
            String in = null;
            for (String line : lines("classification.txt")) {
                if (line.startsWith(" ")) {
                    for (String name : line.strip().split("\\s+")) {
                        String full = in.equals(".") ? name : in + "/" + name;
                        assertThat(read.classes.put(full, side)).as("twice in classification.txt: " + full).isNull();
                    }
                    continue;
                }
                Matcher rule = RULE.matcher(line.strip());
                assertThat(rule.matches()).as("a rule of classification.txt: " + line).isTrue();
                side = rule.group(1);
                in = rule.group(2);
                if (rule.group(3).equals("/*")) {
                    assertThat(read.packages.put(in, side)).as("twice in classification.txt: " + in).isNull();
                }
            }
            return read;
        }

        String side(String name) {
            String side = classes.get(name);
            return side != null ? side : packages.get(packageOf(name));
        }
    }
}
