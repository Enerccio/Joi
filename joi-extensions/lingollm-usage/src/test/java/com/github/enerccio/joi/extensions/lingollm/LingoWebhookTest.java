package com.github.enerccio.joi.extensions.lingollm;

import com.github.enerccio.joi.domain.model.impl.Joi;
import com.github.enerccio.joi.extensions.ExtensionConfig;
import com.github.enerccio.joi.extensions.ExtensionHook;
import com.github.enerccio.joi.extensions.ExtensionSettings;
import com.github.enerccio.joi.extensions.JoiExtensionContext;
import com.github.enerccio.joi.extensions.ToolProvider;
import com.github.enerccio.llm.commons.domain.webhook.WebhookSender;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** LingoLLM's webhooks: the calls checked and the events told to her, with a fake context of Joi and calls signed as LingoLLM signs them. */
class LingoWebhookTest {

    static final String SECRET = "whsec_test";
    private static final String GERMAN = "{\"id\":\"p1\",\"name\":\"German at work\",\"language\":\"GERMAN\"}";
    private static final String JAPANESE = "{\"id\":\"p2\",\"name\":null,\"language\":\"JAPANESE\"}";

    private volatile ExtensionConfig config = ExtensionConfig.empty();
    private final List<ExtensionSettings> settings = new CopyOnWriteArrayList<>();
    private final List<ToolProvider> providers = new CopyOnWriteArrayList<>();
    private final List<ExtensionHook> hooks = new CopyOnWriteArrayList<>();
    /** What was told to her: kind, text, payload. */
    private final List<List<String>> told = new CopyOnWriteArrayList<>();
    private Joi joi;
    private LingoUsageExtension extension;

    private JoiExtensionContext context() {
        return (JoiExtensionContext) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[] {JoiExtensionContext.class},
                (_, method, args) -> switch (method.getName()) {
                    case "owner" -> "lingollm-usage";
                    case "log" -> LoggerFactory.getLogger("extension.lingollm-usage");
                    case "settings" -> config;
                    case "declareSettings" -> settings.add((ExtensionSettings) args[0]) ? null : null;
                    case "declareTool" -> null;
                    case "offerTools" -> providers.add((ToolProvider) args[0]) ? null : null;
                    case "addHook" -> hooks.add((ExtensionHook) args[0]) ? null : null;
                    case "assistantsWithData" -> List.of();
                    case "asUserOf" -> ((Callable<?>) args[1]).call();
                    case "tell" -> {
                        told.add(List.of((String) args[1], (String) args[2], String.valueOf(args[3])));
                        yield true;
                    }
                    default -> throw new UnsupportedOperationException(method.getName());
                });
    }

    @BeforeEach
    void setUp() {
        joi = new Joi();
        joi.setId(7L);
        extension = new LingoUsageExtension(LingoClient::new);
        extension.onJoiLoad(null, context());
    }

    @AfterEach
    void tearDown() {
        extension.onJoiUnload(null, null);
    }

    private void configure(String events) {
        Map<String, String> values = new HashMap<>(Map.of(LingoUsageExtension.WEBHOOK_SECRET, SECRET));
        if (events != null) {
            values.put(LingoUsageExtension.WEBHOOK_EVENTS, events);
        }
        config = new ExtensionConfig(values, Map.of());
    }

    private static long now() {
        return System.currentTimeMillis() / 1000;
    }

    static String event(String id, String type, String data) {
        return "{\"id\":\"" + id + "\",\"type\":\"" + type + "\",\"version\":1,\"createdAt\":\"2026-12-09T19:30:00.000Z\",\"user\":\"admin\","
                + "\"day\":\"2026-12-09\",\"data\":" + data + "}";
    }

    /** The POST LingoLLM sends: its headers, signed by the platform's own {@link WebhookSender#sign}. */
    static ExtensionHook.Call delivery(String secret, long timestamp, String body) {
        var json = JsonParser.parseString(body).getAsJsonObject();
        return new ExtensionHook.Call("POST", Map.of("content-type", "application/json", "x-lingollm-event", json.get("type").getAsString(),
                "x-lingollm-delivery", json.get("id").getAsString(), "x-lingollm-timestamp", Long.toString(timestamp),
                "x-lingollm-signature", WebhookSender.sign(secret, timestamp, body)), Map.of(), body.getBytes(StandardCharsets.UTF_8));
    }

    private ExtensionHook.Answer deliver(String body) throws Exception {
        return hooks.getFirst().handle(joi, delivery(SECRET, now(), body));
    }

    private static String answer(String profile, String name, String reading, boolean correct, String before, String after, String source) {
        return "{\"profile\":" + profile + ",\"item\":{\"type\":\"WORD\",\"id\":\"i-" + name + "\",\"name\":\"" + name + "\",\"reading\":\""
                + reading + "\"},\"direction\":\"FORWARD\",\"grade\":\"" + (correct ? "NORMAL" : "FAIL") + "\",\"correct\":" + correct
                + ",\"levelBefore\":\"" + before + "\",\"levelAfter\":\"" + after + "\",\"source\":\"" + source + "\"}";
    }

    @Test
    void itAddsAWebhookAndAsksForItsSecretAndEventsWithoutChangingTheFunctions() throws Exception {
        assertEquals(List.of("webhook"), hooks.stream().map(ExtensionHook::name).toList());
        assertTrue(ExtensionHook.NAME.matcher(hooks.getFirst().name()).matches());
        assertTrue(settings.getFirst().field(LingoUsageExtension.WEBHOOK_SECRET).secret());
        assertFalse(settings.getFirst().field(LingoUsageExtension.WEBHOOK_EVENTS).secret());
        // the webhook needs only its secret: no address or key, and she is offered no functions for it
        configure(null);
        assertTrue(providers.getFirst().tools(joi).isEmpty());
        assertEquals(200, deliver(event("ev-1", "streak.at_risk", "{\"profiles\":[" + GERMAN.replace("}", ",\"streak\":12}") + "]}")).status());
        extension.webhook().drain();
        assertEquals(1, told.size());
        assertTrue(providers.getFirst().tools(joi).isEmpty());
    }

    @Test
    void aSignedFreshCallIsTakenAndAWrongOrStaleOneIsRefused() throws Exception {
        String body = event("ev-1", "reviews.due", "{\"review\":3,\"profiles\":[" + GERMAN.replace("}", ",\"review\":3,\"learn\":0}") + "]}");
        // no secret in Joi: refused
        assertEquals(403, hooks.getFirst().handle(joi, delivery(SECRET, now(), body)).status());
        configure(null);
        assertEquals(401, hooks.getFirst().handle(joi, delivery("another", now(), body)).status());
        assertEquals(401, hooks.getFirst().handle(joi, delivery(SECRET, now() - 600, body)).status());
        assertEquals(405, hooks.getFirst().handle(joi, new ExtensionHook.Call("GET", Map.of(), Map.of(), null)).status());
        extension.webhook().drain();
        assertTrue(told.isEmpty());
        assertEquals(200, deliver(body).status());
        extension.webhook().drain();
        assertEquals(1, told.size());

        byte[] bytes = "{}".getBytes(StandardCharsets.UTF_8);
        assertEquals(null, LingoWebhook.verify("s", "1000", LingoWebhook.sign("s", "1000", bytes), bytes, 1300));
        assertEquals("The timestamp is too old or too new", LingoWebhook.verify("s", "1000", LingoWebhook.sign("s", "1000", bytes), bytes, 1301));
        assertEquals("The signature is wrong", LingoWebhook.verify("s", "1000", LingoWebhook.sign("t", "1000", bytes), bytes, 1000));
    }

    @Test
    void anEventSentAgainIsToldOnceAndAPingOrAnUnknownTypeIsAnsweredWithNoEvent() throws Exception {
        configure(null);
        String body = event("ev-1", "practice.synced", "{\"profile\":" + JAPANESE + ",\"service\":\"WaniKani\",\"reviews\":20,\"itemsUpdated\":5}");
        assertEquals("Received", deliver(body).text());
        assertEquals("Seen before", deliver(body).text());
        assertEquals("Pong", deliver(event("ev-2", "ping", "{\"message\":\"Test\"}")).text());
        assertEquals("Type not known", deliver(event("ev-3", "something.new", "{}")).text());
        extension.webhook().drain();
        assertEquals(1, told.size());
        assertEquals("practice_synced", told.getFirst().get(0));
        assertEquals("LingoLLM synchronized WaniKani for Japanese: 20 answers there, 5 items whose level moved.", told.getFirst().get(1));
    }

    @Test
    void answersInARowAreToldAsOneStudySessionAndAnotherEventTellsThemFirst() throws Exception {
        configure(null);
        deliver(event("a1", "study.answered", answer(GERMAN, "Katze", "", true, "NONE", "APPRENTICE_1", "LESSON")));
        deliver(event("a2", "study.answered", answer(GERMAN, "Hund", "", false, "GURU_1", "APPRENTICE_4", "STUDY")));
        deliver(event("a3", "study.answered", answer(GERMAN, "Hund", "", false, "APPRENTICE_4", "APPRENTICE_4", "STUDY")));
        deliver(event("a4", "study.answered", answer(JAPANESE, "猫", "ねこ", true, "ENLIGHTENED", "BURNED", "STUDY")));
        // a lesson finished: the answers before it are told first, as one event
        deliver(event("l1", "lesson.finished", "{\"profile\":" + GERMAN + ",\"lesson\":{\"id\":\"l\",\"title\":\"Animals\",\"kind\":\"NEW_ITEMS\","
                + "\"day\":\"2026-12-09\"},\"items\":5,\"correct\":4,\"judged\":5}"));
        extension.webhook().drain();
        assertEquals(2, told.size(), told.toString());
        assertEquals("studied", told.get(0).get(0));
        assertEquals("""
                The user studied in LingoLLM:
                - German at work (German): 3 answers, 1 right (1 in a lesson, 2 in the Study tab). Wrong: Hund. SRS: 1 item started, 1 down a level.
                - Japanese: 1 answer, 1 right. SRS: 1 up a level, 1 burned (learned for good).""", told.get(0).get(1));
        assertTrue(told.get(0).get(2).contains("\"a4\""));
        assertEquals("lesson_finished", told.get(1).get(0));
        assertEquals("The user finished the lesson \"Animals\" (new items) in LingoLLM, German at work (German): 5 items, 4 of 5 exercises right.",
                told.get(1).get(1));

        // alone, they wait for the quiet time and are told at the unload at the latest
        told.clear();
        deliver(event("a5", "study.answered", answer(JAPANESE, "犬", "いぬ", false, "APPRENTICE_2", "APPRENTICE_1", "STUDY")));
        extension.webhook().drain();
        assertEquals("""
                The user studied in LingoLLM:
                - Japanese: 1 answer, 0 right. Wrong: 犬 (いぬ). SRS: 1 down a level.""", told.getFirst().get(1));
    }

    @Test
    void onlyTheTypesSheIsSetToHearOfBecomeEvents() throws Exception {
        configure("summary.*, lesson.finished");
        assertEquals("Not one she hears of", deliver(event("a1", "study.answered", answer(GERMAN, "Katze", "", true, "NONE", "APPRENTICE_1", "STUDY"))).text());
        assertEquals("Received", deliver(event("w1", "summary.weekly", "{\"from\":\"2026-11-30\",\"to\":\"2026-12-06\",\"profiles\":[]}")).text());
        extension.webhook().drain();
        assertEquals(List.of("summary_weekly"), told.stream().map(t -> t.getFirst()).toList());
    }

    @Test
    void theOtherEventsReadAsFacts() {
        assertEquals("The user finished the test \"N4 grammar\" (grade) in LingoLLM, Japanese: score 7.5 of 10; of 10 questions 7 right, 1 partly; "
                        + "the test gives the level B1.",
                text(event("t", "test.finished", "{\"profile\":" + JAPANESE + ",\"test\":{\"id\":\"t\",\"name\":\"N4 grammar\",\"type\":\"GRADE\"},"
                        + "\"resultId\":\"r\",\"score\":7.5,\"maxScore\":10,\"questions\":10,\"correct\":7,\"partial\":1,\"level\":\"B1\"}")));
        assertEquals("LingoLLM graded the user's translation about \"At the station\" (level A2), German at work (German): score 8 of 10; "
                        + "sentences: 2 correct, 1 partly right.\nLingoLLM's summary: Mostly right.",
                text(event("x", "translation.graded", "{\"profile\":" + GERMAN + ",\"id\":\"x\",\"topic\":\"At the station\",\"level\":\"A2\","
                        + "\"score\":8,\"maxScore\":10,\"answered\":3,\"verdicts\":[\"CORRECT\",\"PARTIAL\",\"CORRECT\"],\"summary\":\"Mostly right.\"}")));
        assertEquals("In LingoLLM 23 reviews wait now: German at work (German) 3 reviews and 5 new items; Japanese 20 reviews.",
                text(event("x", "reviews.due", "{\"review\":23,\"profiles\":[" + GERMAN.replace("}", ",\"review\":3,\"learn\":5}") + ","
                        + JAPANESE.replace("}", ",\"review\":20,\"learn\":0}") + "]}")));
        assertEquals("Nothing is done in LingoLLM today yet for Japanese (a streak of 1 day).",
                text(event("x", "streak.at_risk", "{\"profiles\":[" + JAPANESE.replace("}", ",\"streak\":1}") + "]}")));
        assertEquals("""
                        The user's week in LingoLLM, 2026-11-30 to 2026-12-06:
                        - Japanese: 5 of 7 days active, 2 lessons, 140 answers (120 right), 30 on WaniKani or Bunpro, a streak of 12 days""",
                text(event("x", "summary.weekly", "{\"from\":\"2026-11-30\",\"to\":\"2026-12-06\",\"profiles\":[" + JAPANESE.replace("}",
                        ",\"daysActive\":5,\"lessons\":2,\"answers\":140,\"correct\":120,\"outsideReviews\":30,\"streak\":12}") + "]}")));
    }

    private static String text(String body) {
        return WebhookText.text(JsonParser.parseString(body).getAsJsonObject());
    }
}
