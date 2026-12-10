package com.github.enerccio.joi.domain.web;

import java.io.IOException;
import java.util.List;
import java.util.Map;

/** {@link FakeWeb} for the tests of other packages: it is package-private there. */
public final class FakeWebSupport {

    private FakeWebSupport() {
    }

    /** What it answers. */
    public record Answer(int status, String contentType, String body) {
    }

    /** A running fake server. */
    public static class Web implements AutoCloseable {
        private final FakeWeb web;
        public final List<String> seen;

        Web(FakeWeb web) {
            this.web = web;
            this.seen = web == null ? null : new java.util.AbstractList<>() {
                @Override
                public String get(int index) {
                    return web.seen.get(index).uri();
                }

                @Override
                public int size() {
                    return web.seen.size();
                }
            };
        }

        public String url() {
            return web.url();
        }

        /** The addresses asked for. */
        public List<String> requests() {
            return seen;
        }

        /** What the last request was: its method, address and body. */
        public Last last() {
            FakeWeb.Seen seen = web.last();
            return new Last(seen.method(), seen.uri(), seen.body());
        }

        @Override
        public void close() {
            web.close();
        }
    }

    public record Last(String method, String uri, String body) {
    }

    public static Answer json(String body) {
        return new Answer(200, "application/json", body);
    }

    public static Answer html(String body) {
        return new Answer(200, "text/html; charset=utf-8", body);
    }

    public static Answer status(int status, String body) {
        return new Answer(status, "application/json", body);
    }

    public static Web start(Answer answer) throws IOException {
        return new Web(new FakeWeb(FakeWeb.Reply.status(answer.status(), answer.contentType(), answer.body())));
    }

    /** A server that answers every GET with these bytes (a PDF, a file), its type and, when given, its Content-Disposition. */
    public static Web startFile(String contentType, byte[] body, String disposition) throws IOException {
        com.sun.net.httpserver.HttpServer server = com.sun.net.httpserver.HttpServer.create(new java.net.InetSocketAddress("127.0.0.1", 0), 0);
        List<String> seen = new java.util.concurrent.CopyOnWriteArrayList<>();
        server.createContext("/", exchange -> {
            seen.add(exchange.getRequestURI().toString());
            exchange.getResponseHeaders().add("Content-Type", contentType);
            if (disposition != null) {
                exchange.getResponseHeaders().add("Content-Disposition", disposition);
            }
            exchange.sendResponseHeaders(200, body.length);
            try (var out = exchange.getResponseBody()) {
                out.write(body);
            }
        });
        server.start();
        return new Web(null) {
            @Override
            public String url() {
                return "http://127.0.0.1:" + server.getAddress().getPort();
            }

            @Override
            public List<String> requests() {
                return seen;
            }

            @Override
            public void close() {
                server.stop(0);
            }
        };
    }

    /** A PDF of these pages, each with its text, made with PDFBox (Helvetica). */
    public static byte[] pdf(String... pages) throws IOException {
        try (org.apache.pdfbox.pdmodel.PDDocument document = new org.apache.pdfbox.pdmodel.PDDocument();
             java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream()) {
            var font = new org.apache.pdfbox.pdmodel.font.PDType1Font(org.apache.pdfbox.pdmodel.font.Standard14Fonts.FontName.HELVETICA);
            for (String text : pages) {
                org.apache.pdfbox.pdmodel.PDPage page = new org.apache.pdfbox.pdmodel.PDPage();
                document.addPage(page);
                try (var content = new org.apache.pdfbox.pdmodel.PDPageContentStream(document, page)) {
                    content.beginText();
                    content.setFont(font, 12);
                    content.newLineAtOffset(72, 700);
                    content.showText(text);
                    content.endText();
                }
            }
            document.save(out);
            return out.toByteArray();
        }
    }
}
