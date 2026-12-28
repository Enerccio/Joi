package com.github.enerccio.joi.extensions.nomd;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import org.apache.commons.lang3.StringUtils;

import java.io.File;
import java.io.FilterOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalDate;
import java.util.Base64;
import java.util.List;

/**
 * nomd's HTTP API ({@code /api/v1}, nomd's {@code nomd-protocol/openapi.yaml}), as the user's key sees it: foods ({@code foods},
 * {@code foods/search}, {@code foods/barcode/<code>}, {@code foods/<id>}), recipes ({@code recipes}), the diary ({@code days/<day>},
 * {@code days/<day>/entries}, {@code entries/<id>}), the catalog, and nomd's model ({@code assistant/log}: a meal from words and photos,
 * a proposal that logs nothing; {@code assistant/foods}: foods from label photos, created). A key made in nomd's settings (or a device's
 * token) with the scope {@code read} reads; everything else needs {@code write}.
 */
public final class NomdClient {

    private final String base;
    private final String key;
    private final HttpClient http;

    /**
     * @param url the address of nomd, with or without {@code /api/v1}
     * @param key a key made in nomd's settings (read, and write for anything that changes)
     */
    public NomdClient(String url, String key) {
        this(url, key, HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).followRedirects(HttpClient.Redirect.NORMAL).build());
    }

    NomdClient(String url, String key, HttpClient http) {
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
            throw new IllegalArgumentException("No address of nomd");
        }
        URI uri = URI.create(address);
        if (uri.getScheme() == null || !(uri.getScheme().equalsIgnoreCase("http") || uri.getScheme().equalsIgnoreCase("https"))) {
            throw new IllegalArgumentException("The address of nomd is http:// or https://: " + address);
        }
        address = StringUtils.removeEnd(address, "/");
        return address.endsWith("/api/v1") ? address : address + "/api/v1";
    }

    // --- foods -----------------------------------------------------------------------------------------------------------

    /** The user's foods and the databases' with the words. */
    public JsonArray search(String words, int limit) throws NomdException {
        return array(get("foods/search?q=" + encode(words) + "&limit=" + limit));
    }

    /** The user's own foods of a kind (food, recipe, supplement; null: all). */
    public JsonArray ownFoods(String kind) throws NomdException {
        return array(get("foods" + (kind == null ? "" : "?kind=" + encode(kind))));
    }

    /** The foods with a barcode. */
    public JsonArray barcode(String code) throws NomdException {
        return array(get("foods/barcode/" + encode(code)));
    }

    /** A food whole: every value per 100 g, a recipe's ingredients. */
    public JsonObject food(String id) throws NomdException {
        return object(get("foods/" + encode(id)), "food");
    }

    /** Creates a food or a supplement of the user's ({@code FoodInput}). */
    public JsonObject createFood(JsonObject food) throws NomdException {
        return object(send("POST", "foods", food), "food");
    }

    /** Changes a food of the user's: the fields given, the others kept. */
    public JsonObject changeFood(String id, JsonObject food) throws NomdException {
        return object(send("PUT", "foods/" + encode(id), food), "food");
    }

    /** Moves a food of the user's (a recipe too) to nomd's trash. */
    public void deleteFood(String id) throws NomdException {
        send("DELETE", "foods/" + encode(id), null);
    }

    /** Creates a recipe ({@code RecipeInput}). */
    public JsonObject createRecipe(JsonObject recipe) throws NomdException {
        return object(send("POST", "recipes", recipe), "recipe");
    }

    /** Changes a recipe: the fields given, the others kept (ingredients sent replace them all). */
    public JsonObject changeRecipe(String id, JsonObject recipe) throws NomdException {
        return object(send("PUT", "recipes/" + encode(id), recipe), "recipe");
    }

    /**
     * The uuid of the key this client calls with ({@code GET /me} → {@code key.uuid}): what nomd's webhook events of its changes carry as
     * {@code actor.key}. Null when nomd does not say.
     */
    public String keyId() throws NomdException {
        JsonObject key = object(get("me"), "me").getAsJsonObject("key");
        return key == null ? null : StringUtils.trimToNull(text(key, "uuid"));
    }

    /** The nutrients (codes, names, units), the meal groups and the other names of nomd. */
    public JsonObject catalog() throws NomdException {
        return object(get("catalog"), "catalog");
    }

    // --- the diary -------------------------------------------------------------------------------------------------------

    /** A day of the diary: entries, exercise, measurements, totals, the budget; {@code today} is the user's today in nomd. */
    public JsonObject day(LocalDate day) throws NomdException {
        return object(get("days/" + day), "day");
    }

    /** The user's today as nomd counts it (its day may start later than midnight). */
    public LocalDate today() throws NomdException {
        String today = text(day(LocalDate.now()), "today");
        try {
            return today == null ? LocalDate.now() : LocalDate.parse(today);
        } catch (RuntimeException e) {
            return LocalDate.now();
        }
    }

    /** Logs a food on a day ({@code EntryInput}). */
    public JsonObject addEntry(LocalDate day, JsonObject entry) throws NomdException {
        return object(send("POST", "days/" + day + "/entries", entry), "entry");
    }

    /** Changes an entry ({@code EntryChange}). */
    public JsonObject changeEntry(String id, JsonObject change) throws NomdException {
        return object(send("PUT", "entries/" + encode(id), change), "entry");
    }

    /** Marks a planned entry eaten (at the time now when its day is today). */
    public JsonObject markEaten(String id) throws NomdException {
        return object(send("POST", "entries/" + encode(id) + "/eaten", new JsonObject()), "entry");
    }

    /** Changes a day ({@code DayChange}: its water, note, finishing it). */
    public JsonObject changeDay(LocalDate day, JsonObject change) throws NomdException {
        return object(send("PUT", "days/" + day, change), "day");
    }

    /** Removes an entry. */
    public void removeEntry(String id) throws NomdException {
        send("DELETE", "entries/" + encode(id), null);
    }

    // --- nomd's model ----------------------------------------------------------------------------------------------------

    /**
     * nomd's model reads a meal from the words and the photos: its answer, its proposal (entries with nomd's foods, logged by nobody yet)
     * and the foods it created ({@code LogAnswer}).
     */
    public JsonObject proposeMeal(LocalDate day, String mealGroup, String text, List<File> photos) throws NomdException {
        JsonObject fields = new JsonObject();
        fields.addProperty("day", day.toString());
        if (StringUtils.isNotBlank(mealGroup)) {
            fields.addProperty("mealGroup", mealGroup);
        }
        return object(sendMessage("assistant/log", fields, text, photos), "answer");
    }

    /** nomd's model reads labels in the photos and finds or creates their foods ({@code FoodsAnswer}). */
    public JsonObject foodsFromLabels(String text, List<File> photos) throws NomdException {
        return object(sendMessage("assistant/foods", new JsonObject(), text, photos), "answer");
    }

    /**
     * Posts the fields with one message of the user (the text and the JPEGs in base64). The body is written to a temporary file, the
     * photos streamed into it through the encoder, and sent from there: a photo is never held whole in memory.
     */
    private JsonElement sendMessage(String path, JsonObject fields, String text, List<File> photos) throws NomdException {
        Path body = null;
        try {
            body = Files.createTempFile("joi-nomd-", ".json");
            try (OutputStream out = Files.newOutputStream(body)) {
                String head = fields.toString();
                write(out, head.substring(0, head.length() - 1) + (fields.isEmpty() ? "" : ",") + "\"messages\":[{\"role\":\"user\",\"text\":"
                        + new JsonPrimitive(StringUtils.defaultString(text)) + ",\"images\":[");
                for (int i = 0; i < photos.size(); i++) {
                    write(out, (i == 0 ? "" : ",") + "\"");
                    try (OutputStream encoder = Base64.getEncoder().wrap(new FilterOutputStream(out) {
                        @Override
                        public void write(byte[] b, int off, int len) throws IOException {
                            out.write(b, off, len);
                        }

                        @Override
                        public void close() throws IOException {
                            // the encoder writes its last bytes; the body goes on
                            flush();
                        }
                    })) {
                        Files.copy(photos.get(i).toPath(), encoder);
                    }
                    write(out, "\"");
                }
                write(out, "]}]}");
            }
            return exchange("POST", path, HttpRequest.BodyPublishers.ofFile(body));
        } catch (IOException e) {
            throw new NomdException("The photos could not be read: " + StringUtils.defaultIfBlank(e.getMessage(), e.getClass().getSimpleName()), e);
        } finally {
            if (body != null) {
                try {
                    Files.deleteIfExists(body);
                } catch (IOException ignored) {
                    // a temporary file
                }
            }
        }
    }

    private static void write(OutputStream out, String text) throws IOException {
        out.write(text.getBytes(StandardCharsets.UTF_8));
    }

    // ----------------------------------------------------------------------------------------------------------------

    private JsonElement get(String path) throws NomdException {
        return send("GET", path, (JsonObject) null);
    }

    private JsonElement send(String method, String path, JsonObject body) throws NomdException {
        return exchange(method, path, body == null ? null : HttpRequest.BodyPublishers.ofString(body.toString(), StandardCharsets.UTF_8));
    }

    private JsonElement exchange(String method, String path, HttpRequest.BodyPublisher body) throws NomdException {
        // nomd's model may take minutes over photos
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(base + "/" + path))
                .timeout(Duration.ofSeconds(path.startsWith("assistant/") ? 300 : 60))
                .header("Authorization", "Bearer " + key).header("Accept", "application/json");
        if (body == null) {
            builder.method(method, HttpRequest.BodyPublishers.noBody());
        } else {
            builder.header("Content-Type", "application/json").method(method, body);
        }
        boolean writes = !method.equals("GET");
        HttpResponse<String> response;
        try {
            response = http.send(builder.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new NomdException("nomd could not be reached at " + base + ": " + StringUtils.defaultIfBlank(e.getMessage(),
                    e.getClass().getSimpleName()), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new NomdException("Interrupted", e);
        }
        int status = response.statusCode();
        JsonElement json = parse(response.body());
        if (status >= 200 && status < 300) {
            return json;
        }
        String error = json.isJsonObject() ? text(json.getAsJsonObject(), "error") : null;
        throw new NomdException(status, switch (status) {
            case 401 -> "nomd does not take the key (401): make a new one in nomd's settings (API keys)";
            case 403 -> "nomd refused (403)" + (error == null ? "" : ": " + error) + (writes
                    ? ". Changing needs a key with the scope write; a shared food of nomd's databases cannot be changed (duplicate it)"
                    : "");
            case 404 -> "nomd has no such thing (404)" + (error == null ? "" : ": " + error);
            case 409 -> "nomd cannot do it now (409)" + (error == null ? "" : ": " + error);
            default -> "nomd answered " + status + (error == null ? "" : ": " + error);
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

    private static JsonArray array(JsonElement element) {
        return element.isJsonArray() ? element.getAsJsonArray() : new JsonArray();
    }

    private static JsonObject object(JsonElement element, String what) throws NomdException {
        if (!element.isJsonObject()) {
            throw new NomdException(0, "nomd answered with no " + what);
        }
        return element.getAsJsonObject();
    }

    static String text(JsonObject object, String name) {
        JsonElement value = object == null ? null : object.get(name);
        return value == null || value.isJsonNull() || !value.isJsonPrimitive() ? null : value.getAsString();
    }

    private static String encode(String part) {
        return URLEncoder.encode(StringUtils.defaultString(part), StandardCharsets.UTF_8).replace("+", "%20");
    }
}
