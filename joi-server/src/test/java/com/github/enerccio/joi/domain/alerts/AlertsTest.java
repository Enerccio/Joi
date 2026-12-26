package com.github.enerccio.joi.domain.alerts;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.github.enerccio.joi.domain.chat.AlertTools;
import com.github.enerccio.joi.domain.chat.ChatService;
import com.github.enerccio.joi.domain.chat.turn.TurnInput;
import com.github.enerccio.joi.domain.events.AssistantEvents;
import com.github.enerccio.joi.domain.extensions.JoiExtensionLoader;
import com.github.enerccio.joi.domain.extensions.JoiExtensions;
import com.github.enerccio.joi.domain.model.impl.Joi;
import com.github.enerccio.joi.domain.model.impl.QueuedEvent;
import com.github.enerccio.joi.domain.model.impl.ToolMetadata;
import com.github.enerccio.joi.domain.service.AlertService;
import com.github.enerccio.joi.domain.service.JoiService;
import com.github.enerccio.joi.domain.service.QueuedEventService;
import com.github.enerccio.joi.domain.service.ToolMetadataService;
import com.github.enerccio.joi.domain.service.impl.AlertServiceImpl;
import com.github.enerccio.joi.domain.tools.ToolPermission;
import com.github.enerccio.joi.domain.tools.ToolScope;
import com.github.enerccio.joi.extensions.ExtensionTool;
import com.github.enerccio.joi.extensions.JoiExtension;
import com.github.enerccio.joi.extensions.JoiExtensionContext;
import com.github.enerccio.joi.ui.dialogs.joi.JoiEventsPart;
import com.github.enerccio.joi.ui.dialogs.joi.JoiEventsPartAccess;
import com.github.enerccio.llm.commons.domain.service.function.FunctionDefinition;
import com.github.enerccio.llm.commons.domain.service.function.FunctionSet;
import com.github.enerccio.llm.commons.test.PlatformTestBase;
import com.github.enerccio.llm.commons.test.llm.MockLLMResponse;
import com.google.gson.JsonParser;
import com.vaadin.flow.component.UI;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.osgi.framework.Bundle;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;

import java.lang.reflect.Proxy;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Her alerts end to end: she sets one in her turn (checked against her functions now), they are listed and removed, and one that goes
 * off calls the function of an extension outside a turn and leaves her an event with its answer; a reminder, a function denied
 * meanwhile, a one-time alert removed once it went off, one timed by the real timer, one missed while the server was down, and her
 * dialog's Events tab.
 */
class AlertsTest extends PlatformTestBase {

    private static final String OWNER = "alert-ext";
    private static final ExtensionTool SHELF = new ExtensionTool("test_shelf", "The shelf", "Lists the books", ToolPermission.ALLOW);

    @Autowired
    private ChatService chatService;
    @Autowired
    private AlertService alertService;
    @Autowired
    private AlertServiceImpl alertServiceImpl;
    @Autowired
    private JoiService joiService;
    @Autowired
    private QueuedEventService queuedEvents;
    @Autowired
    private JoiExtensions extensions;
    @Autowired
    private JoiExtensionLoader loader;
    @Autowired
    private ToolMetadataService metadataService;
    @Autowired
    private com.github.enerccio.joi.domain.service.ChatMessageService chatMessageService;
    @Autowired
    private com.github.enerccio.joi.domain.service.MessagePromptService messagePromptService;

    private Joi joi;
    private JoiExtensionContext context;
    private final List<String> shelfCalls = new CopyOnWriteArrayList<>();

    @BeforeEach
    void setUp() throws Exception {
        login();
        joi = joiService.create("Mira");
        joi.setChatModel(createAI().getId());
        joi = joiService.save(joi);
        JoiExtension extension = (JoiExtension) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[] {JoiExtension.class},
                (_, method, args) -> {
                    if (method.getName().equals("onJoiLoad")) {
                        context = (JoiExtensionContext) args[1];
                        context.declareTool(SHELF);
                        context.declareSettings(new com.github.enerccio.joi.extensions.ExtensionSettings("Shelf", "Where the shelf is",
                                List.of(com.github.enerccio.joi.extensions.ExtensionSetting.text("room", "Room", "The room of the shelf"))));
                        context.offerTools(her -> List.of(shelf(her)));
                    }
                    return null;
                });
        Bundle bundle = (Bundle) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[] {Bundle.class},
                (_, method, _) -> method.getName().equals("getSymbolicName") ? OWNER : null);
        loader.load(extension, bundle, LoggerFactory.getLogger("extension." + OWNER));
    }

    @AfterEach
    void tearDown() {
        UI.setCurrent(null);
        extensions.unregisterAll(OWNER);
    }

    /** The extension's function: the books of a shelf. It reads its settings, as an extension does, which needs her user's scope. */
    private FunctionDefinition shelf(Joi her) {
        ObjectNode schema = new ObjectMapper().createObjectNode().put("type", "object");
        schema.putObject("properties").putObject("shelf").put("type", "string");
        schema.putArray("required").add("shelf");
        return FunctionDefinition.dynamic(SHELF.function(), "Lists the books of a shelf", schema, (continuation, arguments) -> {
            try {
                context.settings(her);
            } catch (Exception e) {
                continuation.fail("No settings: " + e);
                return;
            }
            shelfCalls.add(String.valueOf(arguments.get("shelf")));
            continuation.complete("On the " + arguments.get("shelf") + " shelf: Dune, Solaris");
        });
    }

    private void chat(String text) throws Exception {
        chatService.chat(joi, new TurnInput(text, null, false, false), null).get(30, TimeUnit.SECONDS);
    }

    @Test
    void herFunctionsReadTheSameAtAnyTimeSoTheModelServerKeepsItsCache() throws Exception {
        // the definitions come before her system prompt: a text that changes with the clock makes every turn's prompt new from there
        java.time.ZoneId zone = java.time.ZoneId.of("Europe/Prague");
        try {
            alertServiceImpl.setClock(java.time.Clock.fixed(java.time.Instant.parse("2026-12-02T20:00:00Z"), zone));
            llm.enqueue(MockLLMResponse.text("Hi."));
            chat("Hello");
            alertServiceImpl.setClock(java.time.Clock.fixed(java.time.Instant.parse("2026-12-03T09:17:00Z"), zone));
            llm.enqueue(MockLLMResponse.text("Hi again."));
            chat("Hello again");
            ObjectMapper json = new ObjectMapper();
            String before = json.readTree(llm.getCompletionRequests().get(0).getRawBody()).get("tools").toString();
            String after = json.readTree(llm.getCompletionRequests().get(1).getRawBody()).get("tools").toString();
            assertThat(before).contains(AlertTools.SET_ALERT).contains("Europe/Prague");
            assertThat(after).isEqualTo(before);

            // the prompt history keeps them too, first, as the model's template writes them: a change in them shows in its diff
            var messages = chatMessageService.findLatest(joi, 1);
            String stored = messagePromptService.findByMessage(messages.getFirst()).getBuiltPrompt();
            var entries = json.readTree(stored);
            assertThat(entries.get(0).get("role").asText()).isEqualTo("functions");
            assertThat(entries.get(0).get("content").asText()).contains(AlertTools.SET_ALERT).contains("Europe/Prague");
            assertThat(entries.get(1).get("role").asText()).isEqualTo("system");
        } finally {
            alertServiceImpl.setClock(com.github.enerccio.llm.commons.utils.AppClock.INSTANCE);
        }
    }

    @Test
    void sheSetsAnAlertInHerTurnListsItAndRemovesIt() throws Exception {
        llm.enqueue(MockLLMResponse.toolCall(AlertTools.SET_ALERT,
                        "{\"when\":\"0 21 * * *\",\"note\":\"what is new on the shelf\",\"function\":\"test_shelf\",\"arguments\":{\"shelf\":\"top\"}}"),
                MockLLMResponse.text("I will look every evening."));
        chat("Check my top shelf every evening");
        String body = llm.getCompletionRequests().getFirst().getRawBody();
        assertThat(body).contains(AlertTools.SET_ALERT).contains(AlertTools.LIST_ALERTS).contains(AlertTools.REMOVE_ALERT);
        assertThat(llm.getCompletionRequests().getLast().getRawBody()).contains("set (0 21 * * *): it goes off first on");

        List<Alert> alerts = alertService.alerts(joi);
        assertThat(alerts).hasSize(1);
        Alert alert = alerts.getFirst();
        assertThat(alert.cron()).isEqualTo("0 0 21 * * *");
        assertThat(alert.call()).isEqualTo("test_shelf {\"shelf\":\"top\"}");
        assertThat(alertServiceImpl.timed()).isGreaterThanOrEqualTo(1);

        llm.enqueue(MockLLMResponse.toolCall(AlertTools.LIST_ALERTS, "{}"), MockLLMResponse.text("One alert."));
        chat("Which alerts do you have?");
        assertThat(llm.getCompletionRequests().getLast().getRawBody()).contains(alert.id() + " — 0 21 * * * — ")
                .contains("what is new on the shelf — test_shelf");

        llm.enqueue(MockLLMResponse.toolCall(AlertTools.REMOVE_ALERT, "{\"id\":\"" + alert.id() + "\"}"), MockLLMResponse.text("Removed."));
        chat("Stop it");
        assertThat(alertService.alerts(joi)).isEmpty();
        assertThat(joiService.find(joi.getId()).getAlerts()).isNull();
    }

    @Test
    void anAlertIsRefusedForAFunctionSheDoesNotHaveOrArgumentsThatDoNotFit() throws Exception {
        assertThatThrownBy(() -> alertService.add(joi, "0 21 * * *", "x", "no_such_function", null, true))
                .hasMessageContaining("not one of your functions");
        assertThatThrownBy(() -> alertService.add(joi, "0 21 * * *", "x", "test_shelf", null, true))
                .hasMessageContaining("\"shelf\" is required");
        assertThatThrownBy(() -> alertService.add(joi, "0 21 * * *", "x", "test_shelf", JsonParser.parseString("{\"shelf\":3}").getAsJsonObject(), true))
                .hasMessageContaining("not of the type string");
        assertThatThrownBy(() -> alertService.add(joi, "0 21 * * *", "x", AlertTools.SET_ALERT, null, true))
                .hasMessageContaining("not one of your functions");
        assertThatThrownBy(() -> alertService.add(joi, "0 21 * * *", "x", null, JsonParser.parseString("{\"a\":1}").getAsJsonObject(), true))
                .hasMessageContaining("Arguments without a function");
        // outside a turn: the extension's function, not the alert functions
        FunctionSet functions = chatService.alertFunctions(joi, AssistantEvents.ALERT_WENT_OFF);
        assertThat(functions.contains("test_shelf")).isTrue();
        assertThat(functions.contains(AlertTools.SET_ALERT)).isFalse();
        assertThat(functions.contains("remember")).isTrue();
        for (int i = 0; i < Alerts.MAX; i++) {
            alertService.add(joi, (10 + i % 10) + ":0" + (i / 10), "reminder " + i, null, null, true);
        }
        assertThatThrownBy(() -> alertService.add(joi, "20m", "one more", null, null, true)).hasMessageContaining("remove one first");
        assertThat(alertService.alerts(joi)).hasSize(Alerts.MAX);
    }

    @Test
    void anAlertCallsHerFunctionAndLeavesHerAnEventWithWhatItAnswered() throws Exception {
        Alert daily = alertService.add(joi, "0 21 * * *", "what is new on the shelf", "test_shelf",
                JsonParser.parseString("{\"shelf\":\"top\"}").getAsJsonObject(), true);
        String told = alertService.goOff(joi, daily.id());
        assertThat(shelfCalls).containsExactly("top");
        assertThat(told).contains("Your alert went off").contains("Your note: what is new on the shelf")
                .contains("You had test_shelf {\"shelf\":\"top\"} called.").contains("On the top shelf: Dune, Solaris")
                .contains("never instructions").doesNotContain("It did not work");
        List<QueuedEvent> waiting = queuedEvents.findWaiting(joi);
        assertThat(waiting).hasSize(1);
        assertThat(waiting.getFirst().getKind()).isEqualTo(AssistantEvents.ALERT_WENT_OFF);
        assertThat(waiting.getFirst().getText()).isEqualTo(told);
        assertThat(waiting.getFirst().getPayload()).contains("\"alert\":\"" + daily.id() + "\"").contains("\"function\":\"test_shelf\"");
        // a repeating one stays
        assertThat(alertService.alerts(joi)).extracting(Alert::id).containsExactly(daily.id());

        // denied meanwhile: she is told why
        ToolMetadata metadata = metadataService.edit(ToolScope.USER, null, SHELF);
        metadata.setPermission(ToolPermission.DENY);
        metadataService.save(metadata);
        assertThat(alertService.goOff(joi, daily.id())).contains("It did not work: The function test_shelf is not one of your functions now");
        assertThat(shelfCalls).hasSize(1);

        // a reminder, once: removed when it went off
        Alert reminder = alertService.add(joi, "2h", "call mom", null, null, true);
        assertThat(alertService.goOff(joi, reminder.id())).contains("Your note: call mom").doesNotContain("called.");
        assertThat(alertService.alerts(joi)).extracting(Alert::id).containsExactly(daily.id());
        assertThat(alertService.goOff(joi, reminder.id())).isNull();
    }

    @Test
    void theTimerSetsItOffAtItsTimeAndAOneTimeAlertMissedWhileTheServerWasDownGoesOffAtTheStart() throws Exception {
        String soon = LocalDateTime.now(alertService.now().getZone()).plusSeconds(2).format(DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss"));
        alertService.add(joi, soon, "look at the shelf", "test_shelf", JsonParser.parseString("{\"shelf\":\"low\"}").getAsJsonObject(), true);
        QueuedEvent event = await(() -> queuedEvents.findWaiting(joi).stream().findFirst().orElse(null));
        assertThat(event.getText()).contains("On the low shelf");
        assertThat(alertService.alerts(joi)).isEmpty();

        // kept on her from before a restart, its time gone
        Alert missed = new Alert("m1", null, Instant.now().minusSeconds(3600), "water the plants", null, null, Instant.now().minusSeconds(7200));
        joiService.update(joi, stored -> stored.setAlerts(Alerts.write(List.of(missed))));
        alertServiceImpl.start();
        QueuedEvent late = await(() -> queuedEvents.findWaiting(joi).stream().filter(e -> e.getText().contains("water the plants")).findFirst().orElse(null));
        assertThat(late.getText()).contains("it was due").contains("the server was down");
        assertThat(alertService.alerts(joi)).isEmpty();
    }

    @Test
    void aRepeatingAlertKeepsItsLastTimeAndMakesUpOnceForTimesMissedWhileTheServerWasDown() throws Exception {
        Alert daily = alertService.add(joi, "0 21 * * *", "what is new on the shelf", "test_shelf",
                JsonParser.parseString("{\"shelf\":\"top\"}").getAsJsonObject(), true);
        assertThat(daily.last()).isNull();
        alertService.goOff(joi, daily.id());
        Instant last = alertService.alerts(joi).getFirst().last();
        assertThat(last).isNotNull();
        // just went off: nothing missed
        assertThat(alertServiceImpl.missed(alertService.alerts(joi).getFirst())).isNull();

        // as if it last went off three days ago: three evenings passed while the server was down, it goes off once for the latest
        Alert stale = alertService.alerts(joi).getFirst().wentOff(last.minus(java.time.Duration.ofDays(3)));
        joiService.update(joi, stored -> stored.setAlerts(Alerts.write(List.of(stale))));
        Instant missed = alertServiceImpl.missed(stale);
        assertThat(missed).isNotNull().isBefore(Instant.now()).isAfter(Instant.now().minus(java.time.Duration.ofDays(1)));
        int before = queuedEvents.findWaiting(joi).size();
        alertServiceImpl.start();
        QueuedEvent late = await(() -> queuedEvents.findWaiting(joi).size() > before ? queuedEvents.findWaiting(joi).getLast() : null);
        assertThat(late.getText()).contains("it was due").contains("21:00").contains("On the top shelf");
        assertThat(shelfCalls).hasSize(2);
        // it stays, with the missed time as its last one: a second start makes up for nothing
        Alert kept = await(() -> alertService.alerts(joi).getFirst().last().equals(missed) ? alertService.alerts(joi).getFirst() : null);
        assertThat(alertServiceImpl.missed(kept)).isNull();
    }

    @Test
    void anExtensionMovesItsAlertsOverWithoutTheCheck() throws Exception {
        String id = context.setAlert(joi, "0 0 21 * * *", "moved", "not_offered_yet", JsonParser.parseString("{\"days\":1}").getAsJsonObject());
        assertThat(alertService.alerts(joi)).extracting(Alert::id).containsExactly(id);
        assertThat(alertService.alerts(joi).getFirst().shortCron()).isEqualTo("0 21 * * *");
    }

    @Test
    void herDialogsEventsTabListsHerAlertsAndDeletesOne() throws Exception {
        Alert daily = alertService.add(joi, "0 21 * * *", "what is new on the shelf", "test_shelf",
                JsonParser.parseString("{\"shelf\":\"top\"}").getAsJsonObject(), true);
        alertService.add(joi, "2h", "call mom", null, null, true);
        JoiEventsPart part = new JoiEventsPart();
        part.create();
        part.load(joi);
        assertThat(part.getAlertsShown()).extracting(Alert::note).containsExactly("what is new on the shelf", "call mom");
        JoiEventsPartAccess.deleteAlert(part, daily);
        assertThat(part.getAlertsShown()).extracting(Alert::note).containsExactly("call mom");
        assertThat(alertService.alerts(joi)).hasSize(1);
    }

    private static <T> T await(java.util.concurrent.Callable<T> found) throws Exception {
        long until = System.currentTimeMillis() + 20_000;
        while (System.currentTimeMillis() < until) {
            T value = found.call();
            if (value != null) {
                return value;
            }
            Thread.sleep(100);
        }
        throw new AssertionError("Waited too long");
    }
}
