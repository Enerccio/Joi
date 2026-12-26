package com.github.enerccio.joi.api;

import com.github.enerccio.joi.protocol.JoiProtocol;
import com.github.enerccio.llm.commons.domain.security.model.ApiAccess;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.networknt.schema.InputFormat;
import com.networknt.schema.SchemaLocation;
import com.networknt.schema.SchemaRegistry;
import com.networknt.schema.SpecificationVersion;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** What the tests of the HTTP API share, here and in joi-server: the answer of a call without HTTP, and the check of it against the schemas of joi-protocol. */
final class ApiFixtures {

    private static final String BASE = "https://github.com/Enerccio/joi/protocol/v1/";
    /** The base of the platform's schemas (the login of clients), which Joi's refer to. */
    private static final String PLATFORM_BASE = "https://github.com/Enerccio/llm-vaadin-commons/protocol/v1/";
    /** Joi's API access as its Spring configuration sets the defaults: keys, the device login, everyone. */
    static final ApiAccess JOI_ACCESS = new ApiAccess(true, true, true, 60, 90);

    private static final SchemaRegistry SCHEMAS = SchemaRegistry.withDefaultDialect(SpecificationVersion.DRAFT_2020_12,
            builder -> builder.schemaIdResolvers(m -> m.mapPrefix(BASE, "classpath:joi-protocol/schemas/")
                    .mapPrefix(PLATFORM_BASE, "classpath:llm-commons-protocol/schemas/")));

    private ApiFixtures() {
    }

    /** What the API answered. */
    static final class Answer implements ApiSink {
        int status;
        String contentType;
        String body;
        Map<String, String> headers = Map.of();
        final List<String[]> events = new ArrayList<>();
        int comments;

        @Override
        public void respond(int status, String contentType, byte[] body, Map<String, String> headers) {
            this.status = status;
            this.contentType = contentType;
            this.body = new String(body, StandardCharsets.UTF_8);
            this.headers = headers;
        }

        /** The file answered, null when none. */
        java.io.File file;

        @Override
        public void file(int status, String contentType, java.io.File file, Map<String, String> headers) {
            this.status = status;
            this.contentType = contentType;
            this.file = file;
            this.headers = headers;
        }

        @Override
        public EventStream events() {
            status = 200;
            contentType = JoiProtocol.EVENT_STREAM;
            return new EventStream() {
                @Override
                public synchronized void send(String event, String json) {
                    events.add(new String[]{event, json});
                }

                @Override
                public synchronized void comment(String text) {
                    comments++;
                }
            };
        }

        JsonObject json() {
            return JsonParser.parseString(body).getAsJsonObject();
        }

        List<String> eventNames() {
            return events.stream().map(e -> e[0]).toList();
        }

        JsonObject event(String name) {
            return events.stream().filter(e -> e[0].equals(name)).map(e -> JsonParser.parseString(e[1]).getAsJsonObject())
                    .findFirst().orElseThrow();
        }
    }

    /** The JSON is what the schema of that name says. */
    static void valid(String schema, String json) {
        assertThat(SCHEMAS.getSchema(SchemaLocation.of(BASE + schema + ".schema.json")).validate(json, InputFormat.JSON))
                .as(schema + ": " + json).isEmpty();
    }
}
