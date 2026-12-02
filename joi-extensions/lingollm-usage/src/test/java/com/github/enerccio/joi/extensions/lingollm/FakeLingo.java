package com.github.enerccio.joi.extensions.lingollm;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * LingoLLM's API as far as the plugin uses it, on a port of localhost, with the JSON LingoLLM gives (see its manual → HTTP API): two
 * profiles, the usage of all of them for one day or seven, and the usage of one profile. It takes the key {@link #KEY} only.
 */
final class FakeLingo implements AutoCloseable {

    static final String KEY = "lingollm_testprefix00_secret";

    private static final String PROFILES = """
            [{"uuid":"p-ja","template":"JAPANESE","name":"日本語","note":"Kanji first","level":"B1","levelDetails":null,"model":null,
              "studyRepeatFailed":null,"studyNewCards":7,"kanaInput":true,"lastUsed":true,"created":"2026-01-01T00:00:00Z","modified":"2026-01-01T00:00:00Z"},
             {"uuid":"p-de","template":"GERMAN","name":"Deutsch","note":null,"level":null,"levelDetails":null,"model":null,
              "studyRepeatFailed":null,"studyNewCards":null,"kanaInput":null,"lastUsed":false,"created":"2026-01-01T00:00:00Z","modified":"2026-01-01T00:00:00Z"}]""";

    private static final String ZERO = """
            {"logins":0,"lessons":0,"reviews":{"right":0,"wrong":0,"total":0},"reviewsBySource":{},"reviewsByType":{},
             "learned":{"started":0,"levelUps":0,"levelDowns":0,"burned":0},"srsChanges":{"total":0,"words":0,"grammar":0,"glyphs":{}},
             "tests":0,"stories":0,"chatMessages":0}""";
    private static final String BUSY = """
            {"logins":1,"lessons":2,"reviews":{"right":38,"wrong":4,"total":42},"reviewsBySource":{"STUDY":{"right":38,"wrong":4,"total":42}},
             "reviewsByType":{},"learned":{"started":5,"levelUps":12,"levelDowns":1,"burned":0},
             "srsChanges":{"total":17,"words":10,"grammar":2,"glyphs":{"KANJI":5}},"tests":1,"stories":0,"chatMessages":6}""";

    /** Today the Japanese profile was used and the German one not. */
    private static final String TODAY = """
            {"from":"2026-12-02","to":"2026-12-02","totals":%2$s,
             "profiles":[{"uuid":"p-ja","template":"JAPANESE","name":"日本語","loginStreak":12,"totals":%2$s},
                         {"uuid":"p-de","template":"GERMAN","name":"Deutsch","loginStreak":0,"totals":%1$s}],
             "days":[{"day":"2026-12-02","profiles":[{"uuid":"p-ja"}],"logins":1,"lessons":2,"reviews":{"right":38,"wrong":4,"total":42},
                      "learned":{"started":5,"levelUps":12,"levelDowns":1,"burned":0},"tests":1,"stories":0,"chatMessages":6}]}""".formatted(ZERO, BUSY);
    /** Today nothing was done. */
    private static final String IDLE = """
            {"from":"2026-12-02","to":"2026-12-02","totals":%1$s,
             "profiles":[{"uuid":"p-ja","template":"JAPANESE","name":"日本語","loginStreak":0,"totals":%1$s}],
             "days":[{"day":"2026-12-02","profiles":[],"logins":0}]}""".formatted(ZERO);
    private static final String WEEK = """
            {"from":"2026-11-26","to":"2026-12-02","totals":%2$s,
             "profiles":[{"uuid":"p-ja","template":"JAPANESE","name":"日本語","loginStreak":12,"totals":%2$s},
                         {"uuid":"p-de","template":"GERMAN","name":"Deutsch","loginStreak":0,"totals":%1$s}],
             "days":[{"day":"2026-11-26","profiles":[],"logins":0},
                     {"day":"2026-12-01","profiles":[{"uuid":"p-ja"}],"lessons":1},
                     {"day":"2026-12-02","profiles":[{"uuid":"p-ja"}],"logins":1,"lessons":1,"reviews":{"right":38,"wrong":4,"total":42}}]}"""
            .formatted(ZERO, BUSY);
    private static final String ONE = """
            {"profile":{"uuid":"p-de","template":"GERMAN","name":"Deutsch"},"from":"2026-11-30","to":"2026-12-02","loginStreak":3,
             "totals":{"logins":3,"lessons":1},"days":[{"day":"2026-11-30","logins":1},{"day":"2026-12-01","logins":1,"lessons":1},{"day":"2026-12-02","logins":1}]}""";

    private final HttpServer server;
    private final List<String> requests = new CopyOnWriteArrayList<>();
    /** Whether today had nothing. */
    volatile boolean idle;

    FakeLingo() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/v1/", this::handle);
        server.start();
    }

    /** The address of the fake, without {@code /api/v1}, as a user types it. */
    String url() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    List<String> requests() {
        return requests;
    }

    private void handle(HttpExchange exchange) throws IOException {
        String path = exchange.getRequestURI().getPath().substring("/api/v1/".length());
        String query = exchange.getRequestURI().getQuery();
        requests.add(exchange.getRequestMethod() + " " + (query == null ? path : path + "?" + query));
        if (!("Bearer " + KEY).equals(exchange.getRequestHeaders().getFirst("Authorization"))) {
            answer(exchange, 401, "{\"error\":\"No valid key\"}");
            return;
        }
        switch (path) {
            case "languages" -> answer(exchange, 200, PROFILES);
            case "usage" -> answer(exchange, 200, "days=1".equals(query) ? idle ? IDLE : TODAY : WEEK);
            case "languages/p-de/usage" -> answer(exchange, 200, ONE);
            default -> answer(exchange, 404, "{\"error\":\"Not found\"}");
        }
    }

    private static void answer(HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }

    @Override
    public void close() {
        server.stop(0);
    }
}
