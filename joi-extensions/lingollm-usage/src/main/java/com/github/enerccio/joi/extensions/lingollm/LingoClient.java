package com.github.enerccio.joi.extensions.lingollm;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.apache.commons.lang3.StringUtils;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * LingoLLM's HTTP API ({@code /api/v1}, see LingoLLM's manual → HTTP API), as the user's key sees it: the language profiles
 * ({@code GET languages}) and what the learner did, day by day ({@code GET usage}, {@code GET languages/<uuid>/usage}). Only reads:
 * a key with the scope {@code READ} is enough.
 */
public final class LingoClient {

    /** The most days LingoLLM gives at once. */
    static final int MAX_DAYS = 366;

    /**
     * A language profile of the user.
     *
     * @param template the language it was made for ({@code JAPANESE}, {@code GERMAN}...)
     * @param level    the learner's CEFR level ({@code A1}...{@code C2}), null when not set
     * @param lastUsed the profile LingoLLM opens at login
     */
    public record Profile(String uuid, String template, String name, String level, String note, boolean lastUsed) {

        /** Its name, else its language. */
        public String label() {
            return StringUtils.isNotBlank(name) ? name.strip() : StringUtils.defaultIfBlank(template, uuid);
        }
    }

    private final String base;
    private final String key;
    private final HttpClient http;

    /**
     * @param url the address of LingoLLM, with or without {@code /api/v1}
     * @param key a key made in LingoLLM → Settings → API keys ({@code READ} is enough)
     */
    public LingoClient(String url, String key) {
        this(url, key, HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).followRedirects(HttpClient.Redirect.NORMAL).build());
    }

    LingoClient(String url, String key, HttpClient http) {
        this.base = apiBase(url);
        this.key = StringUtils.strip(key);
        this.http = http;
        if (StringUtils.isBlank(this.key)) {
            throw new IllegalArgumentException("No API key");
        }
    }

    /** The address of the API: the address given, with {@code /api/v1} added when it is not there. */
    static String apiBase(String url) {
        String address = StringUtils.strip(url);
        if (StringUtils.isBlank(address)) {
            throw new IllegalArgumentException("No address of LingoLLM");
        }
        URI uri = URI.create(address);
        if (uri.getScheme() == null || !(uri.getScheme().equalsIgnoreCase("http") || uri.getScheme().equalsIgnoreCase("https"))) {
            throw new IllegalArgumentException("The address of LingoLLM is http:// or https://: " + address);
        }
        address = StringUtils.removeEnd(address, "/");
        return address.endsWith("/api/v1") ? address : address + "/api/v1";
    }

    /** The user's language profiles. */
    public List<Profile> profiles() throws LingoException {
        JsonElement answer = get("languages");
        List<Profile> profiles = new ArrayList<>();
        if (answer.isJsonArray()) {
            for (JsonElement element : answer.getAsJsonArray()) {
                if (!element.isJsonObject()) {
                    continue;
                }
                JsonObject profile = element.getAsJsonObject();
                JsonElement last = profile.get("lastUsed");
                profiles.add(new Profile(text(profile, "uuid"), text(profile, "template"), text(profile, "name"), text(profile, "level"),
                        text(profile, "note"), last != null && last.isJsonPrimitive() && last.getAsBoolean()));
            }
        }
        return profiles;
    }

    /**
     * The profile the words name: its uuid, else its name or its language ({@code JAPANESE}, case does not matter), else the one whose
     * name or language contains them.
     */
    public Profile profile(String words) throws LingoException {
        String wanted = StringUtils.strip(words);
        if (StringUtils.isBlank(wanted)) {
            throw new LingoException(400, "Name the profile");
        }
        List<Profile> profiles = profiles();
        for (Profile profile : profiles) {
            if (wanted.equals(profile.uuid())) {
                return profile;
            }
        }
        List<Profile> named = profiles.stream().filter(p -> wanted.equalsIgnoreCase(StringUtils.strip(p.name()))
                || wanted.equalsIgnoreCase(p.template())).toList();
        if (named.size() == 1) {
            return named.getFirst();
        }
        List<Profile> containing = named.isEmpty() ? profiles.stream().filter(p -> StringUtils.containsIgnoreCase(p.name(), wanted)
                || StringUtils.containsIgnoreCase(p.template(), wanted)).toList() : named;
        if (containing.size() == 1) {
            return containing.getFirst();
        }
        String list = (containing.isEmpty() ? profiles : containing).stream().map(p -> p.label() + " (" + p.template() + ")")
                .reduce((a, b) -> a + "; " + b).orElse("none");
        throw new LingoException(404, (containing.isEmpty() ? "No profile \"" + wanted + "\". The profiles: "
                : "Several profiles match \"" + wanted + "\" (give its uuid): ") + list);
    }

    /** What the learner did in all the profiles, the last {@code days} days (today the last), as LingoLLM gives it. */
    public JsonObject usage(int days) throws LingoException {
        return object(get("usage?days=" + days(days)));
    }

    /** What the learner did in one profile, the last {@code days} days. */
    public JsonObject usage(String profileUuid, int days) throws LingoException {
        return object(get("languages/" + encode(profileUuid) + "/usage?days=" + days(days)));
    }

    private static int days(int days) {
        return Math.clamp(days, 1, MAX_DAYS);
    }

    private static JsonObject object(JsonElement element) throws LingoException {
        if (!element.isJsonObject()) {
            throw new LingoException(0, "LingoLLM answered with no usage");
        }
        return element.getAsJsonObject();
    }

    // ----------------------------------------------------------------------------------------------------------------

    private JsonElement get(String path) throws LingoException {
        HttpRequest request = HttpRequest.newBuilder(URI.create(base + "/" + path)).timeout(Duration.ofSeconds(60))
                .header("Authorization", "Bearer " + key).header("Accept", "application/json").GET().build();
        HttpResponse<String> response;
        try {
            response = http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new LingoException("LingoLLM could not be reached at " + base + ": " + StringUtils.defaultIfBlank(e.getMessage(),
                    e.getClass().getSimpleName()), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new LingoException("Interrupted", e);
        }
        int status = response.statusCode();
        JsonElement json = parse(response.body());
        if (status == 200) {
            return json;
        }
        String error = json.isJsonObject() ? text(json.getAsJsonObject(), "error") : null;
        throw new LingoException(status, switch (status) {
            case 401 -> "LingoLLM does not take the key (401): make a new one in LingoLLM → Settings → API keys";
            case 403 -> "The key may not do that (403)" + (error == null ? "" : ": " + error) + ". It needs the scope READ";
            case 404 -> "LingoLLM has no such thing (404)" + (error == null ? "" : ": " + error)
                    + ". An older LingoLLM may not have the usage calls yet";
            default -> "LingoLLM answered " + status + (error == null ? "" : ": " + error);
        });
    }

    private static JsonElement parse(String body) {
        if (StringUtils.isBlank(body)) {
            return new JsonObject();
        }
        try {
            return JsonParser.parseString(body);
        } catch (RuntimeException e) {
            return new JsonObject();
        }
    }

    static String text(JsonObject object, String name) {
        JsonElement value = object == null ? null : object.get(name);
        return value == null || value.isJsonNull() || !value.isJsonPrimitive() ? null : value.getAsString();
    }

    private static String encode(String part) {
        return URLEncoder.encode(StringUtils.defaultString(part), StandardCharsets.UTF_8).replace("+", "%20");
    }
}
