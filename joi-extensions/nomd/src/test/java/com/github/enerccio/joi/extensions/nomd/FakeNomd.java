package com.github.enerccio.joi.extensions.nomd;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * nomd's API as far as the extension uses it, on a port of localhost, with the JSON nomd gives (its {@code nomd-protocol} schemas): a few
 * foods (an egg and bread of the user's, oats of a database), the catalog, the diary of {@link #TODAY} and the day before, and its model
 * (a meal proposes two eggs; a label creates a protein bar). It takes {@link #KEY} (read and write) and {@link #READ_KEY} (read only: a
 * write is a 403). The photos posted to the model are decoded and kept, to compare with the files sent.
 */
final class FakeNomd implements AutoCloseable {

    static final String KEY = "nomd_test_key_rw";
    static final String READ_KEY = "nomd_test_key_ro";
    /** The uuids {@code GET /me} gives the two keys. */
    static final String KEY_ID = "11111111-aaaa-4aaa-8aaa-000000000001";
    static final String READ_KEY_ID = "22222222-bbbb-4bbb-8bbb-000000000002";
    /** The user's today in nomd. */
    static final String TODAY = "2026-12-04";

    private static final String CATALOG = """
            {"nutrients":[{"code":"energy","name":"Energy","unit":"kcal"},{"code":"protein","name":"Protein","unit":"g"},
              {"code":"carbs","name":"Carbs","unit":"g"},{"code":"fat","name":"Fat","unit":"g"},{"code":"sodium","name":"Sodium","unit":"mg"},
              {"code":"vitamin_c","name":"Vitamin C","unit":"mg"}],
             "mealGroups":[{"key":"breakfast","name":"Breakfast"},{"key":"lunch","name":"Lunch"},{"key":"dinner","name":"Dinner"},
              {"key":"snacks","name":"Snacks"}],"metrics":[],"portionsFirst":true,"sexes":[],"activityLevels":[],"bmrFormulas":[]}""";

    private final HttpServer server;
    private final List<String> requests = new CopyOnWriteArrayList<>();
    /** The bodies of the writes, {@code METHOD path body}. */
    final List<String> bodies = new CopyOnWriteArrayList<>();
    /** The photos posted to the model, decoded. */
    final List<byte[]> photos = new CopyOnWriteArrayList<>();
    final Map<String, JsonObject> foods = new LinkedHashMap<>();
    /** The entries by id. */
    final Map<String, JsonObject> entries = new LinkedHashMap<>();
    /** The water drunk by day, millilitres. */
    final Map<String, Double> water = new LinkedHashMap<>();
    /** The water in the food eaten by day (the totals' water nutrient), grams. */
    final Map<String, Double> foodWater = new LinkedHashMap<>();
    /** The cheat meal that concerns a day ({@code DayCheat}), as nomd would give it; set by the tests or by PUT cheat. */
    final Map<String, JsonObject> cheats = new LinkedHashMap<>();
    private int ids;

    FakeNomd() throws IOException {
        foods.put("f-egg", food("f-egg", "Egg", "food", true, 143, 12.6, 0.7, 9.5, "[{\"key\":\"large\",\"name\":\"1 large egg\",\"grams\":50}]"));
        foods.put("f-bread", food("f-bread", "Rye bread", "food", true, 259, 8.5, 48, 3.3, "[{\"key\":\"slice\",\"name\":\"1 slice\",\"grams\":32}]"));
        foods.put("usda:173904", food("usda:173904", "Oats", "food", false, 379, 13.2, 67.7, 6.5, "[]"));
        foods.get("usda:173904").addProperty("source", "usda");
        foods.get("f-egg").add("barcodes", JsonParser.parseString("[\"8590000000001\"]"));
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/v1/", this::handle);
        server.start();
    }

    private static JsonObject food(String id, String name, String kind, boolean own, double energy, double protein, double carbs, double fat,
                                   String portions) {
        JsonObject food = new JsonObject();
        food.addProperty("id", id);
        food.addProperty("name", name);
        food.addProperty("kind", kind);
        food.addProperty("own", own);
        food.addProperty("perUnit", false);
        food.addProperty("hasPhoto", false);
        food.addProperty("energy", energy);
        food.addProperty("protein", protein);
        food.addProperty("carbs", carbs);
        food.addProperty("fat", fat);
        food.add("portions", JsonParser.parseString(portions));
        food.add("barcodes", new JsonArray());
        food.add("nutrients", JsonParser.parseString("[{\"code\":\"energy\",\"value\":" + energy + "},{\"code\":\"protein\",\"value\":" + protein
                + "},{\"code\":\"carbs\",\"value\":" + carbs + "},{\"code\":\"fat\",\"value\":" + fat + "},{\"code\":\"vitamin_c\",\"value\":0.04}]"));
        return food;
    }

    /** The address of the fake, without {@code /api/v1}, as a user types it. */
    String url() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    List<String> requests() {
        return requests;
    }

    private void handle(HttpExchange exchange) throws IOException {
        try {
            route(exchange);
        } catch (RuntimeException e) {
            answer(exchange, 500, "{\"error\":\"" + e + "\"}");
        }
    }

    private synchronized void route(HttpExchange exchange) throws IOException {
        String path = exchange.getRequestURI().getPath().substring("/api/v1/".length());
        String query = exchange.getRequestURI().getRawQuery();
        String method = exchange.getRequestMethod();
        requests.add(method + " " + (query == null ? path : path + "?" + query));
        String auth = exchange.getRequestHeaders().getFirst("Authorization");
        boolean write = ("Bearer " + KEY).equals(auth);
        if (!write && !("Bearer " + READ_KEY).equals(auth)) {
            answer(exchange, 401, "{\"error\":\"No valid key\"}");
            return;
        }
        if (!method.equals("GET") && !write) {
            answer(exchange, 403, "{\"error\":\"The key does not have the scope write\"}");
            return;
        }
        String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        if (!body.isEmpty() && !path.startsWith("assistant/")) {
            bodies.add(method + " " + path + " " + body);
        }
        String[] parts = path.split("/");
        if (path.equals("me")) {
            answer(exchange, 200, "{\"login\":\"admin\",\"key\":{\"uuid\":\"" + (write ? KEY_ID : READ_KEY_ID) + "\",\"name\":\"Joi\",\"kind\":\"KEY\"}}");
        } else if (path.equals("catalog")) {
            answer(exchange, 200, CATALOG);
        } else if (path.equals("foods/search")) {
            String q = param(query, "q").toLowerCase(Locale.ROOT);
            JsonArray found = new JsonArray();
            foods.values().stream().filter(f -> f.get("name").getAsString().toLowerCase(Locale.ROOT).contains(q)).forEach(found::add);
            answer(exchange, 200, found.toString());
        } else if (path.equals("foods") && method.equals("GET")) {
            String kind = query == null ? null : param(query, "kind");
            JsonArray own = new JsonArray();
            foods.values().stream().filter(f -> f.get("own").getAsBoolean() && (kind == null || kind.equals(f.get("kind").getAsString())))
                    .forEach(own::add);
            answer(exchange, 200, own.toString());
        } else if (parts.length == 3 && parts[0].equals("foods") && parts[1].equals("barcode")) {
            JsonArray found = new JsonArray();
            foods.values().stream().filter(f -> f.getAsJsonArray("barcodes").contains(new com.google.gson.JsonPrimitive(parts[2]))).forEach(found::add);
            answer(exchange, 200, found.toString());
        } else if (path.equals("foods") && method.equals("POST")) {
            JsonObject given = JsonParser.parseString(body).getAsJsonObject();
            JsonObject food = food("f-" + (++ids), given.get("name").getAsString(), given.has("kind") ? given.get("kind").getAsString() : "food",
                    true, 0, 0, 0, 0, "[]");
            change(food, given);
            foods.put(food.get("id").getAsString(), food);
            answer(exchange, 200, food.toString());
        } else if (parts.length == 2 && parts[0].equals("foods")) {
            JsonObject food = foods.get(parts[1]);
            if (food == null) {
                answer(exchange, 404, "{\"error\":\"No such food\"}");
            } else if (method.equals("GET")) {
                answer(exchange, 200, food.toString());
            } else if (!food.get("own").getAsBoolean()) {
                answer(exchange, 403, "{\"error\":\"A shared food cannot be changed\"}");
            } else if (method.equals("PUT")) {
                change(food, JsonParser.parseString(body).getAsJsonObject());
                answer(exchange, 200, food.toString());
            } else {
                foods.remove(parts[1]);
                answer(exchange, 200, "{\"ok\":true}");
            }
        } else if (path.equals("recipes") || parts.length == 2 && parts[0].equals("recipes")) {
            JsonObject given = JsonParser.parseString(body).getAsJsonObject();
            JsonObject recipe = parts.length == 2 ? foods.get(parts[1]) : food("f-" + (++ids), given.get("name").getAsString(), "recipe", true,
                    0, 0, 0, 0, "[]");
            if (recipe == null) {
                answer(exchange, 404, "{\"error\":\"No such recipe\"}");
                return;
            }
            recipe(recipe, given);
            foods.put(recipe.get("id").getAsString(), recipe);
            answer(exchange, 200, recipe.toString());
        } else if (parts.length == 2 && parts[0].equals("days") && method.equals("PUT")) {
            JsonObject given = JsonParser.parseString(body).getAsJsonObject();
            if (given.has("waterAdd")) {
                water.merge(parts[1], given.get("waterAdd").getAsDouble(), (a, b) -> Math.max(0, a + b));
            }
            if (given.has("cheat")) {
                if (given.get("cheat").getAsBoolean()) {
                    cheats.put(parts[1], JsonParser.parseString("{\"on\":true,\"day\":\"" + parts[1] + "\",\"over\":0,\"perDay\":0,"
                            + "\"deficit\":0,\"repay\":0,\"remaining\":0}").getAsJsonObject());
                } else {
                    cheats.remove(parts[1]);
                }
            }
            if (given.has("cheatRepay")) {
                JsonObject cheat = cheats.get(parts[1]);
                if (cheat == null || cheat.get("on").getAsBoolean()) {
                    answer(exchange, 409, "{\"error\":\"No cheat meal before this day to repay\"}");
                    return;
                }
                cheat.addProperty("repay", given.get("cheatRepay").getAsDouble());
            }
            answer(exchange, 200, day(parts[1]).toString());
        } else if (parts.length == 2 && parts[0].equals("days")) {
            answer(exchange, 200, day(parts[1]).toString());
        } else if (parts.length == 3 && parts[0].equals("days") && parts[2].equals("entries")) {
            JsonObject given = JsonParser.parseString(body).getAsJsonObject();
            JsonObject food = foods.get(given.get("food").getAsString());
            if (food == null) {
                answer(exchange, 404, "{\"error\":\"No such food\"}");
                return;
            }
            JsonObject entry = new JsonObject();
            entry.addProperty("id", "e-" + (++ids));
            entry.addProperty("day", parts[1]);
            entry.add("food", food.deepCopy());
            entry(entry, given);
            // nomd plans what is logged on a day after the user's today
            if (given.has("planned") && given.get("planned").getAsBoolean() || parts[1].compareTo(TODAY) > 0) {
                entry.addProperty("planned", true);
            }
            entries.put(entry.get("id").getAsString(), entry);
            answer(exchange, 200, entry.toString());
        } else if (parts.length == 3 && parts[0].equals("entries") && parts[2].equals("eaten") && method.equals("POST")) {
            JsonObject entry = entries.get(parts[1]);
            if (entry == null) {
                answer(exchange, 404, "{\"error\":\"No such entry\"}");
                return;
            }
            if (entry.get("day").getAsString().compareTo(TODAY) <= 0) {
                entry.remove("planned");
                entry.addProperty("time", "12:30");
            }
            answer(exchange, 200, entry.toString());
        } else if (parts.length == 2 && parts[0].equals("entries")) {
            JsonObject entry = entries.get(parts[1]);
            if (entry == null) {
                answer(exchange, 404, "{\"error\":\"No such entry\"}");
            } else if (method.equals("PUT")) {
                JsonObject given = JsonParser.parseString(body).getAsJsonObject();
                entry(entry, given);
                if (given.has("planned") && entry.get("day").getAsString().compareTo(TODAY) <= 0) {
                    if (given.get("planned").getAsBoolean()) {
                        entry.addProperty("planned", true);
                    } else {
                        entry.remove("planned");
                    }
                }
                answer(exchange, 200, entry.toString());
            } else {
                entries.remove(parts[1]);
                answer(exchange, 200, "{\"ok\":true}");
            }
        } else if (path.equals("assistant/log") || path.equals("assistant/foods")) {
            JsonObject given = JsonParser.parseString(body).getAsJsonObject();
            JsonObject message = given.getAsJsonArray("messages").get(0).getAsJsonObject();
            for (JsonElement photo : message.getAsJsonArray("images")) {
                photos.add(Base64.getDecoder().decode(photo.getAsString()));
            }
            String without = given.deepCopy().toString();
            bodies.add(method + " " + path + " " + without.replaceAll("\"images\":\\[[^]]*]", "\"images\":" + message.getAsJsonArray("images").size()));
            if (path.equals("assistant/log")) {
                answer(exchange, 200, "{\"text\":\"Two large eggs, I think.\",\"proposal\":[{\"food\":" + foods.get("f-egg")
                        + ",\"amount\":2,\"portion\":\"large\",\"amountText\":\"two eggs\",\"grams\":100,\"energy\":143,\"protein\":12.6,"
                        + "\"carbs\":0.7,\"fat\":9.5}],\"created\":[]}");
            } else {
                JsonObject bar = food("f-" + (++ids), "Protein bar", "food", true, 360, 33, 30, 12, "[{\"key\":\"bar\",\"name\":\"1 bar\",\"grams\":60}]");
                foods.put(bar.get("id").getAsString(), bar);
                answer(exchange, 200, "{\"text\":\"The label says 360 kcal per 100 g.\",\"created\":[" + bar + "]}");
            }
        } else {
            answer(exchange, 404, "{\"error\":\"Not found\"}");
        }
    }

    private static void change(JsonObject food, JsonObject given) {
        for (String name : List.of("name", "brand", "category", "notes", "unitName", "defaultPortion", "kind")) {
            if (given.has(name)) {
                food.add(name, given.get(name));
            }
        }
        if (given.has("portions")) {
            JsonArray portions = given.getAsJsonArray("portions").deepCopy();
            int n = 0;
            for (JsonElement portion : portions) {
                if (!portion.getAsJsonObject().has("key")) {
                    portion.getAsJsonObject().addProperty("key", "p" + (++n));
                }
            }
            food.add("portions", portions);
        }
        if (given.has("barcodes")) {
            food.add("barcodes", given.get("barcodes"));
        }
        if (given.has("nutrients")) {
            food.add("nutrients", given.get("nutrients"));
            for (JsonElement value : given.getAsJsonArray("nutrients")) {
                String code = value.getAsJsonObject().get("code").getAsString();
                if (List.of("energy", "protein", "carbs", "fat").contains(code)) {
                    food.add(code, value.getAsJsonObject().get("value"));
                }
            }
        }
    }

    /** A recipe's ingredients with their foods and grams, and its energy per 100 g from them. */
    private void recipe(JsonObject recipe, JsonObject given) {
        change(recipe, given);
        if (given.has("finalWeight") && !given.has("ingredients")) {
            recipe.add("finalWeight", given.get("finalWeight"));
        }
        if (given.has("ingredients")) {
            JsonArray ingredients = new JsonArray();
            double grams = 0;
            double energy = 0;
            for (JsonElement element : given.getAsJsonArray("ingredients")) {
                JsonObject in = element.getAsJsonObject();
                JsonObject food = foods.get(in.get("food").getAsString());
                double weight = weight(food, in.get("amount").getAsDouble(), in.has("portion") ? in.get("portion").getAsString() : null);
                JsonObject ingredient = new JsonObject();
                ingredient.add("food", food.deepCopy());
                ingredient.add("amount", in.get("amount"));
                if (in.has("portion")) {
                    ingredient.add("portion", in.get("portion"));
                }
                ingredient.addProperty("grams", weight);
                ingredients.add(ingredient);
                grams += weight;
                energy += food.get("energy").getAsDouble() * weight / 100;
            }
            recipe.add("ingredients", ingredients);
            recipe.addProperty("rawWeight", grams);
            double cooked = given.has("finalWeight") ? given.get("finalWeight").getAsDouble() : grams;
            recipe.addProperty("finalWeight", cooked);
            recipe.addProperty("energy", energy * 100 / cooked);
            recipe.add("nutrients", JsonParser.parseString("[{\"code\":\"energy\",\"value\":" + energy * 100 / cooked + "}]"));
        }
    }

    private static double weight(JsonObject food, double amount, String portion) {
        if (portion == null) {
            return amount;
        }
        for (JsonElement element : food.getAsJsonArray("portions")) {
            if (portion.equals(element.getAsJsonObject().get("key").getAsString())) {
                return amount * element.getAsJsonObject().get("grams").getAsDouble();
            }
        }
        throw new IllegalArgumentException("No portion " + portion);
    }

    private static void entry(JsonObject entry, JsonObject given) {
        JsonObject food = entry.getAsJsonObject("food");
        for (String name : List.of("amount", "portion", "time", "mealGroup")) {
            if (given.has(name)) {
                entry.add(name, given.get(name));
            }
        }
        String portion = entry.has("portion") ? entry.get("portion").getAsString() : null;
        double grams = weight(food, entry.get("amount").getAsDouble(), portion);
        entry.addProperty("grams", grams);
        if (portion != null) {
            food.getAsJsonArray("portions").forEach(p -> {
                if (portion.equals(p.getAsJsonObject().get("key").getAsString())) {
                    entry.add("unitLabel", p.getAsJsonObject().get("name"));
                }
            });
        }
        for (String name : List.of("energy", "protein", "carbs", "fat")) {
            entry.addProperty(name, food.get(name).getAsDouble() * grams / 100);
        }
    }

    private JsonObject day(String day) {
        JsonObject json = new JsonObject();
        json.addProperty("day", day);
        json.addProperty("today", TODAY);
        json.addProperty("completed", false);
        JsonArray list = new JsonArray();
        double eaten = 0;
        for (JsonObject entry : entries.values()) {
            if (entry.get("day").getAsString().equals(day)) {
                list.add(entry);
                eaten += entry.get("energy").getAsDouble();
            }
        }
        json.add("entries", list);
        json.add("exercises", JsonParser.parseString(day.equals(TODAY) ? "[{\"id\":\"x1\",\"day\":\"" + TODAY
                + "\",\"name\":\"Walking\",\"minutes\":30,\"energy\":120}]" : "[]"));
        json.add("biometrics", new JsonArray());
        json.add("stacks", new JsonArray());
        json.add("totals", JsonParser.parseString("[{\"code\":\"energy\",\"value\":" + eaten + "},{\"code\":\"vitamin_c\",\"value\":12}"
                + (foodWater.containsKey(day) ? ",{\"code\":\"water\",\"value\":" + foodWater.get(day) + "}" : "") + "]"));
        json.add("budget", JsonParser.parseString("{\"eaten\":" + eaten + ",\"burned\":120,\"limit\":2000,\"exerciseAdds\":false,\"budget\":2000,"
                + "\"left\":" + (2000 - eaten) + "}"));
        json.add("mealGroups", JsonParser.parseString(CATALOG).getAsJsonObject().get("mealGroups"));
        if (cheats.containsKey(day)) {
            json.add("cheat", cheats.get(day));
        }
        json.add("water", JsonParser.parseString("{\"amount\":" + water.getOrDefault(day, 0.0) + ",\"goal\":2300,\"goalAutomatic\":true,"
                + "\"goalSource\":\"weight\",\"glass\":250}"));
        return json;
    }

    private static String param(String query, String name) {
        for (String pair : query.split("&")) {
            if (pair.startsWith(name + "=")) {
                return URLDecoder.decode(pair.substring(name.length() + 1), StandardCharsets.UTF_8);
            }
        }
        return null;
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

    // --- its outgoing webhooks -------------------------------------------------------------------------------------------

    /** A webhook's secret as nomd makes it: 32 random bytes, base64url without padding (43 characters). */
    static final String WEBHOOK_SECRET = "q3v0R8m-LzT1cY5aWb7xNe2HkPu9sJd4Gf6iOy_Ah0E";

    /** The envelope {@code WebhookEvent} of version 1, as nomd writes it. */
    static String event(String id, String type, String day, String data) {
        return "{\"id\":\"" + id + "\",\"type\":\"" + type + "\",\"version\":1,\"createdAt\":\"2026-12-04T19:30:00.000Z\",\"user\":\"admin\""
                + (day == null ? "" : ",\"day\":\"" + day + "\"") + ",\"data\":" + data + "}";
    }

    /** The envelope of a change made with the key of this uuid (an API or MCP call), as nomd writes it. */
    static String eventBy(String keyId, String id, String type, String day, String data) {
        return event(id, type, day, data).replaceFirst("\"user\":\"admin\"", "\"user\":\"admin\",\"actor\":{\"key\":\"" + keyId
                + "\",\"name\":\"a key\",\"kind\":\"key\"}");
    }

    /** The POST nomd sends to a webhook: its headers, signed with the secret at the time (unix seconds), as nomd's WebhookSender signs. */
    static com.github.enerccio.joi.extensions.ExtensionHook.Call delivery(String secret, long timestamp, String body) {
        String id = JsonParser.parseString(body).getAsJsonObject().get("id").getAsString();
        String type = JsonParser.parseString(body).getAsJsonObject().get("type").getAsString();
        String signature;
        try {
            javax.crypto.Mac mac = javax.crypto.Mac.getInstance("HmacSHA256");
            mac.init(new javax.crypto.spec.SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            signature = "sha256=" + java.util.HexFormat.of().formatHex(mac.doFinal((timestamp + "." + body).getBytes(StandardCharsets.UTF_8)));
        } catch (java.security.GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
        return new com.github.enerccio.joi.extensions.ExtensionHook.Call("POST", Map.of("content-type", "application/json",
                "user-agent", "nomd-webhooks", "x-nomd-event", type, "x-nomd-delivery", id, "x-nomd-timestamp", Long.toString(timestamp),
                "x-nomd-signature", signature), Map.of(), body.getBytes(StandardCharsets.UTF_8));
    }
}
