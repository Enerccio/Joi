package com.github.enerccio.joi.extensions.nomd;

import com.github.enerccio.joi.domain.model.impl.Joi;
import com.github.enerccio.joi.domain.tools.ToolPermission;
import com.github.enerccio.joi.domain.tools.ToolScope;
import com.github.enerccio.joi.extensions.ExtensionConfig;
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
    private Joi joi;
    /** The images of the turn, as Joi gives them. */
    private List<ExtensionTurn.Image> images = List.of();

    /** The part of Joi's context the extension uses. */
    private JoiExtensionContext context() {
        return (JoiExtensionContext) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[] {JoiExtensionContext.class},
                (_, method, args) -> switch (method.getName()) {
                    case "owner" -> "nomd";
                    case "log" -> LoggerFactory.getLogger("extension.nomd");
                    case "settings" -> config;
                    case "declareSettings" -> settings.add((ExtensionSettings) args[0]) ? null : null;
                    case "declareTool" -> tools.add((ExtensionTool) args[0]) ? null : null;
                    case "offerTools" -> providers.add((ToolProvider) args[0]) ? null : null;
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
        new NomdExtension(NomdClient::new).onJoiLoad(null, context());
    }

    @AfterEach
    void tearDown() {
        nomd.close();
    }

    private void configure(String key) {
        config = new ExtensionConfig(Map.of(NomdExtension.URL, nomd.url(), NomdExtension.API_KEY, key),
                Map.of(NomdExtension.URL, ToolScope.USER, NomdExtension.API_KEY, ToolScope.USER));
    }

    private String call(String name, String arguments) throws Exception {
        FunctionDefinition definition = providers.getFirst().tools(joi, turn).stream().filter(f -> f.getName().equals(name)).findFirst().orElseThrow();
        return FunctionSet.bind(List.of(definition), definition).call(name, arguments, Executors.newVirtualThreadPerTaskExecutor(), () -> false)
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
        assertTrue(failure("nomd_diary", "{\"day\":\"last friday\"}").contains("today, yesterday or YYYY-MM-DD"));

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
}
