package com.github.enerccio.joi.extensions.nomd;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.github.enerccio.joi.domain.model.impl.Joi;
import com.github.enerccio.joi.domain.tools.ToolPermission;
import com.github.enerccio.joi.extensions.ExtensionConfig;
import com.github.enerccio.joi.extensions.ExtensionSetting;
import com.github.enerccio.joi.extensions.ExtensionSettings;
import com.github.enerccio.joi.extensions.ExtensionTool;
import com.github.enerccio.joi.extensions.ExtensionTurn;
import com.github.enerccio.joi.extensions.JoiExtension;
import com.github.enerccio.joi.extensions.JoiExtensionContext;
import com.github.enerccio.joi.extensions.ToolProvider;
import com.github.enerccio.llm.commons.domain.service.function.FunctionContinuation;
import com.github.enerccio.llm.commons.domain.service.function.FunctionDefinition;
import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import org.apache.commons.lang3.StringUtils;
import org.osgi.framework.Bundle;

import java.io.File;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.BiFunction;

/**
 * nomd: she works with the user's nomd, the nutrition tracker, through its HTTP API, with a key the user makes there (the scope
 * {@code read}, and {@code write} for everything that changes). The functions of her turn: {@code nomd_foods} finds and reads foods and
 * recipes, {@code nomd_write_food} creates, changes and deletes foods, {@code nomd_write_recipe} creates and changes recipes,
 * {@code nomd_diary} reads a day of the diary, {@code nomd_log} logs, plans, changes and removes what the user ate (a planned entry is food
 * they mean to eat: it counts in the day as the plan until it is marked eaten or the day is finished) and the water they drank, and
 * {@code nomd_analyze} sends
 * photos the user sent her (and words) to nomd's model: a meal it proposes entries for (logged only through {@code nomd_log}), or labels
 * it creates foods from.
 * <p>
 * The functions are offered in every turn, the same, whether nomd is set up or not (the model server's cache of the prompt); without the
 * address and the key a call fails and says where to set them.
 * <p>
 * nomd's outgoing webhooks come to her address of the hook {@link NomdWebhook}, checked with the webhook secret of her settings, and are
 * told to her as events ({@link WebhookText}); her functions do not change with them.
 */
public class NomdExtension implements JoiExtension {

    static final String URL = "url";
    static final String API_KEY = "apiKey";
    static final String WEBHOOK_SECRET = "webhookSecret";
    static final String WEBHOOK_EVENTS = "webhookEvents";

    static final ExtensionSettings SETTINGS = new ExtensionSettings("nomd",
            "Where your nomd is and the key she uses it with: make it in nomd's settings (API keys) with the scope read, and write too if she "
                    + "may log food and create foods and recipes. For nomd to tell her what happens in the diary, add a webhook in nomd → "
                    + "Settings → Webhooks with her address (her dialog → Tasks → Extension settings) and paste the secret nomd shows here.",
            List.of(ExtensionSetting.text(URL, "nomd's address", "The address you open nomd at, e.g. https://nomd.example.org"),
                    ExtensionSetting.secret(API_KEY, "API key", "The key made in nomd's settings: read, and write if she may change things"),
                    ExtensionSetting.secret(WEBHOOK_SECRET, "Webhook secret",
                            "The secret nomd shows once when you add her webhook address (nomd → Settings → Webhooks)"),
                    ExtensionSetting.text(WEBHOOK_EVENTS, "Webhook events she hears of",
                            "nomd's events that become events for her, separated by commas, e.g. diary.day.finished, budget.exceeded, "
                                    + "diary.entry.*; all when empty: " + String.join(", ", WebhookText.TYPES))));

    /** How long entries of the diary wait for the next before they are told to her as one event, and how long at most. */
    static final Duration ENTRIES_QUIET = Duration.ofSeconds(45);
    static final Duration ENTRIES_LONGEST = Duration.ofMinutes(3);

    static final ExtensionTool FOODS = new ExtensionTool("nomd_foods", "nomd: find and read foods",
            "Searches the user's foods, recipes and nomd's food databases, and reads a food whole", ToolPermission.ALLOW);
    static final ExtensionTool WRITE_FOOD = new ExtensionTool("nomd_write_food", "nomd: write foods",
            "Creates, changes and deletes (to nomd's trash) the user's foods and supplements; needs a key with write", ToolPermission.ALLOW);
    static final ExtensionTool WRITE_RECIPE = new ExtensionTool("nomd_write_recipe", "nomd: write recipes",
            "Creates and changes the user's recipes; needs a key with write", ToolPermission.ALLOW);
    static final ExtensionTool DIARY = new ExtensionTool("nomd_diary", "nomd: read the diary",
            "Reads a day of the user's food diary: what was eaten, exercise, totals and the energy budget", ToolPermission.ALLOW);
    static final ExtensionTool LOG = new ExtensionTool("nomd_log", "nomd: log food",
            "Logs and plans what the user eats and drinks in the diary, changes and removes entries, sets cheat meals; needs a key with write", ToolPermission.ALLOW);
    static final ExtensionTool ANALYZE = new ExtensionTool("nomd_analyze", "nomd: photos of meals and labels",
            "Sends photos the user sent her, and words, to nomd's model: a meal it proposes entries for, labels it creates foods from",
            ToolPermission.ALLOW);

    /** How many foods a search gives at most. */
    static final int MAX_SEARCH = 25;
    /** How many of the user's own foods a list shows. */
    static final int MAX_LIST = 100;
    /** How many photos go to nomd's model at once. */
    static final int MAX_PHOTOS = 4;

    private static final Gson GSON = new Gson();

    /** Makes the client of the settings; the tests give their own. */
    private final BiFunction<String, String, NomdClient> clients;
    private volatile JoiExtensionContext context;
    private volatile NomdWebhook webhook;

    public NomdExtension() {
        this(NomdClient::new);
    }

    NomdExtension(BiFunction<String, String, NomdClient> clients) {
        this.clients = clients;
    }

    @Override
    public void onJoiLoad(Bundle bundle, JoiExtensionContext context) {
        this.context = context;
        context.declareSettings(SETTINGS);
        for (ExtensionTool tool : List.of(FOODS, WRITE_FOOD, WRITE_RECIPE, DIARY, LOG, ANALYZE)) {
            context.declareTool(tool);
        }
        // the same functions every turn, set up or not: the model reads them before her prompt
        context.offerTools(ToolProvider.withTurn((joi, turn) -> List.of(foods(joi), writeFood(joi), writeRecipe(joi), diary(joi), log(joi),
                analyze(joi, turn))));
        // nomd's webhooks: events of the diary told to her (each assistant has her own address, with her own secret)
        webhook = new NomdWebhook(context, Clock.systemUTC(), ENTRIES_QUIET, ENTRIES_LONGEST, this::client);
        context.addHook(webhook);
        context.log().info("nomd's functions are offered; they work for the users who set nomd's address and key");
    }

    @Override
    public void onJoiUnload(Bundle bundle, JoiExtensionContext context) {
        NomdWebhook own = webhook;
        webhook = null;
        if (own != null) {
            own.close();
        }
    }

    /** The webhook, for tests. */
    NomdWebhook webhook() {
        return webhook;
    }

    /** Whether the address and the key are set. */
    static boolean configured(ExtensionConfig config) {
        return StringUtils.isNotBlank(config.value(URL)) && StringUtils.isNotBlank(config.value(API_KEY));
    }

    /** The client of the settings in force for the assistant. */
    NomdClient client(Joi joi) throws Exception {
        ExtensionConfig config = context.settings(joi);
        if (!configured(config)) {
            throw new IllegalArgumentException("nomd is not set up: the user sets its address and an API key in User Settings → Tools → nomd");
        }
        return clients.apply(config.value(URL), config.value(API_KEY));
    }

    /** A function whose work is {@code work}: what it answers, or its failure told to her. */
    private FunctionDefinition function(ExtensionTool tool, String description, ObjectNode schema, Work work) {
        return FunctionDefinition.dynamic(tool.function(), description, schema, (continuation, arguments) -> run(tool, continuation, arguments, work));
    }

    @FunctionalInterface
    interface Work {
        String run(JsonObject arguments) throws Exception;
    }

    private void run(ExtensionTool tool, FunctionContinuation<Object> continuation, Map<String, Object> arguments, Work work) {
        try {
            continuation.complete(work.run(arguments == null ? new JsonObject() : GSON.toJsonTree(arguments).getAsJsonObject()));
        } catch (IllegalArgumentException e) {
            continuation.fail(e.getMessage());
        } catch (NomdException e) {
            context.log().warn("{} failed: {}", tool.function(), e.getMessage());
            continuation.fail(e.getMessage());
        } catch (Exception e) {
            context.log().warn("{} failed: {}", tool.function(), e.getMessage(), e);
            continuation.fail(StringUtils.defaultIfBlank(e.getMessage(), e.getClass().getSimpleName()));
        }
    }

    // --- nomd_foods ------------------------------------------------------------------------------------------------------

    private FunctionDefinition foods(Joi joi) {
        ObjectNode schema = object();
        ObjectNode properties = schema.putObject("properties");
        enumOf(properties.putObject("action").put("type", "string").put("description",
                "search: foods with the words (the user's and nomd's databases); list: the user's own foods of a kind; read: one food or recipe "
                        + "whole (every nutrient, a recipe's ingredients); barcode: the foods with a barcode; catalog: the nutrient codes and "
                        + "units, and the meal groups"), "search", "list", "read", "barcode", "catalog");
        properties.putObject("query").put("type", "string").put("description", "For search: the words, e.g. \"greek yogurt\".");
        enumOf(properties.putObject("kind").put("type", "string").put("description", "For list: food, recipe or supplement; all when left out."),
                "food", "recipe", "supplement");
        properties.putObject("id").put("type", "string").put("description", "For read: the food's id.");
        properties.putObject("barcode").put("type", "string").put("description", "For barcode: the digits.");
        properties.putObject("limit").put("type", "integer").put("minimum", 1).put("maximum", MAX_SEARCH)
                .put("description", "For search: how many at most, 10 when left out.");
        schema.putArray("required").add("action");
        return function(FOODS, "Finds and reads foods in nomd, the user's nutrition tracker: their own foods, recipes and supplements and "
                + "nomd's food databases. Each food comes with its id, energy and macronutrients per 100 g and its portions (with their "
                + "keys): what " + LOG.function() + " and recipes need.", schema, args -> foodsAction(client(joi), args));
    }

    static String foodsAction(NomdClient client, JsonObject args) throws NomdException {
        switch (action(args)) {
            case "search" -> {
                String query = required(string(args, "query"), "Give the words to search for");
                int limit = Math.clamp(integer(args, "limit", 10), 1, MAX_SEARCH);
                return "Foods in nomd with \"" + query + "\":" + NomdText.foodLines(client.search(query, limit), "\nNone.", limit);
            }
            case "list" -> {
                String kind = kind(string(args, "kind"), List.of("food", "recipe", "supplement"));
                return "The user's own " + (kind == null ? "foods, recipes and supplements" : kind + "s") + " in nomd:"
                        + NomdText.foodLines(client.ownFoods(kind), "\nNone.", MAX_LIST);
            }
            case "read" -> {
                return NomdText.foodWhole(client.food(required(string(args, "id"), "Give the id of the food")), client.catalog());
            }
            case "barcode" -> {
                String code = required(string(args, "barcode"), "Give the barcode");
                return "Foods in nomd with the barcode " + code + ":" + NomdText.foodLines(client.barcode(code), "\nNone.", MAX_SEARCH);
            }
            case "catalog" -> {
                return NomdText.catalog(client.catalog());
            }
            default -> throw new IllegalArgumentException("The action is search, list, read, barcode or catalog");
        }
    }

    // --- nomd_write_food -------------------------------------------------------------------------------------------------

    private FunctionDefinition writeFood(Joi joi) {
        ObjectNode schema = object();
        ObjectNode properties = schema.putObject("properties");
        enumOf(properties.putObject("action").put("type", "string").put("description",
                "create: a new food or supplement (name required); change: a food of the user's (id) in the fields you give, the others "
                        + "kept; delete: a food, recipe or supplement of the user's (id), to nomd's trash"), "create", "change", "delete");
        properties.putObject("id").put("type", "string").put("description", "For change and delete: the food's id.");
        properties.putObject("name").put("type", "string");
        enumOf(properties.putObject("kind").put("type", "string").put("description",
                "food (values per 100 g) or supplement (values per unit); food when left out."), "food", "supplement");
        properties.putObject("brand").put("type", "string");
        properties.putObject("category").put("type", "string");
        properties.putObject("notes").put("type", "string");
        properties.putObject("barcodes").put("type", "array").putObject("items").put("type", "string");
        properties.putObject("unitName").put("type", "string").put("description", "A supplement's unit: tablet, capsule, scoop.");
        ObjectNode portion = properties.putObject("portions").put("type", "array")
                .put("description", "The portions, e.g. {\"name\": \"1 slice\", \"grams\": 30}; sent, they replace the food's.")
                .putObject("items").put("type", "object");
        ObjectNode portionProperties = portion.putObject("properties");
        portionProperties.putObject("name").put("type", "string");
        portionProperties.putObject("grams").put("type", "number");
        portionProperties.putObject("key").put("type", "string").put("description", "An existing portion's key, to keep it.");
        portion.putArray("required").add("name");
        properties.putObject("defaultPortion").put("type", "string").put("description", "The key of the portion offered first, @grams for grams.");
        properties.putObject("nutrients").put("type", "object").put("description",
                "Values by nutrient code (nomd_foods catalog), per 100 g (per unit for a supplement), in the catalog's units, e.g. "
                        + "{\"energy\": 120, \"protein\": 4.5, \"fat\": 3, \"carbs\": 15, \"sodium\": 300}; sent, they replace the food's.")
                .putObject("additionalProperties").put("type", "number");
        schema.putArray("required").add("action");
        return function(WRITE_FOOD, "Creates, changes or deletes a food or supplement of the user's in nomd, their nutrition tracker. Never "
                + "invent nutrient values: write only values from a label, a package or the user (for a photo of a label use "
                + ANALYZE.function() + "). Write only what the user asked for or agreed to.", schema, args -> writeFoodAction(client(joi), args));
    }

    static String writeFoodAction(NomdClient client, JsonObject args) throws NomdException {
        String action = action(args);
        if (!List.of("create", "change", "delete").contains(action)) {
            throw new IllegalArgumentException("The action is create, change or delete");
        }
        if (action.equals("delete")) {
            String id = required(string(args, "id"), "Give the id of the food");
            JsonObject food = client.food(id);
            client.deleteFood(id);
            return "\"" + NomdText.text(food, "name") + "\" is in nomd's trash.";
        }
        JsonObject food = new JsonObject();
        copyStrings(args, food, "name", "brand", "category", "notes", "unitName", "defaultPortion");
        String kind = kind(string(args, "kind"), List.of("food", "supplement"));
        if (kind != null) {
            food.addProperty("kind", kind);
        }
        if (args.has("barcodes") && args.get("barcodes").isJsonArray()) {
            food.add("barcodes", args.get("barcodes"));
        }
        if (args.has("portions")) {
            food.add("portions", portions(args.get("portions")));
        }
        if (args.has("nutrients")) {
            food.add("nutrients", nutrients(args.get("nutrients")));
        }
        if (action.equals("create")) {
            required(string(args, "name"), "A new food needs a name");
            return "Created. " + NomdText.foodLine(client.createFood(food));
        }
        String id = required(string(args, "id"), "Give the id of the food");
        if (food.isEmpty()) {
            throw new IllegalArgumentException("Give what to change");
        }
        return "Changed. " + NomdText.foodLine(client.changeFood(id, food));
    }

    // --- nomd_write_recipe -----------------------------------------------------------------------------------------------

    private FunctionDefinition writeRecipe(Joi joi) {
        ObjectNode schema = object();
        ObjectNode properties = schema.putObject("properties");
        enumOf(properties.putObject("action").put("type", "string").put("description",
                "create: a new recipe (name and ingredients); change: a recipe of the user's (id) in the fields you give, the others kept"),
                "create", "change");
        properties.putObject("id").put("type", "string").put("description", "For change: the recipe's id.");
        properties.putObject("name").put("type", "string");
        properties.putObject("category").put("type", "string");
        properties.putObject("notes").put("type", "string").put("description", "The method, notes.");
        ObjectNode ingredient = properties.putObject("ingredients").put("type", "array").put("description",
                "The ingredients in their order, each a food of nomd by its id (find them with " + FOODS.function() + "); sent, they "
                        + "replace all of them: read the recipe first to keep the others.").putObject("items").put("type", "object");
        ObjectNode ingredientProperties = ingredient.putObject("properties");
        ingredientProperties.putObject("food").put("type", "string").put("description", "The food's id.");
        ingredientProperties.putObject("amount").put("type", "number").put("description", "Grams, or how many of the portion.");
        ingredientProperties.putObject("portion").put("type", "string").put("description", "The key of a portion of the food; grams when left out.");
        ingredient.putArray("required").add("food").add("amount");
        properties.putObject("finalWeight").put("type", "number").put("description",
                "What the dish weighs cooked, in grams; the ingredients' weight when left out or 0.");
        properties.putObject("servings").put("type", "number").put("description",
                "Into how many servings the dish is divided (a portion \"1 serving\").");
        schema.putArray("required").add("action");
        return function(WRITE_RECIPE, "Creates or changes a recipe of the user's in nomd, their nutrition tracker: its values are computed "
                + "from its ingredients' by weight. Write only what the user asked for or agreed to. To delete one, use " + WRITE_FOOD.function()
                + ".", schema, args -> writeRecipeAction(client(joi), args));
    }

    static String writeRecipeAction(NomdClient client, JsonObject args) throws NomdException {
        String action = action(args);
        if (!List.of("create", "change").contains(action)) {
            throw new IllegalArgumentException("The action is create or change");
        }
        JsonObject recipe = new JsonObject();
        copyStrings(args, recipe, "name", "category", "notes");
        if (args.has("ingredients")) {
            JsonArray ingredients = new JsonArray();
            for (JsonElement element : list(args.get("ingredients"), "ingredients")) {
                JsonObject given = element.getAsJsonObject();
                JsonObject ingredient = new JsonObject();
                ingredient.addProperty("food", required(string(given, "food"), "Each ingredient needs the id of its food"));
                ingredient.addProperty("amount", positive(given, "amount", "Each ingredient needs its amount"));
                if (string(given, "portion") != null && !"@grams".equals(string(given, "portion"))) {
                    ingredient.addProperty("portion", string(given, "portion"));
                }
                ingredients.add(ingredient);
            }
            recipe.add("ingredients", ingredients);
        }
        Double finalWeight = decimal(args, "finalWeight");
        if (finalWeight != null) {
            recipe.addProperty("finalWeight", finalWeight);
        }
        Double servings = decimal(args, "servings");
        if (servings != null) {
            if (servings <= 0) {
                throw new IllegalArgumentException("The servings are more than 0");
            }
            JsonArray portions = new JsonArray();
            JsonObject serving = new JsonObject();
            serving.addProperty("name", "1 serving");
            serving.addProperty("servings", servings);
            portions.add(serving);
            recipe.add("portions", portions);
        }
        if (action.equals("create")) {
            required(string(args, "name"), "A new recipe needs a name");
            if (!recipe.has("ingredients") || recipe.getAsJsonArray("ingredients").isEmpty()) {
                throw new IllegalArgumentException("A new recipe needs its ingredients");
            }
            JsonObject created = client.createRecipe(recipe);
            return "Created. " + NomdText.foodWhole(created, client.catalog());
        }
        String id = required(string(args, "id"), "Give the id of the recipe");
        if (recipe.isEmpty()) {
            throw new IllegalArgumentException("Give what to change");
        }
        return "Changed. " + NomdText.foodWhole(client.changeRecipe(id, recipe), client.catalog());
    }

    // --- nomd_diary ------------------------------------------------------------------------------------------------------

    private FunctionDefinition diary(Joi joi) {
        ObjectNode schema = object();
        ObjectNode properties = schema.putObject("properties");
        properties.putObject("day").put("type", "string").put("description", DAY);
        properties.putObject("allNutrients").put("type", "boolean").put("description",
                "Every nutrient of the day's totals (vitamins, minerals...), not only energy and the main ones.");
        return function(DIARY, "Reads a day of the user's food diary in nomd, their nutrition tracker: what they ate by meal (each entry with "
                + "its id, for " + LOG.function() + "; [planned] marks food they mean to eat and have not eaten yet, which the energy and "
                + "totals include as the plan), exercise, water, the energy budget and the day's totals.", schema, args -> {
            NomdClient client = client(joi);
            return NomdText.day(client.day(day(client, string(args, "day"))), client.catalog(), Boolean.TRUE.equals(bool(args, "allNutrients")));
        });
    }

    private static final String DAY = "The day: today, yesterday, tomorrow or YYYY-MM-DD; today (as nomd counts it) when left out.";

    // --- nomd_log --------------------------------------------------------------------------------------------------------

    private FunctionDefinition log(Joi joi) {
        ObjectNode schema = object();
        ObjectNode properties = schema.putObject("properties");
        enumOf(properties.putObject("action").put("type", "string").put("description",
                "add: log the entries on the day (planned: plan them); change: an entry (entry) in the fields you give; eaten: a planned "
                        + "entry (entry) is eaten now; remove: an entry (entry); water: millilitres the user drank on the day (water); cheat: "
                        + "the day is the user's cheat meal (cheat true) or not any more (false); repay: kcal the user repays early on a day "
                        + "after a cheat meal (repay, 0 takes it back)"),
                "add", "change", "eaten", "remove", "water", "cheat", "repay");
        properties.putObject("day").put("type", "string").put("description", "For add, water, cheat and repay: " + DAY);
        properties.putObject("cheat").put("type", "boolean").put("description", "For cheat: true makes the day a cheat meal, false takes it back.");
        properties.putObject("repay").put("type", "number").put("description",
                "For repay: kcal taken off the day's budget on top of its share of the cheat meal's debt; 0 clears it.");
        properties.putObject("mealGroup").put("type", "string").put("description",
                "The meal group's key (breakfast, lunch, dinner, snacks or the user's own, see " + DIARY.function() + "); for add, each "
                        + "entry's when it gives none.");
        properties.putObject("planned").put("type", "boolean").put("description", "For add: the entries are planned, food the user means "
                + "to eat and has not eaten yet (on a day after today they are planned anyway). For change: false, eaten (give the time it "
                + "was eaten); true, planned again.");
        ObjectNode entry = properties.putObject("entries").put("type", "array").put("description", "For add: what was eaten or is planned.")
                .putObject("items").put("type", "object");
        ObjectNode entryProperties = entry.putObject("properties");
        entryProperties.putObject("food").put("type", "string").put("description", "The food's id (" + FOODS.function() + ").");
        entryProperties.putObject("amount").put("type", "number").put("description",
                "How many of the portion, else grams (units for a supplement).");
        entryProperties.putObject("portion").put("type", "string").put("description", "The key of a portion of the food; grams when left out.");
        entryProperties.putObject("time").put("type", "string").put("description", "HH:MM, when it was eaten.");
        entryProperties.putObject("mealGroup").put("type", "string");
        entry.putArray("required").add("food").add("amount");
        properties.putObject("entry").put("type", "string").put("description", "For change and remove: the entry's id (" + DIARY.function() + ").");
        properties.putObject("amount").put("type", "number").put("description", "For change: the new amount (in the portion given, else the entry's).");
        properties.putObject("portion").put("type", "string").put("description", "For change: the portion's key, @grams for grams.");
        properties.putObject("time").put("type", "string").put("description", "For change: HH:MM.");
        properties.putObject("water").put("type", "number").put("description",
                "For water: millilitres drunk, added to the day's (a negative amount takes some off).");
        schema.putArray("required").add("action");
        return function(LOG, "Logs what the user ate in their food diary in nomd, their nutrition tracker, plans what they mean to eat, marks "
                + "planned food eaten, changes or removes entries, and adds the water they drank. Find the foods first (" + FOODS.function()
                + ", or " + ANALYZE.function() + " for a meal in words or photos). Log as eaten only what the user said they ate; what they "
                + "mean to eat later is planned. A planned entry counts in the day as the plan; when the user says they ate it, mark it "
                + "eaten rather than logging it again. A cheat meal is a day the user means to eat over the budget: what it eats over "
                + "is taken off the budgets of the 7 days after it (only one at a time); set it or repay early only when the user asks.",
                schema, args -> logAction(client(joi), args));
    }

    static String logAction(NomdClient client, JsonObject args) throws NomdException {
        switch (action(args)) {
            case "add" -> {
                JsonArray entries = list(args.get("entries"), "entries");
                if (entries.isEmpty()) {
                    throw new IllegalArgumentException("Give the entries to log");
                }
                LocalDate day = day(client, string(args, "day"));
                boolean planned = Boolean.TRUE.equals(bool(args, "planned"));
                List<JsonObject> inputs = new ArrayList<>();
                for (JsonElement element : entries) {
                    JsonObject given = element.getAsJsonObject();
                    JsonObject input = new JsonObject();
                    input.addProperty("food", required(string(given, "food"), "Each entry needs the id of its food"));
                    input.addProperty("amount", positive(given, "amount", "Each entry needs its amount"));
                    String portion = string(given, "portion");
                    if (portion != null && !portion.equals("@grams")) {
                        input.addProperty("portion", portion);
                    }
                    String group = StringUtils.defaultIfBlank(string(given, "mealGroup"), string(args, "mealGroup"));
                    if (group != null) {
                        input.addProperty("mealGroup", group);
                    }
                    String time = time(string(given, "time"));
                    if (time != null) {
                        input.addProperty("time", time);
                    }
                    if (planned) {
                        input.addProperty("planned", true);
                    }
                    inputs.add(input);
                }
                StringBuilder lines = new StringBuilder();
                int logged = 0;
                int plannedOnes = 0;
                for (JsonObject input : inputs) {
                    try {
                        JsonObject entry = client.addEntry(day, input);
                        lines.append("\n- ").append(NomdText.entryLine(entry));
                        logged++;
                        plannedOnes += NomdText.planned(entry) ? 1 : 0;
                    } catch (NomdException e) {
                        if (logged == 0) {
                            throw e;
                        }
                        lines.append("\n- NOT logged, food ").append(NomdText.text(input, "food")).append(": ").append(e.getMessage());
                    }
                }
                // nomd plans what is logged on a day after the user's today, asked or not
                String what = plannedOnes == 0 ? "Logged" : plannedOnes == logged ? "Planned (not eaten yet)" : "Logged (some planned)";
                return what + " on " + day + ":" + lines;
            }
            case "change" -> {
                String id = required(string(args, "entry"), "Give the id of the entry");
                JsonObject change = new JsonObject();
                Double amount = decimal(args, "amount");
                if (amount != null) {
                    change.addProperty("amount", positive(args, "amount", "The amount is more than 0"));
                }
                if (string(args, "portion") != null) {
                    change.addProperty("portion", string(args, "portion"));
                }
                String time = time(string(args, "time"));
                if (time != null) {
                    change.addProperty("time", time);
                }
                if (string(args, "mealGroup") != null) {
                    change.addProperty("mealGroup", string(args, "mealGroup"));
                }
                Boolean planned = bool(args, "planned");
                if (planned != null) {
                    change.addProperty("planned", planned);
                }
                if (change.isEmpty()) {
                    throw new IllegalArgumentException("Give what to change: amount, portion, time, mealGroup or planned");
                }
                return "Changed: " + NomdText.entryLine(client.changeEntry(id, change));
            }
            case "eaten" -> {
                JsonObject entry = client.markEaten(required(string(args, "entry"), "Give the id of the planned entry"));
                return (NomdText.planned(entry) ? "Still planned (its day has not come yet): " : "Marked eaten: ") + NomdText.entryLine(entry);
            }
            case "water" -> {
                Double water = decimal(args, "water");
                if (water == null || water == 0) {
                    throw new IllegalArgumentException("Give the millilitres drunk in water");
                }
                LocalDate day = day(client, string(args, "day"));
                JsonObject change = new JsonObject();
                change.addProperty("waterAdd", water);
                JsonObject changed = client.changeDay(day, change);
                return (water > 0 ? "Added " + NomdText.num(water) + " ml of water" : "Took " + NomdText.num(-water) + " ml of water off")
                        + " on " + day + ". " + NomdText.water(changed);
            }
            case "remove" -> {
                client.removeEntry(required(string(args, "entry"), "Give the id of the entry"));
                return "Removed the entry.";
            }
            case "cheat" -> {
                Boolean cheat = bool(args, "cheat");
                if (cheat == null) {
                    throw new IllegalArgumentException("Give cheat: true to make the day a cheat meal, false to take it back");
                }
                LocalDate day = day(client, string(args, "day"));
                JsonObject change = new JsonObject();
                change.addProperty("cheat", cheat);
                JsonObject changed = client.changeDay(day, change);
                String said = NomdText.cheat(NomdText.object(changed, "cheat"), day.toString());
                return (cheat ? day + " is a cheat meal day now." : day + " is not a cheat meal day any more.") + (said == null ? "" : " " + said);
            }
            case "repay" -> {
                Double repay = decimal(args, "repay");
                if (repay == null || repay < 0) {
                    throw new IllegalArgumentException("Give the kcal to repay early in repay (0 takes the repayment back)");
                }
                LocalDate day = day(client, string(args, "day"));
                JsonObject change = new JsonObject();
                change.addProperty("cheatRepay", repay);
                JsonObject changed = client.changeDay(day, change);
                String said = NomdText.cheat(NomdText.object(changed, "cheat"), day.toString());
                return (repay > 0 ? "Repaying " + NomdText.num(repay) + " kcal early on " + day + "." : "No early repayment on " + day + " any more.")
                        + (said == null ? "" : " " + said);
            }
            default -> throw new IllegalArgumentException("The action is add, change, eaten, remove, water, cheat or repay");
        }
    }

    // --- nomd_analyze ----------------------------------------------------------------------------------------------------

    private FunctionDefinition analyze(Joi joi, ExtensionTurn turn) {
        ObjectNode schema = object();
        ObjectNode properties = schema.putObject("properties");
        enumOf(properties.putObject("action").put("type", "string").put("description",
                "meal: nomd's model reads what was eaten from the words and photos and proposes entries of nomd's foods, logging nothing; "
                        + "label: nomd's model reads nutrition labels in the photos and creates (or finds) the foods in nomd"), "meal", "label");
        properties.putObject("text").put("type", "string").put("description",
                "The user's words for nomd's model, e.g. \"two eggs and a slice of toast\" or \"the protein bar, 60 g\".");
        properties.putObject("images").put("type", "array").put("description",
                "The photos the user sent you, by their numbers in list_chat_images (1 is the newest, the one just sent); at most "
                        + MAX_PHOTOS + ". For label: 1 when left out; for meal: none when left out.")
                .putObject("items").put("type", "integer").put("minimum", 1);
        properties.putObject("day").put("type", "string").put("description", "For meal: " + DAY);
        properties.putObject("mealGroup").put("type", "string").put("description", "For meal: the meal group's key.");
        schema.putArray("required").add("action");
        return function(ANALYZE, "Sends a photo of a meal or a label the user sent you (and their words) to nomd's own model, which knows "
                + "nomd's foods. For a meal it answers with proposed entries (show them to the user; log them with " + LOG.function()
                + " once they agree); for a label it creates the food with the label's values. It may take a minute.", schema,
                args -> analyzeAction(client(joi), args, photos(turn, args, "label".equals(action(args)))));
    }

    /** The JPEGs of the images she named by number, the newest when a label has none named. */
    static List<File> photos(ExtensionTurn turn, JsonObject args, boolean newestByDefault) throws Exception {
        List<Integer> numbers = new ArrayList<>();
        JsonElement given = args.get("images");
        if (given != null && given.isJsonArray()) {
            for (JsonElement element : given.getAsJsonArray()) {
                try {
                    numbers.add(element.getAsInt());
                } catch (RuntimeException e) {
                    throw new IllegalArgumentException("The images are numbers of list_chat_images");
                }
            }
        } else if (given != null && given.isJsonPrimitive()) {
            numbers.add(given.getAsInt());
        }
        if (numbers.isEmpty() && newestByDefault) {
            numbers.add(1);
        }
        if (numbers.size() > MAX_PHOTOS) {
            throw new IllegalArgumentException("At most " + MAX_PHOTOS + " photos at once");
        }
        if (numbers.isEmpty()) {
            return List.of();
        }
        List<ExtensionTurn.Image> images = turn.images();
        if (images.isEmpty()) {
            throw new IllegalArgumentException("The user has sent you no images");
        }
        List<File> files = new ArrayList<>();
        for (int number : numbers) {
            ExtensionTurn.Image image = images.stream().filter(i -> i.number() == number).findFirst().orElseThrow(
                    () -> new IllegalArgumentException("There is no image " + number + " (list_chat_images)"));
            if (!files.contains(image.file())) {
                files.add(image.file());
            }
        }
        return files;
    }

    static String analyzeAction(NomdClient client, JsonObject args, List<File> photos) throws NomdException {
        String text = string(args, "text");
        switch (action(args)) {
            case "meal" -> {
                if (text == null && photos.isEmpty()) {
                    throw new IllegalArgumentException("Give the words or the photos of the meal");
                }
                LocalDate day = day(client, string(args, "day"));
                String group = string(args, "mealGroup");
                return NomdText.proposal(client.proposeMeal(day, group, text, photos), day.toString(), group);
            }
            case "label" -> {
                return NomdText.labels(client.foodsFromLabels(text, photos));
            }
            default -> throw new IllegalArgumentException("The action is meal or label");
        }
    }

    // --- arguments -------------------------------------------------------------------------------------------------------

    /** The day the words name: today (nomd's), yesterday, or a date. */
    static LocalDate day(NomdClient client, String words) throws NomdException {
        String day = StringUtils.defaultIfBlank(StringUtils.strip(words), "today").toLowerCase(Locale.ROOT);
        return switch (day) {
            case "today" -> client.today();
            case "yesterday" -> client.today().minusDays(1);
            case "tomorrow" -> client.today().plusDays(1);
            default -> {
                try {
                    yield LocalDate.parse(day);
                } catch (DateTimeParseException e) {
                    throw new IllegalArgumentException("The day is today, yesterday, tomorrow or YYYY-MM-DD: " + words);
                }
            }
        };
    }

    private static String time(String value) {
        if (value == null) {
            return null;
        }
        if (!value.matches("\\d{1,2}:\\d{2}")) {
            throw new IllegalArgumentException("The time is HH:MM: " + value);
        }
        return value;
    }

    /** A food's portions as nomd takes them: name, grams, the key of one that stays. */
    private static JsonArray portions(JsonElement given) {
        JsonArray portions = new JsonArray();
        for (JsonElement element : list(given, "portions")) {
            JsonObject in = element.getAsJsonObject();
            JsonObject portion = new JsonObject();
            portion.addProperty("name", required(string(in, "name"), "Each portion needs a name"));
            Double grams = decimal(in, "grams");
            if (grams != null) {
                portion.addProperty("grams", positive(in, "grams", "A portion's grams are more than 0"));
            }
            if (string(in, "key") != null) {
                portion.addProperty("key", string(in, "key"));
            }
            portions.add(portion);
        }
        return portions;
    }

    /** The values by code as nomd takes them: {@code [{code, value}]}. */
    private static JsonArray nutrients(JsonElement given) {
        if (given == null || !given.isJsonObject()) {
            throw new IllegalArgumentException("The nutrients are an object of codes and values, e.g. {\"energy\": 120, \"protein\": 4.5}");
        }
        JsonArray values = new JsonArray();
        for (Map.Entry<String, JsonElement> entry : given.getAsJsonObject().entrySet()) {
            double value;
            try {
                value = entry.getValue().getAsDouble();
            } catch (RuntimeException e) {
                throw new IllegalArgumentException("The value of " + entry.getKey() + " is a number");
            }
            if (value < 0 || Double.isNaN(value)) {
                throw new IllegalArgumentException("The value of " + entry.getKey() + " is 0 or more");
            }
            JsonObject nutrient = new JsonObject();
            nutrient.addProperty("code", entry.getKey().strip().toLowerCase(Locale.ROOT));
            nutrient.addProperty("value", value);
            values.add(nutrient);
        }
        return values;
    }

    private static JsonArray list(JsonElement given, String what) {
        if (given == null || given.isJsonNull()) {
            return new JsonArray();
        }
        if (!given.isJsonArray()) {
            throw new IllegalArgumentException("The " + what + " are a list");
        }
        for (JsonElement element : given.getAsJsonArray()) {
            if (!element.isJsonObject()) {
                throw new IllegalArgumentException("Each of the " + what + " is an object");
            }
        }
        return given.getAsJsonArray();
    }

    private static String kind(String value, List<String> kinds) {
        if (value == null) {
            return null;
        }
        String kind = value.toLowerCase(Locale.ROOT);
        if (!kinds.contains(kind)) {
            throw new IllegalArgumentException("The kind is one of " + String.join(", ", kinds));
        }
        return kind;
    }

    private static void copyStrings(JsonObject from, JsonObject to, String... names) {
        for (String name : names) {
            if (from.has(name) && !from.get(name).isJsonNull()) {
                to.addProperty(name, StringUtils.strip(from.get(name).getAsString()));
            }
        }
    }

    private static String action(JsonObject args) {
        return StringUtils.defaultString(string(args, "action")).toLowerCase(Locale.ROOT);
    }

    private static String string(JsonObject args, String name) {
        JsonElement value = args == null ? null : args.get(name);
        return value == null || value.isJsonNull() || !value.isJsonPrimitive() ? null : StringUtils.defaultIfBlank(value.getAsString().strip(), null);
    }

    private static Double decimal(JsonObject args, String name) {
        String value = string(args, name);
        if (value == null) {
            return null;
        }
        try {
            return Double.parseDouble(value);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("The " + name + " is a number: " + value);
        }
    }

    private static double positive(JsonObject args, String name, String message) {
        Double value = decimal(args, name);
        if (value == null || value <= 0) {
            throw new IllegalArgumentException(message);
        }
        return value;
    }

    private static int integer(JsonObject args, String name, int fallback) {
        Double value = decimal(args, name);
        return value == null ? fallback : value.intValue();
    }

    private static Boolean bool(JsonObject args, String name) {
        String value = string(args, name);
        return value == null ? null : Boolean.parseBoolean(value);
    }

    private static String required(String value, String message) {
        if (StringUtils.isBlank(value)) {
            throw new IllegalArgumentException(message);
        }
        return value.strip();
    }

    private static ObjectNode object() {
        return new ObjectMapper().createObjectNode().put("type", "object");
    }

    private static void enumOf(ObjectNode property, String... values) {
        ArrayNode list = property.putArray("enum");
        for (String value : values) {
            list.add(value);
        }
    }
}
