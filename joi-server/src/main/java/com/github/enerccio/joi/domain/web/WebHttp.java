package com.github.enerccio.joi.domain.web;

import com.github.enerccio.llm.commons.domain.security.OutboundAddressGuard;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.apache.commons.lang3.StringUtils;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.Authenticator;
import java.net.InetSocketAddress;
import java.net.PasswordAuthentication;
import java.net.ProxySelector;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;
import java.util.stream.Collectors;

/**
 * What a search or a page is fetched with: one client with the proxy (an HTTP(S) one, with a user and a password when it
 * asks), the timeout and what the requests say they are. A status that is not 2xx is a {@link WebException} with a short
 * message; a body is read up to a limit, so a page that never ends cannot fill the memory. Redirects of a GET are
 * followed here, by hand, so each address can be checked ({@code allowed}).
 */
public final class WebHttp {

    static {
        // the JDK will not send a proxy's password on a CONNECT (an HTTPS request through an HTTP proxy) unless asked to
        if (System.getProperty("jdk.http.auth.tunneling.disabledSchemes") == null) {
            System.setProperty("jdk.http.auth.tunneling.disabledSchemes", "");
        }
    }

    public static final String USER_AGENT = "Mozilla/5.0 (compatible; Joi/1.0; +https://github.com/Enerccio/joi)";
    /** The most of a body that is read, in bytes. */
    public static final int MAX_BODY = 4 * 1024 * 1024;
    private static final int REDIRECTS = 5;

    /** What was answered. */
    public record Response(int status, String body, URI uri, String contentType) {
    }

    private final HttpClient client;
    private final Duration timeout;
    private final String userAgent;

    /**
     * @param proxy     {@code http://host:port} (or https), blank for none
     * @param proxyAuth {@code user:password} for the proxy, blank for none
     */
    public WebHttp(String proxy, String proxyAuth, int timeoutSeconds, String userAgent) throws WebException {
        this(proxy, proxyAuth, timeoutSeconds, userAgent, false);
    }

    /**
     * @param publicOnly refuse the server's own network (localhost, private addresses): with a proxy, a proxy on it (the
     *                   proxy looks the rest up); without one, every address the client connects to, redirects included,
     *                   looked up once and connected to as checked ({@link OutboundAddressGuard#publicOnly}), so a name whose
     *                   DNS answer changes after a check does not reach it
     */
    public WebHttp(String proxy, String proxyAuth, int timeoutSeconds, String userAgent, boolean publicOnly) throws WebException {
        this.timeout = Duration.ofSeconds(timeoutSeconds);
        this.userAgent = StringUtils.defaultIfBlank(userAgent, USER_AGENT);
        HttpClient.Builder builder = HttpClient.newBuilder().connectTimeout(timeout).followRedirects(HttpClient.Redirect.NEVER);
        if (StringUtils.isNotBlank(proxy)) {
            URI uri;
            try {
                uri = URI.create(proxy.strip());
            } catch (IllegalArgumentException e) {
                throw new WebException("The proxy is not an address: " + proxy.strip());
            }
            String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
            if (uri.getHost() == null || !(scheme.equals("http") || scheme.equals("https"))) {
                throw new WebException("The proxy has to be http://host:port (an HTTP proxy)");
            }
            if (publicOnly) {
                try {
                    OutboundAddressGuard.DEFAULT.resolvePublic(uri.getHost());
                } catch (OutboundAddressGuard.RefusedAddressException e) {
                    throw new WebException(refused(e), e);
                }
            }
            builder.proxy(ProxySelector.of(new InetSocketAddress(uri.getHost(), uri.getPort() > 0 ? uri.getPort() : 8080)));
            if (StringUtils.isNotBlank(proxyAuth) && proxyAuth.contains(":")) {
                String user = StringUtils.substringBefore(proxyAuth, ":");
                char[] password = StringUtils.substringAfter(proxyAuth, ":").toCharArray();
                builder.authenticator(new Authenticator() {
                    @Override
                    protected PasswordAuthentication getPasswordAuthentication() {
                        return getRequestorType() == RequestorType.PROXY ? new PasswordAuthentication(user, password) : null;
                    }
                });
            }
        } else if (publicOnly) {
            OutboundAddressGuard.DEFAULT.publicOnly(builder);
        }
        this.client = builder.build();
    }

    /** The message of a refused address: the host, never the path. */
    static String refused(OutboundAddressGuard.RefusedAddressException e) {
        return e.getMessage().startsWith("Unknown host") ? e.getMessage()
                : "The address " + e.getHost() + " is on the server's own network, which the administrator does not allow here";
    }

    /** A GET; redirects are followed (up to 5) while {@code allowed} accepts where they lead. */
    public Response get(URI uri, Map<String, String> headers, Consumer<URI> allowed) throws WebException {
        URI current = uri;
        for (int hop = 0; hop <= REDIRECTS; hop++) {
            if (allowed != null) {
                allowed.accept(current);
            }
            Sent sent = send(request(current, headers).GET().build(), true);
            if (sent.location() != null) {
                current = current.resolve(sent.location());
                continue;
            }
            return sent.response();
        }
        throw new WebException("Too many redirects from " + uri.getHost());
    }

    /** A file downloaded: where it came from at last, its type and its name as the server gave them, and its size. */
    public record Download(URI uri, String contentType, String fileName, long size) {
    }

    /**
     * A GET whose body goes into a file, streamed, never into memory; redirects are followed (up to 5) while {@code allowed}
     * accepts where they lead.
     *
     * @param maxBytes the most that is taken: a larger body is refused, as is a {@code Content-Length} over it
     */
    public Download download(URI uri, Map<String, String> headers, Consumer<URI> allowed, java.nio.file.Path target, long maxBytes)
            throws WebException {
        URI current = uri;
        for (int hop = 0; hop <= REDIRECTS; hop++) {
            if (allowed != null) {
                allowed.accept(current);
            }
            HttpRequest request = request(current, headers).GET().build();
            HttpResponse<InputStream> answer = exchange(request);
            int status = answer.statusCode();
            String location = answer.headers().firstValue("Location").orElse(null);
            String type = answer.headers().firstValue("Content-Type").orElse("");
            try (InputStream in = answer.body()) {
                if (status / 100 == 3 && location != null) {
                    current = current.resolve(location);
                    continue;
                }
                if (status / 100 != 2) {
                    throw new WebException(current.getHost() + " answered " + status + errorText(read(in, charset(type))), status, null);
                }
                long length = answer.headers().firstValueAsLong("Content-Length").orElse(-1);
                if (length > maxBytes) {
                    throw new WebException("The file is " + length + " bytes, more than the limit of " + maxBytes + " bytes");
                }
                long size = 0;
                try (java.io.OutputStream out = java.nio.file.Files.newOutputStream(target)) {
                    byte[] buffer = new byte[64 * 1024];
                    int count;
                    while ((count = in.read(buffer)) > 0) {
                        size += count;
                        if (size > maxBytes) {
                            throw new WebException("The file is more than the limit of " + maxBytes + " bytes");
                        }
                        out.write(buffer, 0, count);
                    }
                }
                return new Download(current, type, fileName(answer.headers().firstValue("Content-Disposition").orElse(null), current), size);
            } catch (IOException e) {
                throw new WebException("Could not read the answer of " + current.getHost() + ": " + e.getMessage(), e);
            }
        }
        throw new WebException("Too many redirects from " + uri.getHost());
    }

    /** The name of the file: {@code filename=} of the Content-Disposition, else the last name of the address' path. */
    static String fileName(String disposition, URI uri) {
        if (disposition != null) {
            java.util.regex.Matcher star = java.util.regex.Pattern.compile("filename\\*=(?:UTF-8'')?([^;]+)", java.util.regex.Pattern.CASE_INSENSITIVE)
                    .matcher(disposition);
            if (star.find()) {
                return clean(java.net.URLDecoder.decode(star.group(1).strip().replace("\"", ""), StandardCharsets.UTF_8));
            }
            java.util.regex.Matcher plain = java.util.regex.Pattern.compile("filename=\"?([^\";]+)\"?", java.util.regex.Pattern.CASE_INSENSITIVE)
                    .matcher(disposition);
            if (plain.find()) {
                return clean(plain.group(1));
            }
        }
        String path = uri.getPath() == null ? "" : uri.getPath();
        return clean(path.substring(path.lastIndexOf('/') + 1));
    }

    /** A name without folders or characters a file name can't have; null for none. */
    private static String clean(String name) {
        String last = StringUtils.substringAfterLast("/" + StringUtils.defaultString(name).replace('\\', '/'), "/");
        String cleaned = last.replaceAll("[\\p{Cntrl}:*?\"<>|]", "_").strip();
        return cleaned.isEmpty() || cleaned.equals(".") || cleaned.equals("..") ? null : StringUtils.abbreviate(cleaned, 120);
    }

    /** A POST of JSON. */
    public Response postJson(URI uri, String json, Map<String, String> headers) throws WebException {
        Map<String, String> all = new LinkedHashMap<>(headers == null ? Map.of() : headers);
        all.put("Content-Type", "application/json");
        all.putIfAbsent("Accept", "application/json");
        return send(request(uri, all).POST(HttpRequest.BodyPublishers.ofString(json)).build(), false).response();
    }

    /** A POST of a form. */
    public Response postForm(URI uri, Map<String, String> form, Map<String, String> headers) throws WebException {
        Map<String, String> all = new LinkedHashMap<>(headers == null ? Map.of() : headers);
        all.put("Content-Type", "application/x-www-form-urlencoded");
        String body = form.entrySet().stream().map(e -> encode(e.getKey()) + "=" + encode(e.getValue())).collect(Collectors.joining("&"));
        return send(request(uri, all).POST(HttpRequest.BodyPublishers.ofString(body)).build(), false).response();
    }

    public static String encode(String value) {
        return URLEncoder.encode(value == null ? "" : value, StandardCharsets.UTF_8);
    }

    private HttpRequest.Builder request(URI uri, Map<String, String> headers) {
        HttpRequest.Builder builder = HttpRequest.newBuilder(uri).timeout(timeout).header("User-Agent", userAgent);
        if (headers != null) {
            headers.forEach(builder::header);
        }
        return builder;
    }

    /** The answer, and where it sends the client on (a redirect), null otherwise. */
    private record Sent(Response response, String location) {
    }

    private Sent send(HttpRequest request, boolean redirects) throws WebException {
        HttpResponse<InputStream> answer = exchange(request);
        String type = answer.headers().firstValue("Content-Type").orElse("");
        String body;
        try (InputStream in = answer.body()) {
            body = read(in, charset(type));
        } catch (IOException e) {
            throw new WebException("Could not read the answer of " + request.uri().getHost() + ": " + e.getMessage(), e);
        }
        int status = answer.statusCode();
        String location = answer.headers().firstValue("Location").orElse(null);
        if (redirects && status / 100 == 3 && location != null) {
            return new Sent(new Response(status, "", request.uri(), type), location);
        }
        if (status / 100 != 2) {
            throw new WebException(request.uri().getHost() + " answered " + status + errorText(body), status, null);
        }
        return new Sent(new Response(status, body, request.uri(), type), null);
    }

    /** Sends the request; the answer with its body still to read. */
    private HttpResponse<InputStream> exchange(HttpRequest request) throws WebException {
        try {
            return client.send(request, HttpResponse.BodyHandlers.ofInputStream());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new WebException("Stopped while waiting for " + request.uri().getHost(), e);
        } catch (IOException | RuntimeException e) {
            // the public-only client refuses an address of the server's network from send itself
            OutboundAddressGuard.RefusedAddressException refusal = OutboundAddressGuard.refusal(e);
            if (refusal != null) {
                throw new WebException(refused(refusal), e);
            }
            if (e instanceof RuntimeException runtime) {
                throw runtime;
            }
            throw new WebException("Could not reach " + request.uri().getHost() + ": " + StringUtils.defaultIfBlank(e.getMessage(), e.getClass().getSimpleName()), e);
        }
    }

    private static String read(InputStream in, Charset charset) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int total = 0;
        int count;
        while ((count = in.read(buffer)) > 0 && total < MAX_BODY) {
            int take = Math.min(count, MAX_BODY - total);
            out.write(buffer, 0, take);
            total += take;
        }
        return out.toString(charset);
    }

    private static Charset charset(String contentType) {
        String name = StringUtils.substringAfter(contentType.toLowerCase(Locale.ROOT), "charset=");
        name = StringUtils.substringBefore(name, ";").strip().replace("\"", "");
        try {
            return name.isEmpty() ? StandardCharsets.UTF_8 : Charset.forName(name);
        } catch (RuntimeException e) {
            return StandardCharsets.UTF_8;
        }
    }

    /**
     * What the other side said was wrong, short: the first of {@code error.message}, {@code detail.error}, {@code error}
     * and {@code message} of a JSON body, else the start of the text. Empty for no body. The providers' own formats are
     * not relied on; this only makes a good message of the ones that have a common shape.
     */
    static String errorText(String body) {
        if (StringUtils.isBlank(body)) {
            return "";
        }
        String found = null;
        try {
            JsonElement parsed = JsonParser.parseString(body);
            if (parsed.isJsonObject()) {
                JsonObject object = parsed.getAsJsonObject();
                found = first(object, "error", "message");
                if (found == null) {
                    found = first(object, "detail", "error");
                }
                if (found == null) {
                    found = text(object.get("error"));
                }
                if (found == null) {
                    found = text(object.get("message"));
                }
                if (found == null) {
                    found = text(object.get("detail"));
                }
            }
        } catch (RuntimeException e) {
            // not JSON: the text itself
        }
        if (found == null) {
            found = body.contains("<") ? null : StringUtils.normalizeSpace(body);
        }
        return found == null ? "" : ": " + StringUtils.abbreviate(StringUtils.normalizeSpace(found), 200);
    }

    private static String first(JsonObject object, String outer, String inner) {
        JsonElement value = object.get(outer);
        return value != null && value.isJsonObject() ? text(value.getAsJsonObject().get(inner)) : null;
    }

    private static String text(JsonElement element) {
        return element != null && element.isJsonPrimitive() ? element.getAsString() : null;
    }
}
