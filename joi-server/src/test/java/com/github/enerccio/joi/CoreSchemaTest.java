package com.github.enerccio.joi;

import com.github.enerccio.joi.domain.model.impl.Joi;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.w3c.dom.NodeList;

import javax.xml.parsers.DocumentBuilderFactory;
import java.io.InputStream;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.fail;

/**
 * The core's tests run on the database Joi has: {@code core-test-migration} of joi-core's test resources makes every table of the platform and the
 * core as Joi's migrations leave it (columns, types, defaults, keys, references, indexes, the first row of a sequence). The core has no
 * migrations of its own, so without this its tests could pass on tables no application has. After a migration that changes one of them,
 * write the file again with {@code -Djoi.core-schema.write=true} (the test fails then, so that it never passes by writing) and read its diff.
 */
class CoreSchemaTest {

    private static final String WRITE = "joi.core-schema.write";
    /** The tables only the assistant has, each with its sequence. A new table is listed here, or it is the core's and goes into its schema. */
    private static final Set<String> ASSISTANT = Set.of("joi_tasks", "joi_task_messages", "tool_metadata", "queued_events", "web_results");

    @TempDir
    private Path folder;

    @FunctionalInterface
    private interface Work<T> {
        T on(Connection connection) throws Exception;
    }

    /** Runs the migrations on a new database and works with it. */
    private <T> T migrated(String migrations, Work<T> work) throws Exception {
        String url = "jdbc:sqlite:" + Files.createTempDirectory(folder, "schema").resolve("db.sqlite");
        Flyway.configure().dataSource(url, null, null).locations("classpath:" + migrations).load().migrate();
        try (Connection connection = DriverManager.getConnection(url)) {
            return work.on(connection);
        }
    }

    private static List<Map<String, String>> rows(Connection connection, String sql) throws SQLException {
        try (Statement statement = connection.createStatement(); ResultSet result = statement.executeQuery(sql)) {
            List<Map<String, String>> rows = new ArrayList<>();
            while (result.next()) {
                Map<String, String> row = new TreeMap<>();
                for (int i = 1; i <= result.getMetaData().getColumnCount(); i++) {
                    row.put(result.getMetaData().getColumnName(i), String.valueOf(result.getString(i)));
                }
                rows.add(row);
            }
            return rows;
        }
    }

    private static boolean isAssistants(String table) {
        return ASSISTANT.contains(table.replaceFirst("_SEQ$", ""));
    }

    /** What is in the database, a line for each fact, by table. The order of the columns and of the statements does not matter. */
    private static Map<String, Set<String>> schema(Connection connection) throws SQLException {
        Map<String, Set<String>> schema = new TreeMap<>();
        for (Map<String, String> table : rows(connection, "SELECT name FROM sqlite_master WHERE type = 'table' AND name NOT LIKE 'flyway_%' AND name NOT LIKE 'sqlite_%'")) {
            String name = table.get("name");
            Set<String> facts = new TreeSet<>();
            for (Map<String, String> column : rows(connection, "PRAGMA table_xinfo(\"" + name + "\")")) {
                column.remove("cid");
                column.computeIfPresent("type", (_, type) -> type.toLowerCase());
                facts.add("column " + column);
            }
            Map<String, List<String>> references = new TreeMap<>();
            for (Map<String, String> key : rows(connection, "PRAGMA foreign_key_list(\"" + name + "\")")) {
                references.computeIfAbsent(key.remove("id"), _ -> new ArrayList<>()).add(key.toString());
            }
            references.values().forEach(key -> facts.add("reference " + key));
            for (Map<String, String> index : rows(connection, "PRAGMA index_list(\"" + name + "\")")) {
                List<String> columns = rows(connection, "PRAGMA index_xinfo(\"" + index.get("name") + "\")").stream().filter(column -> "1".equals(column.get("key")))
                        .map(column -> column.get("name") + " " + column.get("desc") + " " + column.get("coll")).toList();
                String where = rows(connection, "SELECT sql FROM sqlite_master WHERE name = '" + index.get("name") + "'").getFirst().get("sql").replaceFirst("(?is)^.*?\\)(\\s*where)?", "");
                // the index of a unique or primary key has a name SQLite counted up
                facts.add("index " + (index.get("name").startsWith("sqlite_") ? "" : index.get("name")) + " unique=" + index.get("unique") + " " + columns
                        + ("1".equals(index.get("partial")) ? " where" + where : ""));
            }
            if (name.endsWith("_SEQ")) {
                facts.add("rows " + rows(connection, "SELECT * FROM \"" + name + "\""));
            }
            schema.put(name, facts);
        }
        return schema;
    }

    /** The statements that make the tables of the platform and the core as they are in Joi's database, after all its migrations. */
    private static String script(Connection connection) throws SQLException {
        StringBuilder script = new StringBuilder("""
                -- The database of joi-core's tests: the tables of the platform and the core as Joi's migrations (joi-server) leave them. Written by
                -- CoreSchemaTest of joi-server (-Djoi.core-schema.write=true), which also fails when it differs from Joi's. Only new databases
                -- are made of it, so it is written again after a migration of Joi and never gets a second version.
                """);
        for (Map<String, String> made : rows(connection, "SELECT tbl_name, sql FROM sqlite_master WHERE sql IS NOT NULL AND tbl_name NOT LIKE 'flyway_%' AND tbl_name NOT LIKE 'sqlite_%'"
                + " ORDER BY type DESC, rowid")) {
            String table = made.get("tbl_name");
            if (!isAssistants(table)) {
                script.append('\n').append(made.get("sql")).append(";\n");
                if (table.endsWith("_SEQ")) {
                    script.append("INSERT INTO ").append(table).append(" (next_val) VALUES (1);\n");
                }
            }
        }
        return script.toString();
    }

    @Test
    void theCoresTestsRunOnTheTablesJoiHas() throws Exception {
        if (Boolean.getBoolean(WRITE)) {
            // Surefire gives the module's folder; an IDE runs in it
            Path file = Path.of(System.getProperty("basedir", "."), "..", "joi-core", "src", "test", "resources", "core-test-migration", "V1__core.sql").normalize();
            Files.createDirectories(file.getParent());
            Files.writeString(file, migrated("migration", CoreSchemaTest::script));
            fail("Written: " + file + ". Read its diff, install joi-core and run the test again without -D" + WRITE);
        }
        Map<String, Set<String>> joi = migrated("migration", CoreSchemaTest::schema);
        Map<String, Set<String>> core = migrated("core-test-migration", CoreSchemaTest::schema);

        assertThat(joi.keySet()).as("the assistant's tables").containsAll(ASSISTANT);
        joi.keySet().removeIf(CoreSchemaTest::isAssistants);
        assertThat(core.keySet()).as("the tables of the platform and the core").isEqualTo(joi.keySet());
        List<String> differences = new ArrayList<>();
        core.forEach((table, facts) -> {
            joi.get(table).stream().filter(fact -> !facts.contains(fact)).forEach(fact -> differences.add("only in Joi's " + table + ": " + fact));
            facts.stream().filter(fact -> !joi.get(table).contains(fact)).forEach(fact -> differences.add("only in the core's test schema, " + table + ": " + fact));
        });
        assertThat(differences).as("the core's test schema and Joi's migrated database; after a migration of Joi, write the first again with -D" + WRITE + "=true").isEmpty();
    }

    private static List<String> entities(InputStream unit) throws Exception {
        NodeList classes = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(unit).getElementsByTagName("class");
        return IntStream.range(0, classes.getLength()).mapToObj(i -> classes.item(i).getTextContent().trim()).toList();
    }

    private static URL module(Class<?> type) {
        return type.getProtectionDomain().getCodeSource().getLocation();
    }

    /** Joi's persistence unit without the assistant's entities is the one the core is tested with. */
    @Test
    void theCoresTestsHaveTheEntitiesJoiHas() throws Exception {
        assertThat(module(JoiDatabase.class)).as("the assistant's classes are in another module than the core's").isNotEqualTo(module(Joi.class));
        List<String> joi = new ArrayList<>();
        try (InputStream unit = Files.newInputStream(Path.of(System.getProperty("basedir", "."), "src", "main", "webapp", "config", "persistence.xml"))) {
            for (String entity : entities(unit)) {
                if (!module(Class.forName(entity)).equals(module(JoiDatabase.class))) {
                    joi.add(entity);
                }
            }
        }
        try (InputStream unit = getClass().getResourceAsStream("/core-test/persistence.xml")) {
            assertThat(entities(unit)).containsExactlyInAnyOrderElementsOf(joi);
        }
    }
}
