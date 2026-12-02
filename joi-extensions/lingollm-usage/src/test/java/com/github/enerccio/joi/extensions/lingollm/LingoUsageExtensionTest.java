package com.github.enerccio.joi.extensions.lingollm;

import com.github.enerccio.joi.domain.model.impl.Joi;
import com.github.enerccio.joi.domain.tools.ToolPermission;
import com.github.enerccio.joi.domain.tools.ToolScope;
import com.github.enerccio.joi.extensions.ExtensionConfig;
import com.github.enerccio.joi.extensions.ExtensionSettings;
import com.github.enerccio.joi.extensions.ExtensionTool;
import com.github.enerccio.joi.extensions.JoiExtensionContext;
import com.github.enerccio.joi.extensions.ToolProvider;
import com.github.enerccio.llm.commons.domain.service.function.FunctionDefinition;
import com.github.enerccio.llm.commons.domain.service.function.FunctionSet;
import com.google.gson.JsonObject;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import java.lang.reflect.Proxy;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What the extension registers in Joi, what its functions do and how her alerts go off, with a fake context of Joi and a fake LingoLLM. */
class LingoUsageExtensionTest {

    /** What the extension told her. */
    record Told(Joi joi, String kind, String text, JsonObject payload) {
    }

    private FakeLingo lingo;
    private volatile ExtensionConfig config = ExtensionConfig.empty();
    private final List<ExtensionSettings> settings = new CopyOnWriteArrayList<>();
    private final List<ExtensionTool> tools = new CopyOnWriteArrayList<>();
    private final List<ToolProvider> providers = new CopyOnWriteArrayList<>();
    private final List<Told> told = new CopyOnWriteArrayList<>();
    /** The extension's data on the assistant, as Joi keeps it. */
    private volatile JsonObject data = new JsonObject();
    private Joi joi;
    private LingoUsageExtension extension;

    /** The part of Joi's context the extension uses. */
    private JoiExtensionContext context() {
        return (JoiExtensionContext) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[] {JoiExtensionContext.class},
                (_, method, args) -> switch (method.getName()) {
                    case "owner" -> "lingollm-usage";
                    case "log" -> LoggerFactory.getLogger("extension.lingollm-usage");
                    case "settings" -> config;
                    case "declareSettings" -> settings.add((ExtensionSettings) args[0]) ? null : null;
                    case "declareTool" -> tools.add((ExtensionTool) args[0]) ? null : null;
                    case "offerTools" -> providers.add((ToolProvider) args[0]) ? null : null;
                    case "data" -> data.deepCopy();
                    case "saveData" -> {
                        data = args[1] == null ? new JsonObject() : ((JsonObject) args[1]).deepCopy();
                        yield null;
                    }
                    case "assistantsWithData" -> data.isEmpty() ? List.of() : List.of(joi);
                    case "asUserOf" -> ((Callable<?>) args[1]).call();
                    case "tell" -> told.add(new Told((Joi) args[0], (String) args[1], (String) args[2], (JsonObject) args[3]));
                    default -> throw new UnsupportedOperationException(method.getName());
                });
    }

    @BeforeEach
    void setUp() throws Exception {
        lingo = new FakeLingo();
        joi = new Joi();
        joi.setId(7L);
    }

    private void load(Clock clock) {
        extension = new LingoUsageExtension(LingoClient::new, clock);
        extension.onJoiLoad(null, context());
    }

    @AfterEach
    void tearDown() {
        if (extension != null) {
            extension.onJoiUnload(null, null);
        }
        lingo.close();
    }

    private void configure() {
        config = new ExtensionConfig(Map.of(LingoUsageExtension.URL, lingo.url(), LingoUsageExtension.API_KEY, FakeLingo.KEY),
                Map.of(LingoUsageExtension.URL, ToolScope.USER, LingoUsageExtension.API_KEY, ToolScope.USER));
    }

    private static String call(FunctionDefinition definition, String arguments) throws Exception {
        return FunctionSet.bind(List.of(definition), definition).call(definition.getName(), arguments, Executors.newVirtualThreadPerTaskExecutor(),
                () -> false).get(30, TimeUnit.SECONDS);
    }

    private FunctionDefinition function(String name) throws Exception {
        return providers.getFirst().tools(joi).stream().filter(f -> f.getName().equals(name)).findFirst().orElseThrow();
    }

    private static final Clock UTC = Clock.system(ZoneOffset.UTC);

    @Test
    void itAsksForTheAddressAndAKeyAndOffersNothingUntilTheyAreSet() throws Exception {
        load(UTC);
        assertEquals(1, settings.size());
        assertFalse(settings.getFirst().field("url").secret());
        assertTrue(settings.getFirst().field("apiKey").secret());
        assertEquals(List.of("lingollm_profiles", "lingollm_usage", "lingollm_alerts", "lingollm_notes", "lingollm_write_note"), tools.stream().map(ExtensionTool::function).toList());
        assertTrue(tools.stream().allMatch(tool -> tool.fallback() == ToolPermission.ALLOW));
        assertTrue(providers.getFirst().tools(joi).isEmpty());

        configure();
        assertEquals(List.of("lingollm_profiles", "lingollm_usage", "lingollm_alerts", "lingollm_notes", "lingollm_write_note"),
                providers.getFirst().tools(joi).stream().map(FunctionDefinition::getName).toList());
    }

    @Test
    void sheSeesTheProfilesAndWhatWasLearned() throws Exception {
        load(UTC);
        configure();
        String profiles = call(function("lingollm_profiles"), "{}");
        assertTrue(profiles.contains("日本語 — JAPANESE — B1 — p-ja (the one LingoLLM opens)"), profiles);
        assertTrue(profiles.contains("Note: Kanji first"), profiles);
        assertTrue(profiles.contains("Deutsch — GERMAN — level not set — p-de"), profiles);

        String today = call(function("lingollm_usage"), "{\"days\":1}");
        assertTrue(today.startsWith("On 2026-12-02:"), today);
        assertTrue(today.contains("- 日本語 (JAPANESE): 1 login, 2 lessons finished, 42 answers graded (38 right, 4 wrong), "
                + "5 items learned for the first time, 12 SRS level ups, 1 SRS level down, 1 test started, 6 chat messages written; "
                + "login streak 12 days"), today);
        assertTrue(today.contains("- Deutsch (GERMAN): nothing; login streak 0 days"), today);
        assertFalse(today.contains("By day"), today);

        String week = call(function("lingollm_usage"), "{}");
        assertEquals("GET usage?days=7", lingo.requests().getLast());
        assertTrue(week.startsWith("From 2026-11-26 to 2026-12-02:"), week);
        assertTrue(week.contains("By day:\n  2026-12-01: 1 lesson finished (日本語)"), week);
        assertFalse(week.contains("2026-11-26:"), week);

        String german = call(function("lingollm_usage"), "{\"profile\":\"german\",\"days\":3}");
        assertEquals("GET languages/p-de/usage?days=3", lingo.requests().getLast());
        assertTrue(german.startsWith("Deutsch (GERMAN), from 2026-11-30 to 2026-12-02: 3 logins, 1 lesson finished; login streak 3 days"), german);

        ExecutionException unknown = assertThrows(ExecutionException.class, () -> call(function("lingollm_usage"), "{\"profile\":\"French\"}"));
        assertTrue(unknown.getCause().getMessage().contains("No profile \"French\""), unknown.getCause().getMessage());
    }

    @Test
    void sheWritesReadsChangesAndDeletesTheNotesOfAProfile() throws Exception {
        configure();
        load(UTC);
        FunctionDefinition notes = function("lingollm_notes");
        FunctionDefinition write = function("lingollm_write_note");
        assertTrue(call(notes, "{\"action\":\"list\",\"profile\":\"German\"}").contains("has no notes"));

        String written = call(write, "{\"action\":\"write\",\"profile\":\"Deutsch\",\"title\":\"Dativ\",\"category\":\"grammar\","
                + "\"text\":\"mit, nach, aus, zu, von, bei\",\"forLessonPlanner\":true}");
        assertTrue(written.startsWith("Written."), written);
        assertTrue(written.contains("Dativ — GRAMMAR — n-1"), written);
        assertTrue(written.contains("given to the lesson planner"), written);
        call(write, "{\"action\":\"write\",\"profile\":\"GERMAN\",\"title\":\"Words of the kitchen\",\"category\":\"WORDS\"}");

        String list = call(notes, "{\"action\":\"list\",\"profile\":\"german\"}");
        assertTrue(list.indexOf("Words of the kitchen") < list.indexOf("Dativ"), list);
        assertTrue(list.contains("mit, nach, aus"), list);
        String grammar = call(notes, "{\"action\":\"list\",\"profile\":\"german\",\"category\":\"GRAMMAR\"}");
        assertFalse(grammar.contains("kitchen"), grammar);

        String changed = call(write, "{\"action\":\"change\",\"profile\":\"german\",\"id\":\"n-1\",\"text\":\"mit, nach, aus, zu, von, bei, seit\"}");
        assertTrue(changed.contains("seit"), changed);
        assertTrue(lingo.bodies.getLast().startsWith("PATCH {\"text\":"), lingo.bodies.getLast());
        assertTrue(call(notes, "{\"action\":\"read\",\"profile\":\"german\",\"id\":\"n-1\"}").endsWith("mit, nach, aus, zu, von, bei, seit"));
        call(write, "{\"action\":\"change\",\"profile\":\"german\",\"id\":\"n-1\",\"text\":\"\"}");
        assertTrue(lingo.bodies.getLast().equals("PATCH {\"text\":null}"), lingo.bodies.getLast());

        assertTrue(call(write, "{\"action\":\"delete\",\"profile\":\"german\",\"id\":\"n-2\"}").contains("trash"));
        assertFalse(lingo.notes.containsKey("n-2"));

        ExecutionException noTitle = assertThrows(ExecutionException.class,
                () -> call(write, "{\"action\":\"write\",\"profile\":\"german\",\"text\":\"x\"}"));
        assertTrue(noTitle.getCause().getMessage().contains("needs a title"), noTitle.getCause().getMessage());
        ExecutionException badCategory = assertThrows(ExecutionException.class,
                () -> call(write, "{\"action\":\"write\",\"profile\":\"german\",\"title\":\"x\",\"category\":\"KANJI\"}"));
        assertTrue(badCategory.getCause().getMessage().contains("GRAMMAR, WORDS, OTHER"), badCategory.getCause().getMessage());
        ExecutionException unknown = assertThrows(ExecutionException.class,
                () -> call(notes, "{\"action\":\"read\",\"profile\":\"german\",\"id\":\"n-9\"}"));
        assertTrue(unknown.getCause().getMessage().contains("404"), unknown.getCause().getMessage());
    }

    @Test
    void aKeyWithoutWriteReadsTheNotesButIsToldItCannotWriteThem() throws Exception {
        config = new ExtensionConfig(Map.of(LingoUsageExtension.URL, lingo.url(), LingoUsageExtension.API_KEY, FakeLingo.READ_KEY),
                Map.of(LingoUsageExtension.URL, ToolScope.USER, LingoUsageExtension.API_KEY, ToolScope.USER));
        load(UTC);
        assertTrue(call(function("lingollm_notes"), "{\"action\":\"list\",\"profile\":\"german\"}").contains("has no notes"));
        ExecutionException refused = assertThrows(ExecutionException.class,
                () -> call(function("lingollm_write_note"), "{\"action\":\"write\",\"profile\":\"german\",\"title\":\"x\"}"));
        assertTrue(refused.getCause().getMessage().contains("403"), refused.getCause().getMessage());
        assertTrue(refused.getCause().getMessage().contains("WRITE"), refused.getCause().getMessage());
        assertTrue(lingo.notes.isEmpty());
    }

    @Test
    void aWrongKeyIsSaidPlainly() throws Exception {
        load(UTC);
        config = new ExtensionConfig(Map.of(LingoUsageExtension.URL, lingo.url() + "/api/v1/", LingoUsageExtension.API_KEY, "wrong"), Map.of());
        ExecutionException failed = assertThrows(ExecutionException.class, () -> call(function("lingollm_profiles"), "{}"));
        assertTrue(failed.getCause().getMessage().contains("does not take the key (401)"), failed.getCause().getMessage());
    }

    @Test
    void sheSetsListsAndRemovesAlerts() throws Exception {
        load(UTC);
        configure();
        FunctionDefinition alerts = function("lingollm_alerts");
        assertTrue(alerts.getDescription().contains("zone Z"), alerts.getDescription());
        assertEquals("You have no alerts.", call(alerts, "{\"action\":\"list\"}"));

        String added = call(alerts, "{\"action\":\"add\",\"cron\":\"0 21 * * *\",\"note\":\"remind about kanji\"}");
        assertTrue(added.matches("Alert [0-9a-f]{8} set \\(0 21 \\* \\* \\*\\): it goes off first on .* 21:00\\."), added);
        String id = added.substring(6, 14);
        assertEquals("0 0 21 * * *", Alerts.read(data).getFirst().cron());
        assertEquals("remind about kanji", Alerts.read(data).getFirst().note());
        assertEquals(1, extension.alerts().timed());

        String list = call(alerts, "{\"action\":\"list\"}");
        assertTrue(list.contains("- " + id + " — 0 21 * * * — "), list);
        assertTrue(list.contains("21:00 — remind about kanji"), list);

        // too often, not cron, unknown id
        assertTrue(assertThrows(ExecutionException.class, () -> call(alerts, "{\"action\":\"add\",\"cron\":\"*/5 * * * *\"}"))
                .getCause().getMessage().contains("more often than once an hour"));
        assertTrue(assertThrows(ExecutionException.class, () -> call(alerts, "{\"action\":\"add\",\"cron\":\"at nine\"}"))
                .getCause().getMessage().contains("Not a cron expression"));
        assertTrue(assertThrows(ExecutionException.class, () -> call(alerts, "{\"action\":\"remove\",\"id\":\"nope\"}"))
                .getCause().getMessage().contains("your alerts: " + id));

        assertEquals("Alert " + id + " removed.", call(alerts, "{\"action\":\"remove\",\"id\":\"" + id + "\"}"));
        assertTrue(data.isEmpty(), data.toString());
        assertEquals(0, extension.alerts().timed());
    }

    @Test
    void anAlertTellsHerWhatWasDoneTodayOrThatNothingWasOrWhyItCouldNotCheck() throws Exception {
        load(UTC);
        configure();
        extension.alertsAction(joi, "add", "30 20 * * MON-FRI", "praise or nudge", null);
        Alerts.Alert alert = Alerts.read(data).getFirst();

        extension.alertWentOff(joi, alert);
        assertEquals(1, told.size());
        Told event = told.getFirst();
        assertEquals("usage_alert", event.kind());
        assertEquals(alert.id(), event.payload().get("alert").getAsString());
        assertTrue(event.text().startsWith("Your LingoLLM alert " + alert.id() + " (30 20 * * MON-FRI) went off. You set it for: praise or nudge."),
                event.text());
        assertTrue(event.text().contains("What the user did in LingoLLM today. On 2026-12-02:\n- 日本語 (JAPANESE): 1 login, 2 lessons finished"),
                event.text());
        assertEquals("GET usage?days=1", lingo.requests().getLast());

        lingo.idle = true;
        extension.alertWentOff(joi, alert);
        assertTrue(told.getLast().text().contains("- 日本語 (JAPANESE): nothing; login streak 0 days"), told.getLast().text());

        config = new ExtensionConfig(Map.of(LingoUsageExtension.URL, "http://127.0.0.1:1", LingoUsageExtension.API_KEY, FakeLingo.KEY), Map.of());
        extension.alertWentOff(joi, alert);
        assertTrue(told.getLast().text().contains("LingoLLM could not be checked: LingoLLM could not be reached"), told.getLast().text());

        // an alert removed meanwhile says nothing
        extension.alertsAction(joi, "remove", null, null, alert.id());
        int before = told.size();
        extension.alertWentOff(joi, alert);
        assertEquals(before, told.size());
    }

    @Test
    void theAlertsAreTimedAgainWhenTheExtensionIsLoadedAndGoOffAtTheirTime() throws Exception {
        configure();
        // her alert, stored before: 21:00 every day; the clock is a second before it
        Instant ninePm = LocalDate.now(ZoneOffset.UTC).atTime(20, 59, 59).toInstant(ZoneOffset.UTC);
        Clock clock = Clock.offset(UTC, Duration.between(Instant.now(), ninePm));
        data = Alerts.write(new JsonObject(), List.of(new Alerts.Alert("a1b2c3d4", "0 0 21 * * *", null, ninePm.toString())));

        load(clock);
        assertEquals(1, extension.alerts().timed());
        long until = System.currentTimeMillis() + 10_000;
        while (told.isEmpty() && System.currentTimeMillis() < until) {
            Thread.sleep(50);
        }
        assertEquals(1, told.size());
        assertTrue(told.getFirst().text().startsWith("Your LingoLLM alert a1b2c3d4 (0 21 * * *) went off.\n"), told.getFirst().text());
        // and it waits for tomorrow
        Thread.sleep(200);
        assertEquals(1, extension.alerts().timed());
        ZonedDateTime next = extension.alerts().next(Alerts.read(data).getFirst());
        assertNotNull(next);
        assertEquals(21, next.getHour());

        extension.onJoiUnload(null, null);
        extension = null;
    }
}
