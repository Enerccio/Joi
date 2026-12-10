package com.github.enerccio.joi.node;

import com.github.enerccio.joi.protocol.node.FileOffer;
import com.github.enerccio.joi.protocol.node.ToolCall;
import com.github.enerccio.joi.protocol.node.ToolResult;
import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Her offers of files: shown at once and answered, nothing downloaded until the user saves it, with the node's own credentials. */
class FileOffersTest {

    @TempDir
    Path dir;

    private static ToolCall call(FileOffer offer) {
        return new ToolCall("c1", FileOffers.TOOL, new Gson().toJsonTree(offer).getAsJsonObject(), "t1", 60);
    }

    private static FileOffer offer(String path) {
        return new FileOffer("abc", "../study.pdf", 2_500_000, "application/pdf", path, "2026-12-11T10:00:00Z", "The study");
    }

    @Test
    void anOfferIsShownAndAnsweredAtOnceAndTheUserMayTurnThemOff() throws Exception {
        List<FileOffer> shown = new ArrayList<>();
        NodeSettings settings = new NodeSettings(dir);
        FileOffers offers = new FileOffers(settings, shown::add);
        NodeTools tools = new NodeTools(offers);
        assertThat(offers.on()).isTrue();
        assertThat(tools.manifest().tools()).extracting(t -> t.name()).containsExactly("offer_file");

        ToolResult result = offers.run(call(offer("/api/v1/jois/j1/offers/abc")));
        assertThat(result.ok()).isTrue();
        assertThat(result.content()).contains("study.pdf").contains("2.4 MB");
        assertThat(shown).hasSize(1);
        // a name never leads out of the folder the user chose
        assertThat(FileOffers.safeName(shown.getFirst().name())).isEqualTo("_study.pdf");
        // anything but an address of the API is refused
        assertThat(offers.run(call(offer("https://elsewhere.example/x"))).error()).isEqualTo("bad_arguments");
        assertThat(offers.run(new ToolCall("c2", FileOffers.TOOL, new JsonObject(), "t1", 60)).error()).isEqualTo("bad_arguments");

        offers.setOn(false);
        assertThat(new FileOffers(new NodeSettings(dir), shown::add).on()).isFalse();
        assertThat(tools.manifest().tools()).isEmpty();
        assertThat(offers.run(call(offer("/api/v1/jois/j1/offers/abc"))).error()).isEqualTo("denied");
    }

    @Test
    void theFileIsDownloadedWithTheNodesCredentialsIntoWhereTheUserChose() throws Exception {
        byte[] content = new byte[300_000];
        new java.util.Random(7).nextBytes(content);
        List<String> calls = new CopyOnWriteArrayList<>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            calls.add(exchange.getRequestURI().getPath() + " " + exchange.getRequestHeaders().getFirst("Authorization"));
            boolean known = exchange.getRequestURI().getPath().endsWith("/abc");
            byte[] body = known ? content : "{\"code\":\"not_found\",\"message\":\"No such offer\"}".getBytes();
            exchange.sendResponseHeaders(known ? 200 : 404, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
        try {
            NodeSettings settings = new NodeSettings(dir.resolve("home"));
            String url = "http://127.0.0.1:" + server.getAddress().getPort();
            settings.node().server = url;
            settings.credentials().token = "secret-token";
            ServerClient client = new ServerClient(url, settings);
            Path target = dir.resolve("saved/study.pdf");
            client.offeredFile(offer("/api/v1/jois/j1/offers/abc"), target, null);
            assertThat(Files.readAllBytes(target)).isEqualTo(content);
            assertThat(calls.getFirst()).isEqualTo("/api/v1/jois/j1/offers/abc Bearer secret-token");
            // nothing left behind
            try (var left = Files.list(target.getParent())) {
                assertThat(left).containsExactly(target);
            }
            assertThatThrownBy(() -> client.offeredFile(offer("/api/v1/jois/j1/offers/gone"), dir.resolve("gone.pdf"), null))
                    .hasMessageContaining("No such offer");
            assertThatThrownBy(() -> client.offeredFile(offer("/api/v1/../me"), dir.resolve("x"), null)).hasMessageContaining("Not an address");
        } finally {
            server.stop(0);
        }
    }
}
