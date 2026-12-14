package com.github.enerccio.joi.extensions.nomd;

import com.github.enerccio.joi.domain.model.impl.Joi;
import com.github.enerccio.joi.domain.tools.ToolPermission;
import com.github.enerccio.joi.domain.tools.ToolScope;
import com.github.enerccio.joi.extensions.ExtensionConfig;
import com.github.enerccio.joi.extensions.ExtensionHook;
import com.github.enerccio.joi.extensions.ExtensionSettings;
import com.github.enerccio.joi.extensions.ExtensionTool;
import com.github.enerccio.joi.extensions.ExtensionTurn;
import com.github.enerccio.joi.extensions.JoiExtensionContext;
import com.github.enerccio.joi.extensions.ToolProvider;
import com.github.enerccio.llm.commons.domain.service.function.FunctionDefinition;
import com.github.enerccio.llm.commons.domain.service.function.FunctionSet;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.slf4j.LoggerFactory;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What the extension registers in Joi and what its functions do, with a fake context of Joi and a fake nomd. */
class NomdExtensionTest {

    private static final List<String> FUNCTIONS = List.of("nomd_foods", "nomd_write_food", "nomd_write_recipe", "nomd_diary", "nomd_log",
            "nomd_analyze");

    @TempDir
    Path folder;

    private FakeNomd nomd;
    private volatile ExtensionConfig config = ExtensionConfig.empty();
    private final List<ExtensionSettings> settings = new CopyOnWriteArrayList<>();
    private final List<ExtensionTool> tools = new CopyOnWriteArrayList<>();
    private final List<ToolProvider> providers = new CopyOnWriteArrayList<>();
    private final List<ExtensionHook> hooks = new CopyOnWriteArrayList<>();
    /** What it told her: kind, text, payload. */
    private final List<List<String>> told = new CopyOnWriteArrayList<>();
    private NomdExtension extension;
    private Joi joi;
    /** The images of the turn, as Joi gives them. */
    private List<ExtensionTurn.Image> images = List.of();

    /** The thread of the test, which is in her user's scope as a hook's call is; another thread is only in {@code asUserOf}. */
    private final Thread testThread = Thread.currentThread();
    private final ThreadLocal<Boolean> asUser = ThreadLocal.withInitial(() -> false);

    /** Runs a function as a turn does: on another thread, in her user's scope. */
    private final java.util.concurrent.Executor inTurn = work -> Thread.ofVirtual().start(() -> {
        asUser.set(true);
        work.run();
    });

    /** The part of Joi's context the extension uses. */
    private JoiExtensionContext context() {
        return (JoiExtensionContext) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[] {JoiExtensionContext.class},
                (_, method, args) -> switch (method.getName()) {
                    case "owner" -> "nomd";
                    case "log" -> LoggerFactory.getLogger("extension.nomd");
                    case "settings" -> {
                        // as on the server: the settings are read as her user (a session's scope)
                        if (Thread.currentThread() != testThread && !asUser.get()) {
                            throw new IllegalStateException("Scope 'session' is not active for the current thread");
                        }
                        yield config;
                    }
                    case "declareSettings" -> settings.add((ExtensionSettings) args[0]) ? null : null;
                    case "declareTool" -> tools.add((ExtensionTool) args[0]) ? null : null;
                    case "offerTools" -> providers.add((ToolProvider) args[0]) ? null : null;
                    case "addHook" -> hooks.add((ExtensionHook) args[0]) ? null : null;
                    case "asUserOf" -> {
                        boolean before = asUser.get();
                        asUser.set(true);
                        try {
                            yield ((java.util.concurrent.Callable<?>) args[1]).call();
                        } finally {
                            asUser.set(before);
                        }
                    }
                    case "tell" -> {
                        told.add(List.of((String) args[1], (String) args[2], String.valueOf(args[3])));
                        yield true;
                    }
                    default -> throw new UnsupportedOperationException(method.getName());
                });
    }

    private final ExtensionTurn turn = new ExtensionTurn() {
        @Override
        public boolean privateTurn() {
            return false;
        }

        @Override
        public List<Image> images() {
            return images;
        }
    };

    @BeforeEach
    void setUp() throws Exception {
        nomd = new FakeNomd();
        joi = new Joi();
        joi.setId(7L);
        extension = new NomdExtension(NomdClient::new);
        extension.onJoiLoad(null, context());
    }

    @AfterEach
    void tearDown() throws Exception {
        extension.onJoiUnload(null, context());
        nomd.close();
    }

    private void configure(String key) {
        config = new ExtensionConfig(Map.of(NomdExtension.URL, nomd.url(), NomdExtension.API_KEY, key),
                Map.of(NomdExtension.URL, ToolScope.USER, NomdExtension.API_KEY, ToolScope.USER));
    }

    private String call(String name, String arguments) throws Exception {
        FunctionDefinition definition = providers.getFirst().tools(joi, turn).stream().filter(f -> f.getName().equals(name)).findFirst().orElseThrow();
        return FunctionSet.bind(List.of(definition), definition).call(name, arguments, inTurn, () -> false)
                .get(30, TimeUnit.SECONDS);
    }

    /** The message a call fails with. */
    private String failure(String name, String arguments) {
        ExecutionException failed = assertThrows(ExecutionException.class, () -> call(name, arguments));
        return failed.getCause().getMessage();
    }

    /** The functions as the model reads them: names, descriptions, schemas. */
    private String definitions(ExtensionTurn of) throws Exception {
        StringBuilder out = new StringBuilder();
        for (FunctionDefinition definition : providers.getFirst().tools(joi, of)) {
            out.append(definition.getName()).append(definition.getDescription()).append(definition.getParametersSchema()).append('\n');
        }
        return out.toString();
    }

    /** A JPEG the user sent, as Joi keeps it. */
    private File jpeg(String name, int width) throws Exception {
        File file = folder.resolve(name).toFile();
        ImageIO.write(new BufferedImage(width, 20, BufferedImage.TYPE_INT_RGB), "jpg", file);
        return file;
    }

    @Test
    void itAsksForTheAddressAndAKeyAndOffersTheSameFunctionsEveryTurnSetUpOrNot() throws Exception {
        assertEquals(1, settings.size());
        assertFalse(settings.getFirst().field("url").secret());
        assertTrue(settings.getFirst().field("apiKey").secret());
        assertEquals(FUNCTIONS, tools.stream().map(ExtensionTool::function).toList());
        assertTrue(tools.stream().allMatch(tool -> tool.fallback() == ToolPermission.ALLOW));

        // not set up: offered all the same (the prompt cache), and a call says where to set it up
        String before = definitions(ExtensionTurn.NONE);
        assertEquals(FUNCTIONS, providers.getFirst().tools(joi, turn).stream().map(FunctionDefinition::getName).toList());
        assertTrue(failure("nomd_diary", "{}").contains("User Settings → Tools → nomd"));
        assertTrue(nomd.requests().isEmpty());

        // set up, and a turn with images: the very same definitions
        configure(FakeNomd.KEY);
        images = List.of(new ExtensionTurn.Image(1, null, "lunch", jpeg("a.jpg", 30)));
        assertEquals(before, definitions(turn));
        assertEquals(before, definitions(ExtensionTurn.NONE));
    }

    @Test
    void sheFindsAndReadsFoods() throws Exception {
        configure(FakeNomd.READ_KEY);
        String found = call("nomd_foods", "{\"action\":\"search\",\"query\":\"egg\"}");
        assertTrue(found.contains("Egg — food — id f-egg — 143 kcal, protein 12.6 g, carbs 0.7 g, fat 9.5 g per 100 g"), found);
        assertTrue(found.contains("\"1 large egg\" = 50 g (key large)"), found);
        assertTrue(nomd.requests().contains("GET foods/search?q=egg&limit=10"), nomd.requests().toString());

        String oats = call("nomd_foods", "{\"action\":\"search\",\"query\":\"oats\",\"limit\":99}");
        assertTrue(oats.contains("from usda (not the user's: cannot be changed)"), oats);
        assertTrue(nomd.requests().contains("GET foods/search?q=oats&limit=25"));

        String own = call("nomd_foods", "{\"action\":\"list\"}");
        assertTrue(own.contains("Egg") && own.contains("Rye bread") && !own.contains("Oats"), own);

        String egg = call("nomd_foods", "{\"action\":\"read\",\"id\":\"f-egg\"}");
        assertTrue(egg.contains("Barcodes: 8590000000001"), egg);
        assertTrue(egg.contains("Values per 100 g (a nutrient not listed is unknown, not zero): Energy 143 kcal, Protein 12.6 g, Carbs 0.7 g, "
                + "Fat 9.5 g, Vitamin C 0.04 mg"), egg);

        // the user's description for the AI and their own version of a database's food
        nomd.foods.get("f-egg").addProperty("aiDescription", "free-range, from the neighbour");
        nomd.foods.get("f-egg").addProperty("basedOn", "usda:173904");
        String described = call("nomd_foods", "{\"action\":\"read\",\"id\":\"f-egg\"}");
        assertTrue(described.contains("\nThe user's description of it: free-range, from the neighbour\nThe user's own version of nomd's food: usda:173904"),
                described);

        assertTrue(call("nomd_foods", "{\"action\":\"barcode\",\"barcode\":\"8590000000001\"}").contains("id f-egg"));
        assertTrue(call("nomd_foods", "{\"action\":\"catalog\"}").contains("vitamin_c — Vitamin C — mg"));
        assertTrue(failure("nomd_foods", "{\"action\":\"read\",\"id\":\"nope\"}").contains("nomd has no such thing (404): No such food"));
        assertTrue(failure("nomd_foods", "{\"action\":\"search\"}").contains("Give the words"));
    }

    @Test
    void sheCreatesChangesAndDeletesFoodsWithAKeyThatWrites() throws Exception {
        configure(FakeNomd.READ_KEY);
        String refused = failure("nomd_write_food", "{\"action\":\"create\",\"name\":\"Skyr\"}");
        assertTrue(refused.contains("403") && refused.contains("scope write"), refused);

        configure(FakeNomd.KEY);
        String created = call("nomd_write_food", """
                {"action":"create","name":"Skyr","brand":"Farm","portions":[{"name":"1 cup","grams":150}],
                 "nutrients":{"energy":63,"Protein":11,"fat":0.2,"carbs":4}}""");
        assertTrue(created.startsWith("Created. Skyr (Farm) — food — id f-1 — 63 kcal, protein 11 g"), created);
        String body = nomd.bodies.getLast();
        assertTrue(body.startsWith("POST foods "), body);
        assertTrue(body.contains("{\"code\":\"protein\",\"value\":11.0}") && body.contains("\"portions\":[{\"name\":\"1 cup\",\"grams\":150.0}]"), body);

        String changed = call("nomd_write_food", "{\"action\":\"change\",\"id\":\"f-1\",\"category\":\"Dairy\"}");
        assertTrue(changed.startsWith("Changed. Skyr"), changed);
        assertEquals("PUT foods/f-1 {\"category\":\"Dairy\"}", nomd.bodies.getLast());

        assertTrue(failure("nomd_write_food", "{\"action\":\"change\",\"id\":\"usda:173904\",\"name\":\"Mine\"}").contains("A shared food cannot be changed"));
        assertTrue(failure("nomd_write_food", "{\"action\":\"create\",\"nutrients\":{\"energy\":1}}").contains("needs a name"));
        assertTrue(failure("nomd_write_food", "{\"action\":\"create\",\"name\":\"X\",\"nutrients\":{\"energy\":-1}}").contains("0 or more"));

        assertEquals("\"Skyr\" is in nomd's trash.", call("nomd_write_food", "{\"action\":\"delete\",\"id\":\"f-1\"}"));
        assertFalse(nomd.foods.containsKey("f-1"));
    }

    @Test
    void sheCreatesAndChangesRecipes() throws Exception {
        configure(FakeNomd.KEY);
        String created = call("nomd_write_recipe", """
                {"action":"create","name":"Egg toast","ingredients":[{"food":"f-egg","amount":2,"portion":"large"},
                 {"food":"f-bread","amount":64}],"servings":2}""");
        assertTrue(created.contains("Egg toast — recipe — id f-1"), created);
        assertTrue(created.contains("Ingredients (164 g raw, 164 g cooked):\n- 2 × 1 large egg (100 g) Egg — id f-egg\n- 64 g Rye bread — id f-bread"),
                created);
        String body = nomd.bodies.getLast();
        assertTrue(body.contains("{\"food\":\"f-egg\",\"amount\":2.0,\"portion\":\"large\"}") && body.contains("\"servings\":2.0"), body);

        String changed = call("nomd_write_recipe", "{\"action\":\"change\",\"id\":\"f-1\",\"finalWeight\":150}");
        assertTrue(changed.startsWith("Changed.") && changed.contains("150 g cooked"), changed);

        assertTrue(failure("nomd_write_recipe", "{\"action\":\"create\",\"name\":\"Empty\"}").contains("needs its ingredients"));
        assertTrue(failure("nomd_write_recipe", "{\"action\":\"create\",\"name\":\"X\",\"ingredients\":[{\"food\":\"f-egg\"}]}")
                .contains("needs its amount"));
    }

    @Test
    void sheLogsFoodReadsTheDayAndChangesAndRemovesEntries() throws Exception {
        configure(FakeNomd.KEY);
        String logged = call("nomd_log", """
                {"action":"add","mealGroup":"breakfast","entries":[{"food":"f-egg","amount":2,"portion":"large","time":"8:15"},
                 {"food":"f-bread","amount":1,"portion":"slice","mealGroup":"snacks"}]}""");
        // today is nomd's today, asked from nomd
        assertTrue(logged.startsWith("Logged on " + FakeNomd.TODAY + ":"), logged);
        assertTrue(logged.contains("2 × 1 large egg Egg (100 g): 143 kcal, protein 12.6 g, carbs 0.7 g, fat 9.5 g, at 8:15 — entry e-1, food f-egg"), logged);
        assertTrue(nomd.bodies.contains("POST days/" + FakeNomd.TODAY + "/entries {\"food\":\"f-egg\",\"amount\":2.0,\"portion\":\"large\","
                + "\"mealGroup\":\"breakfast\",\"time\":\"8:15\"}"), nomd.bodies.toString());
        assertTrue(nomd.bodies.getLast().contains("\"mealGroup\":\"snacks\""), nomd.bodies.getLast());

        String day = call("nomd_diary", "{}");
        assertTrue(day.startsWith("The diary of " + FakeNomd.TODAY + " (today):\nBreakfast (group breakfast):\n- 2 × 1 large egg Egg"), day);
        assertTrue(day.contains("Snacks (group snacks):\n- 1 × 1 slice Rye bread (32 g)"), day);
        assertTrue(day.contains("Exercise:\n- Walking, 30 min, 120 kcal burned"), day);
        assertTrue(day.contains("Energy: 226 kcal eaten, 120 burned, budget 2000, 1774 left."), day);
        assertTrue(day.contains("Totals: Energy 226 kcal") && !day.contains("Vitamin C"), day);
        assertTrue(call("nomd_diary", "{\"allNutrients\":true}").contains("Vitamin C 12 mg"));
        assertTrue(call("nomd_diary", "{\"day\":\"yesterday\"}").startsWith("The diary of 2026-12-03:\nNothing logged."));
        assertTrue(failure("nomd_diary", "{\"day\":\"last friday\"}").contains("today, yesterday, tomorrow or YYYY-MM-DD"));

        String changed = call("nomd_log", "{\"action\":\"change\",\"entry\":\"e-1\",\"amount\":3}");
        assertTrue(changed.startsWith("Changed: 3 × 1 large egg Egg (150 g)"), changed);
        assertEquals("Removed the entry.", call("nomd_log", "{\"action\":\"remove\",\"entry\":\"e-2\"}"));
        assertFalse(nomd.entries.containsKey("e-2"));

        // a food nomd does not have: nothing logged; one of several: the others are
        assertTrue(failure("nomd_log", "{\"action\":\"add\",\"day\":\"2026-12-01\",\"entries\":[{\"food\":\"nope\",\"amount\":1}]}")
                .contains("No such food"));
        String partly = call("nomd_log", "{\"action\":\"add\",\"day\":\"2026-12-01\",\"entries\":[{\"food\":\"f-egg\",\"amount\":50},{\"food\":\"nope\",\"amount\":1}]}");
        assertTrue(partly.startsWith("Logged on 2026-12-01:") && partly.contains("NOT logged, food nope"), partly);
        assertTrue(failure("nomd_log", "{\"action\":\"add\",\"entries\":[{\"food\":\"f-egg\",\"amount\":1,\"time\":\"noon\"}]}").contains("HH:MM"));
    }

    @Test
    void shePlansFoodTellsItFromWhatWasEatenAndMarksItEaten() throws Exception {
        configure(FakeNomd.KEY);
        call("nomd_log", "{\"action\":\"add\",\"mealGroup\":\"breakfast\",\"entries\":[{\"food\":\"f-egg\",\"amount\":1,\"portion\":\"large\"}]}");
        String planned = call("nomd_log", """
                {"action":"add","planned":true,"mealGroup":"dinner","entries":[{"food":"f-bread","amount":2,"portion":"slice"}]}""");
        assertTrue(planned.startsWith("Planned (not eaten yet) on " + FakeNomd.TODAY + ":\n- [planned] 2 × 1 slice Rye bread"), planned);
        assertTrue(nomd.bodies.getLast().contains("\"planned\":true"), nomd.bodies.getLast());

        // the day tells the plan from what was eaten; nomd's energy and totals include the plan
        String day = call("nomd_diary", "{}");
        assertTrue(day.contains("Breakfast (group breakfast):\n- 1 × 1 large egg Egg"), day);
        assertTrue(day.contains("Dinner (group dinner):\n- [planned] 2 × 1 slice Rye bread (64 g)"), day);
        assertTrue(day.contains("Planned, not eaten yet: 1 entry, 166 kcal; the energy and the totals below include them as the plan."), day);
        assertTrue(day.contains("Energy: 237 kcal eaten and planned"), day);

        // tomorrow is always planned, asked or not
        String tomorrow = call("nomd_log", "{\"action\":\"add\",\"day\":\"tomorrow\",\"entries\":[{\"food\":\"f-egg\",\"amount\":2,\"portion\":\"large\"}]}");
        assertTrue(tomorrow.startsWith("Planned (not eaten yet) on 2026-12-05:"), tomorrow);
        assertTrue(call("nomd_log", "{\"action\":\"eaten\",\"entry\":\"e-3\"}").startsWith("Still planned (its day has not come yet): [planned]"));

        // she ate the bread: marked eaten, not logged again
        String eaten = call("nomd_log", "{\"action\":\"eaten\",\"entry\":\"e-2\"}");
        assertTrue(eaten.startsWith("Marked eaten: 2 × 1 slice Rye bread") && eaten.contains("at 12:30"), eaten);
        assertTrue(nomd.requests().contains("POST entries/e-2/eaten"), nomd.requests().toString());
        assertFalse(call("nomd_diary", "{}").contains("Planned, not eaten yet"));
        // and planned again, by a change
        assertTrue(call("nomd_log", "{\"action\":\"change\",\"entry\":\"e-2\",\"planned\":true}").startsWith("Changed: [planned] "));
        assertTrue(nomd.bodies.getLast().equals("PUT entries/e-2 {\"planned\":true}"), nomd.bodies.getLast());
    }

    @Test
    void sheSetsACheatMealRepaysEarlyAndReadsTheLoweredBudget() throws Exception {
        configure(FakeNomd.KEY);
        String set = call("nomd_log", "{\"action\":\"cheat\",\"cheat\":true}");
        assertEquals("PUT days/" + FakeNomd.TODAY + " {\"cheat\":true}", nomd.bodies.getLast());
        assertTrue(set.startsWith(FakeNomd.TODAY + " is a cheat meal day now. Cheat meal: " + FakeNomd.TODAY
                + " is the user's cheat meal day, so going over its budget is intended"), set);
        assertTrue(call("nomd_diary", "{}").contains("\nCheat meal: "), call("nomd_diary", "{}"));
        // a repayment on the cheat day itself is refused by nomd, and she is told why
        assertTrue(failure("nomd_log", "{\"action\":\"repay\",\"repay\":200}").contains("No cheat meal before this day to repay"));
        assertTrue(call("nomd_log", "{\"action\":\"cheat\",\"cheat\":false}").startsWith(FakeNomd.TODAY + " is not a cheat meal day any more."));

        // a day after one: its budget lowered, and an early repayment
        nomd.cheats.put("2026-12-05", com.google.gson.JsonParser.parseString("{\"on\":false,\"day\":\"2026-12-04\",\"over\":700,\"perDay\":100,"
                + "\"until\":\"2026-12-11\",\"deficit\":100,\"repay\":0,\"remaining\":600}").getAsJsonObject());
        String after = call("nomd_diary", "{\"day\":\"2026-12-05\"}");
        assertTrue(after.contains("\nCheat meal of 2026-12-04 (700 kcal over its budget): it takes 100 kcal off this day's budget (its budget "
                + "is already lowered by it); 600 kcal are left to pay, until 2026-12-11."), after);
        String repaid = call("nomd_log", "{\"action\":\"repay\",\"day\":\"2026-12-05\",\"repay\":250}");
        assertEquals("PUT days/2026-12-05 {\"cheatRepay\":250.0}", nomd.bodies.getLast());
        assertTrue(repaid.startsWith("Repaying 250 kcal early on 2026-12-05."), repaid);
        assertTrue(failure("nomd_log", "{\"action\":\"cheat\"}").contains("Give cheat"));
    }

    @Test
    void sheAddsTheWaterTheUserDrankAndReadsItWithTheDay() throws Exception {
        configure(FakeNomd.KEY);
        assertEquals("Added 500 ml of water on " + FakeNomd.TODAY + ". Water: 500 of 2300 ml.", call("nomd_log", "{\"action\":\"water\",\"water\":500}"));
        assertEquals("PUT days/" + FakeNomd.TODAY + " {\"waterAdd\":500.0}", nomd.bodies.getLast());
        assertEquals("Took 200 ml of water off on " + FakeNomd.TODAY + ". Water: 300 of 2300 ml.",
                call("nomd_log", "{\"action\":\"water\",\"water\":-200}"));
        assertTrue(call("nomd_diary", "{}").contains("\nWater: 300 of 2300 ml."));
        // the water in the food counts toward the goal too, as nomd's water bar shows it
        nomd.foodWater.put(FakeNomd.TODAY, 850.0);
        assertTrue(call("nomd_diary", "{}").contains("\nWater: 1150 of 2300 ml (300 ml drunk, 850 ml in food)."), call("nomd_diary", "{}"));
        // and nomd's estimate for foods without a water value, when it sends one
        assertEquals("Water: 1350 of 2300 ml (300 ml drunk, 850 ml in food, about 200 ml estimated in foods without a water value).",
                NomdText.water(com.google.gson.JsonParser.parseString("{\"water\":{\"amount\":300,\"goal\":2300,\"food\":850,\"estimated\":200}}")
                        .getAsJsonObject()));
        assertTrue(failure("nomd_log", "{\"action\":\"water\"}").contains("millilitres"));
    }

    @Test
    void sheSendsThePhotosTheUserSentToNomdsModelByTheirNumbers() throws Exception {
        configure(FakeNomd.KEY);
        File newest = jpeg("label.jpg", 40);
        File earlier = jpeg("meal.jpg", 60);
        images = List.of(new ExtensionTurn.Image(1, null, "this one", newest), new ExtensionTurn.Image(2, new Date(), "my lunch", earlier));

        String meal = call("nomd_analyze", "{\"action\":\"meal\",\"text\":\"two eggs\",\"images\":[2],\"mealGroup\":\"lunch\"}");
        assertTrue(meal.startsWith("nomd's model says: Two large eggs, I think."), meal);
        assertTrue(meal.contains("Its proposal for " + FakeNomd.TODAY + ", group lunch (NOT logged"), meal);
        assertTrue(meal.contains("- 2 × 1 large egg Egg (\"two eggs\"), 100 g: 143 kcal, protein 12.6 g, carbs 0.7 g, fat 9.5 g — food f-egg, "
                + "amount 2, portion large"), meal);
        assertArrayEquals(Files.readAllBytes(earlier.toPath()), nomd.photos.getLast());
        assertEquals("POST assistant/log {\"day\":\"" + FakeNomd.TODAY + "\",\"mealGroup\":\"lunch\",\"messages\":[{\"role\":\"user\","
                + "\"text\":\"two eggs\",\"images\":1}]}", nomd.bodies.getLast());
        assertTrue(nomd.entries.isEmpty());

        // words alone are a meal too
        call("nomd_analyze", "{\"action\":\"meal\",\"text\":\"a slice of rye bread\",\"day\":\"2026-12-02\"}");
        assertTrue(nomd.bodies.getLast().contains("\"day\":\"2026-12-02\"") && nomd.bodies.getLast().contains("\"images\":0"), nomd.bodies.getLast());

        // a label: the newest photo when none is named
        String label = call("nomd_analyze", "{\"action\":\"label\"}");
        assertTrue(label.contains("Foods it created in nomd (the user's now):\n- Protein bar — food — id f-"), label);
        assertArrayEquals(Files.readAllBytes(newest.toPath()), nomd.photos.getLast());
        assertEquals("POST assistant/foods {\"messages\":[{\"role\":\"user\",\"text\":\"\",\"images\":1}]}", nomd.bodies.getLast());

        assertTrue(failure("nomd_analyze", "{\"action\":\"label\",\"images\":[3]}").contains("There is no image 3"));
        assertTrue(failure("nomd_analyze", "{\"action\":\"meal\"}").contains("Give the words or the photos"));
        assertTrue(failure("nomd_analyze", "{\"action\":\"label\",\"images\":[1,2,1,2,1]}").contains("At most 4"));
        images = List.of();
        assertTrue(failure("nomd_analyze", "{\"action\":\"label\"}").contains("The user has sent you no images"));
    }

    // --- nomd's webhooks -------------------------------------------------------------------------------------------------

    private static long now() {
        return System.currentTimeMillis() / 1000;
    }

    private void configureWebhook(String events) {
        Map<String, String> values = new java.util.HashMap<>(Map.of(NomdExtension.WEBHOOK_SECRET, FakeNomd.WEBHOOK_SECRET));
        if (events != null) {
            values.put(NomdExtension.WEBHOOK_EVENTS, events);
        }
        config = new ExtensionConfig(values, Map.of());
    }

    private ExtensionHook.Answer deliver(String body) throws Exception {
        return deliver(FakeNomd.delivery(FakeNomd.WEBHOOK_SECRET, now(), body));
    }

    private ExtensionHook.Answer deliver(ExtensionHook.Call call) throws Exception {
        return hooks.getFirst().handle(joi, call);
    }

    private static final String EGGS = "{\"entryId\":\"e1\",\"mealGroup\":{\"key\":\"breakfast\",\"name\":\"Breakfast\"},"
            + "\"food\":{\"id\":\"f-egg\",\"name\":\"Egg\"},\"grams\":100,\"portion\":{\"name\":\"1 large egg\",\"count\":2},"
            + "\"time\":\"08:15\",\"energy\":143,\"protein\":12.6,\"carbs\":0.7,\"fat\":9.5}";
    private static final String BREAD = "{\"entryId\":\"e2\",\"mealGroup\":{\"key\":null,\"name\":\"Other\"},"
            + "\"food\":{\"id\":\"f-bread\",\"name\":\"Rye bread\"},\"grams\":40,\"energy\":100}";

    @Test
    void itAddsAWebhookAndAsksForItsSecretAndEventsWithoutChangingTheFunctions() throws Exception {
        assertEquals(List.of("webhook"), hooks.stream().map(ExtensionHook::name).toList());
        assertTrue(ExtensionHook.NAME.matcher(hooks.getFirst().name()).matches());
        assertTrue(settings.getFirst().field(NomdExtension.WEBHOOK_SECRET).secret());
        assertFalse(settings.getFirst().field(NomdExtension.WEBHOOK_EVENTS).secret());

        // her functions read the same with the webhook set up and after events came (the prompt cache)
        String before = definitions(ExtensionTurn.NONE);
        configureWebhook(null);
        deliver(FakeNomd.event("ev-1", "diary.nothing_logged", FakeNomd.TODAY, "{}"));
        extension.webhook().drain();
        assertEquals(before, definitions(ExtensionTurn.NONE));
    }

    @Test
    void aDiaryChangeMadeWithHerOwnKeyIsNotToldToHerButAnotherKeysIs() throws Exception {
        configureWebhook(null);
        Map<String, String> values = new java.util.HashMap<>(config.values());
        values.put(NomdExtension.URL, nomd.url());
        values.put(NomdExtension.API_KEY, FakeNomd.KEY);
        config = new ExtensionConfig(values, Map.of());

        // her own key: the event of what she logged is dropped (and so are the others of her key, in a row)
        assertEquals(200, deliver(FakeNomd.eventBy(FakeNomd.KEY_ID, "own-1", "diary.entry.added", FakeNomd.TODAY, EGGS)).status());
        assertEquals(200, deliver(FakeNomd.eventBy(FakeNomd.KEY_ID, "own-2", "diary.entry.deleted", FakeNomd.TODAY, EGGS)).status());
        extension.webhook().drain();
        assertTrue(told.isEmpty(), told.toString());
        // she asked nomd which key is hers once
        assertEquals(1, nomd.requests().stream().filter("GET me"::equals).count());

        // another key (the phone's, an agent's), no actor (the web app) and what follows from her change are told
        assertEquals(200, deliver(FakeNomd.eventBy(FakeNomd.READ_KEY_ID, "other-1", "diary.entry.added", FakeNomd.TODAY, EGGS)).status());
        extension.webhook().drain();
        assertEquals(1, told.size());
        assertEquals(200, deliver(FakeNomd.event("web-1", "diary.entry.added", FakeNomd.TODAY, BREAD)).status());
        assertEquals(200, deliver(FakeNomd.eventBy(FakeNomd.KEY_ID, "own-3", "budget.exceeded", FakeNomd.TODAY,
                "{\"eaten\":2100,\"limit\":2000}")).status());
        extension.webhook().drain();
        assertEquals(3, told.size(), told.toString());
        assertEquals(1, nomd.requests().stream().filter("GET me"::equals).count());

        // a new key in her settings is asked about again
        values.put(NomdExtension.API_KEY, FakeNomd.READ_KEY);
        config = new ExtensionConfig(values, Map.of());
        told.clear();
        assertEquals(200, deliver(FakeNomd.eventBy(FakeNomd.KEY_ID, "other-2", "diary.entry.added", FakeNomd.TODAY, EGGS)).status());
        assertEquals(200, deliver(FakeNomd.eventBy(FakeNomd.READ_KEY_ID, "own-4", "diary.entry.added", FakeNomd.TODAY, EGGS)).status());
        extension.webhook().drain();
        assertEquals(1, told.size(), told.toString());
        assertEquals(2, nomd.requests().stream().filter("GET me"::equals).count());
    }

    @Test
    void aSignedFreshCallIsTakenAndAWrongOrStaleOneIsRefused() throws Exception {
        String body = FakeNomd.event("ev-1", "diary.nothing_logged", FakeNomd.TODAY, "{}");

        // no secret in Joi yet
        assertEquals(403, deliver(body).status());

        configureWebhook(null);
        // signed with another secret
        assertEquals(401, deliver(FakeNomd.delivery("another-secret-another-secret-another-secre", now(), body)).status());
        // the body changed after signing
        ExtensionHook.Call signed = FakeNomd.delivery(FakeNomd.WEBHOOK_SECRET, now(), body);
        ExtensionHook.Call tampered = new ExtensionHook.Call("POST", signed.headers(), Map.of(), body.replace("nothing_logged", "day.finished")
                .getBytes(java.nio.charset.StandardCharsets.UTF_8));
        assertEquals(401, deliver(tampered).status());
        // too old, and too far ahead
        assertEquals(401, deliver(FakeNomd.delivery(FakeNomd.WEBHOOK_SECRET, now() - 600, body)).status());
        assertEquals(401, deliver(FakeNomd.delivery(FakeNomd.WEBHOOK_SECRET, now() + 600, body)).status());
        // no signature
        Map<String, String> unsigned = new java.util.HashMap<>(signed.headers());
        unsigned.remove("x-nomd-signature");
        assertEquals(401, deliver(new ExtensionHook.Call("POST", unsigned, Map.of(), signed.body())).status());
        // not a POST
        assertEquals(405, deliver(new ExtensionHook.Call("GET", signed.headers(), Map.of(), signed.body())).status());
        extension.webhook().drain();
        assertTrue(told.isEmpty(), told.toString());

        // a minute old is fine
        assertEquals(200, deliver(FakeNomd.delivery(FakeNomd.WEBHOOK_SECRET, now() - 60, body)).status());
        extension.webhook().drain();
        assertEquals(1, told.size());
        assertEquals("diary_nothing_logged", told.getFirst().get(0));
        assertEquals("Nothing is logged in nomd's diary on " + FakeNomd.TODAY + " yet.", told.getFirst().get(1));

        // the check itself, apart from the clock
        byte[] bytes = body.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        assertEquals(null, NomdWebhook.verify("s", "1000", NomdWebhook.sign("s", "1000", bytes), bytes, 1000 + 300));
        assertEquals("The timestamp is too old or too new", NomdWebhook.verify("s", "1000", NomdWebhook.sign("s", "1000", bytes), bytes, 1000 + 301));
        assertEquals("The signature is wrong", NomdWebhook.verify("s", "1000", NomdWebhook.sign("t", "1000", bytes), bytes, 1000));
        assertEquals(null, NomdWebhook.verify("s", "1000", NomdWebhook.sign("s", "1000", bytes).toUpperCase().replace("SHA256", "sha256"), bytes, 1000));
    }

    @Test
    void anEventSentAgainIsToldOnceAndAPingOrAnUnknownTypeIsAnsweredWithNoEvent() throws Exception {
        configureWebhook(null);
        String body = FakeNomd.event("ev-1", "budget.exceeded", FakeNomd.TODAY, "{\"eaten\":2350.4,\"budget\":2100}");
        assertEquals(200, deliver(body).status());
        // nomd sends it again (its answer was lost): a new timestamp and signature, the same id
        ExtensionHook.Answer again = deliver(FakeNomd.delivery(FakeNomd.WEBHOOK_SECRET, now() + 1, body));
        assertEquals(200, again.status());
        assertEquals("Seen before", again.text());

        assertEquals(200, deliver(FakeNomd.event("ev-2", "ping", null, "{\"webhook\":\"Joi\",\"message\":\"Test\"}")).status());
        assertEquals(200, deliver(FakeNomd.event("ev-3", "diary.something.new", FakeNomd.TODAY, "{\"x\":1}")).status());
        // a field nomd adds later is ignored
        assertEquals(200, deliver(FakeNomd.event("ev-4", "diary.nothing_logged", FakeNomd.TODAY, "{\"later\":true}")
                .replace("\"version\":1", "\"version\":1,\"extra\":\"x\"")).status());
        extension.webhook().drain();

        assertEquals(List.of("budget_exceeded", "diary_nothing_logged"), told.stream().map(t -> t.getFirst()).toList());
        assertEquals("The user went over the energy budget in nomd on " + FakeNomd.TODAY + ": eaten 2350 kcal of a budget of 2100 kcal.",
                told.getFirst().get(1));
        assertTrue(told.getFirst().get(2).contains("\"id\":\"ev-1\""), told.getFirst().get(2));
    }

    @Test
    void entriesInARowAreToldAsOneEventAndAnotherEventTellsThemFirst() throws Exception {
        configureWebhook(null);
        deliver(FakeNomd.event("ev-1", "diary.entry.added", FakeNomd.TODAY, EGGS));
        deliver(FakeNomd.event("ev-2", "diary.entry.added", FakeNomd.TODAY, BREAD));
        deliver(FakeNomd.event("ev-3", "diary.entry.changed", FakeNomd.TODAY, EGGS.replace("\"count\":2", "\"count\":3")));
        deliver(FakeNomd.event("ev-4", "diary.entry.deleted", "2026-12-03", BREAD));
        // a day finished: the entries before it are told first
        deliver(FakeNomd.event("ev-5", "diary.day.finished", FakeNomd.TODAY, "{\"eaten\":1850,\"burned\":300,\"limit\":1800,"
                + "\"budget\":2100,\"left\":250,\"macros\":[{\"nutrient\":\"protein\",\"amount\":90,\"target\":105,\"below\":95},"
                + "{\"nutrient\":\"fat\",\"amount\":60,\"target\":70}]}"));
        extension.webhook().drain();

        assertEquals(List.of("diary_entries", "diary_day_finished"), told.stream().map(t -> t.getFirst()).toList());
        assertEquals("nomd's diary changed (4 entries, on " + FakeNomd.TODAY + ", 2026-12-03):\n"
                + "- logged: 100 g Egg (2 × 1 large egg) at breakfast, 08:15 — 143 kcal, protein 12.6 g, carbs 0.7 g, fat 9.5 g (" + FakeNomd.TODAY + ")\n"
                + "- logged: 40 g Rye bread at other — 100 kcal (" + FakeNomd.TODAY + ")\n"
                + "- changed: 100 g Egg (3 × 1 large egg) at breakfast, 08:15 — 143 kcal, protein 12.6 g, carbs 0.7 g, fat 9.5 g (" + FakeNomd.TODAY + ")\n"
                + "- removed: 40 g Rye bread at other — 100 kcal (2026-12-03)", told.getFirst().get(1));
        assertEquals("The user finished the day " + FakeNomd.TODAY + " in nomd: eaten 1850 kcal, burned 300 kcal, budget 2100 kcal, 250 kcal left."
                + " Macronutrients: protein 90 g of 105 g (too little), fat 60 g of 70 g.", told.get(1).get(1));

        // one entry alone
        told.clear();
        deliver(FakeNomd.event("ev-6", "diary.entry.added", FakeNomd.TODAY, BREAD));
        extension.webhook().drain();
        assertEquals("nomd's diary on " + FakeNomd.TODAY + ", logged: 40 g Rye bread at other — 100 kcal.", told.getFirst().get(1));
    }

    @Test
    void plannedEntriesAndTheWaterAreToldAsSuch() throws Exception {
        configureWebhook(null);
        String plannedBread = BREAD.replaceFirst("\\{", "{\"planned\":true,");
        deliver(FakeNomd.event("ev-1", "diary.entry.added", FakeNomd.TODAY, plannedBread));
        deliver(FakeNomd.event("ev-2", "diary.entry.changed", FakeNomd.TODAY, plannedBread));
        deliver(FakeNomd.event("ev-3", "diary.entry.changed", FakeNomd.TODAY, BREAD));
        deliver(FakeNomd.event("ev-4", "diary.entry.deleted", FakeNomd.TODAY, plannedBread));
        deliver(FakeNomd.event("ev-5", "diary.day.finished", FakeNomd.TODAY, "{\"eaten\":1850,\"budget\":2100,\"left\":250,"
                + "\"macros\":[],\"water\":1800,\"waterGoal\":2300}"));
        extension.webhook().drain();
        assertEquals("nomd's diary changed (4 entries on " + FakeNomd.TODAY + "):\n"
                + "- planned (not eaten yet): 40 g Rye bread at other — 100 kcal\n"
                + "- changed (still planned): 40 g Rye bread at other — 100 kcal\n"
                + "- changed: 40 g Rye bread at other — 100 kcal\n"
                + "- removed (it was planned): 40 g Rye bread at other — 100 kcal", told.getFirst().get(1));
        assertEquals("The user finished the day " + FakeNomd.TODAY + " in nomd: eaten 1850 kcal, budget 2100 kcal, 250 kcal left. Water: 1800 ml of 2300 ml.",
                told.get(1).get(1));
        // the whole water, as nomd's bar counts it, when nomd sends the water in food and its estimate
        assertEquals("The user finished the day 2026-12-04 in nomd: eaten 1850 kcal. Water: 2150 ml of 2300 ml (1200 ml drunk, 800 ml in food, "
                        + "about 150 ml estimated).",
                WebhookText.text(com.google.gson.JsonParser.parseString(FakeNomd.event("x", "diary.day.finished", "2026-12-04",
                        "{\"eaten\":1850,\"macros\":[],\"water\":1200,\"waterFood\":800,\"waterEstimated\":150,\"waterGoal\":2300}"))
                        .getAsJsonObject()));
        // short of water only: no macronutrients
        assertEquals("In nomd the user is short of their targets on 2026-12-04 so far: water 900 ml of 2300 ml.",
                WebhookText.text(com.google.gson.JsonParser.parseString(FakeNomd.event("x", "targets.short", "2026-12-04",
                        "{\"macros\":[],\"water\":900,\"waterGoal\":2300}")).getAsJsonObject()));
    }

    @Test
    void onlyTheTypesSheIsSetToHearOfBecomeEvents() throws Exception {
        configureWebhook("diary.entry.*, summary.weekly");
        deliver(FakeNomd.event("ev-1", "diary.nothing_logged", FakeNomd.TODAY, "{}"));
        deliver(FakeNomd.event("ev-2", "targets.short", FakeNomd.TODAY, "{\"macros\":[{\"nutrient\":\"protein\",\"amount\":40,\"target\":105}]}"));
        deliver(FakeNomd.event("ev-3", "diary.entry.deleted", FakeNomd.TODAY, BREAD));
        deliver(FakeNomd.event("ev-4", "summary.weekly", "2026-11-30", "{\"from\":\"2026-11-30\",\"to\":\"2026-12-06\",\"daysLogged\":5,"
                + "\"daysFinished\":4,\"average\":{\"energy\":1950.4,\"protein\":98.5,\"carbs\":210,\"fat\":70.2},"
                + "\"weightStart\":72.4,\"weightEnd\":71.9,\"weightChange\":-0.5}"));
        extension.webhook().drain();
        assertEquals(List.of("diary_entries", "summary_weekly"), told.stream().map(t -> t.getFirst()).toList());
        assertEquals("nomd's summary of the week 2026-11-30 to 2026-12-06: 5 days logged, 4 finished. Average per logged day: 1950 kcal, "
                + "protein 98.5 g, carbs 210 g, fat 70.2 g. Weight 72.4 → 71.9 (-0.5).", told.get(1).get(1));
    }

    @Test
    void theOtherEventsReadAsFacts() {
        assertEquals("In nomd the user is short of their targets on 2026-12-04 so far: protein 40 g of 105 g, fiber 8 g of 25 g.",
                WebhookText.text(com.google.gson.JsonParser.parseString(FakeNomd.event("x", "targets.short", "2026-12-04",
                        "{\"macros\":[{\"nutrient\":\"protein\",\"amount\":40,\"target\":105},{\"nutrient\":\"fiber\",\"amount\":8,"
                                + "\"target\":25}]}")).getAsJsonObject()));
        assertEquals("nomd wrote its evaluation of the day 2026-12-04:\nA **good** day.",
                WebhookText.text(com.google.gson.JsonParser.parseString(FakeNomd.event("x", "diary.evaluation.ready", "2026-12-04",
                        "{\"text\":\"A **good** day.\"}")).getAsJsonObject()));
        // on a cheat meal day going over is intended, and she is told so; a lowered day says by how much
        String over = WebhookText.text(com.google.gson.JsonParser.parseString(FakeNomd.event("x", "budget.exceeded", "2026-12-04",
                "{\"eaten\":2900,\"budget\":2000,\"cheat\":{\"on\":true,\"day\":\"2026-12-04\",\"over\":900}}")).getAsJsonObject());
        assertTrue(over.startsWith("The user went over the energy budget in nomd on 2026-12-04: eaten 2900 kcal of a budget of 2000 kcal. "
                + "Cheat meal: 2026-12-04 is the user's cheat meal day, so going over its budget is intended"), over);
        String changed = WebhookText.text(com.google.gson.JsonParser.parseString(FakeNomd.event("x", "diary.cheat.changed", "2026-12-06",
                "{\"cheat\":{\"on\":false,\"day\":\"2026-12-04\",\"over\":900,\"deficit\":0,\"remaining\":0}}")).getAsJsonObject());
        assertEquals("nomd's cheat meal changed on 2026-12-06. Cheat meal of 2026-12-04 (900 kcal over its budget): it is paid off.", changed);
        assertEquals("In nomd, no cheat meal concerns the day 2026-12-06 any more: its budget is not lowered by one.",
                WebhookText.text(com.google.gson.JsonParser.parseString(FakeNomd.event("x", "diary.cheat.changed", "2026-12-06",
                        "{\"cheat\":{\"on\":false}}")).getAsJsonObject()));
        String week = WebhookText.text(com.google.gson.JsonParser.parseString(FakeNomd.event("x", "summary.weekly", "2026-12-07",
                "{\"from\":\"2026-12-01\",\"to\":\"2026-12-07\",\"cheatMeals\":[\"2026-12-04\"]}")).getAsJsonObject());
        assertTrue(week.endsWith(" Cheat meal days: 2026-12-04."), week);
        String entry = WebhookText.entries(List.of(com.google.gson.JsonParser.parseString(FakeNomd.event("x", "diary.entry.added", "2026-12-04",
                "{\"cheatMeal\":true,\"grams\":300,\"food\":{\"name\":\"Pizza\"},\"energy\":800}")).getAsJsonObject()));
        assertTrue(entry.startsWith("nomd's diary on 2026-12-04 (the user's cheat meal day), logged: 300 g Pizza"), entry);
        // a day not finished yet is told as one: what is logged so far
        assertEquals("nomd wrote its evaluation of the day 2026-12-04 so far (the day is not finished: more may be eaten):\nLow on protein.",
                WebhookText.text(com.google.gson.JsonParser.parseString(FakeNomd.event("x", "diary.evaluation.unfinished", "2026-12-04",
                        "{\"text\":\"Low on protein.\"}")).getAsJsonObject()));
        assertEquals("diary_evaluation_unfinished", WebhookText.kind("diary.evaluation.unfinished"));
        assertEquals("nomd recorded weight 72.4 kg, measured 2026-12-04T07:10:00Z (manual).",
                WebhookText.text(com.google.gson.JsonParser.parseString(FakeNomd.event("x", "biometric.recorded", "2026-12-04",
                        "{\"id\":\"b1\",\"metric\":\"weight\",\"value\":72.4,\"unit\":\"kg\",\"measuredAt\":\"2026-12-04T07:10:00Z\","
                                + "\"origin\":\"manual\"}")).getAsJsonObject()));
        assertEquals("nomd recorded a body photo, measured 2026-12-04T07:10:00Z (manual).",
                WebhookText.text(com.google.gson.JsonParser.parseString(FakeNomd.event("x", "biometric.recorded", "2026-12-04",
                        "{\"id\":\"b2\",\"metric\":\"body_photo\",\"measuredAt\":\"2026-12-04T07:10:00Z\",\"origin\":\"manual\"}"))
                        .getAsJsonObject()));
    }
}
