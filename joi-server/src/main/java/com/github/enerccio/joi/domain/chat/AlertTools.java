package com.github.enerccio.joi.domain.chat;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.github.enerccio.joi.domain.alerts.Alert;
import com.github.enerccio.joi.domain.alerts.AlertTime;
import com.github.enerccio.joi.domain.alerts.Alerts;
import com.github.enerccio.joi.domain.chat.turn.TurnControllerEvent.Registration;
import com.github.enerccio.joi.domain.chat.turn.TurnEvents;
import com.github.enerccio.joi.domain.chat.turn.TurnProperties;
import com.github.enerccio.joi.domain.model.impl.Joi;
import com.github.enerccio.joi.domain.service.AlertService;
import com.github.enerccio.llm.commons.domain.service.function.FunctionDefinition;
import com.github.enerccio.llm.commons.domain.service.function.FunctionSet;
import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.apache.commons.lang3.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Her alerts as functions, offered to every turn of hers (not to the collection for an alert, {@link TurnProperties#ALERT}):
 * {@code set_alert} sets one (at a time or the times of a cron expression, her note, a function of hers and its arguments),
 * {@code list_alerts} lists them with their next times, {@code remove_alert} removes one. See {@link AlertService}.
 */
public class AlertTools implements InitializingBean, DisposableBean {

    private static final Logger log = LoggerFactory.getLogger(AlertTools.class);

    public static final String SET_ALERT = "set_alert";
    public static final String LIST_ALERTS = "list_alerts";
    public static final String REMOVE_ALERT = "remove_alert";

    private static final DateTimeFormatter WHEN = DateTimeFormatter.ofPattern("EEE yyyy-MM-dd HH:mm", Locale.ENGLISH);
    private static final Gson GSON = new Gson();

    @Autowired
    private ChatService chatService;

    @Autowired
    private AlertService alertService;

    private final ObjectMapper jackson = new ObjectMapper();
    private Registration registration;

    @Override
    public void afterPropertiesSet() {
        registration = chatService.addEventListener(TurnEvents.COLLECT_TOOLS, (event, chain) -> {
            try {
                if (!TurnProperties.alert(event.getProperties())) {
                    Joi joi = event.getJoi();
                    event.setFunctions(event.getFunctions().and(FunctionSet.bind(List.of(setAlert(joi), listAlerts(joi), removeAlert(joi)), this)));
                }
            } catch (Exception e) {
                // no function this turn: she can still talk
                log.warn("The functions of her alerts could not be offered: {}", e.getMessage(), e);
            }
            chain.next();
        });
    }

    @Override
    public void destroy() {
        if (registration != null) {
            registration.unregister();
        }
    }

    private FunctionDefinition setAlert(Joi joi) {
        ObjectNode schema = jackson.createObjectNode().put("type", "object");
        ObjectNode properties = schema.putObject("properties");
        properties.putObject("when").put("type", "string").put("description", "When. Repeating: a cron expression of five fields (minute "
                + "hour day-of-month month day-of-week), e.g. \"0 21 * * *\" every day at 21:00, \"30 8 * * MON-FRI\" workdays at 8:30; at "
                + "most every " + AlertTime.MIN_INTERVAL.toMinutes() + " minutes. Once: in a while (\"20m\", \"2h\", \"1d\"), a time of day "
                + "(\"18:30\", the next one) or a date and time (\"2026-12-03T18:00\").");
        properties.putObject("note").put("type", "string").put("description", "What it is for, in a few words (\"remind about kanji if "
                + "nothing was done\", \"call mom\"): you are told it when it goes off.");
        properties.putObject("function").put("type", "string").put("description", "Optional: one of your functions, called when it goes "
                + "off; you are told what it answered. Leave it out for a plain reminder. Not a tool of a node.");
        properties.putObject("arguments").put("type", "object").put("description",
                "The arguments of the function, as you would call it, e.g. {\"days\": 1}.");
        schema.putArray("required").add("when").add("note");
        java.time.ZoneId zone = alertService.now().getZone();
        return FunctionDefinition.dynamic(SET_ALERT, "Sets an alert: at that time you are told your note, and, when you name one of your "
                + "functions, what it answered (called then with these arguments). For reminders the user asks for, and for things to "
                + "check by yourself, e.g. what the user learned today, the news every morning. Times are in the server's zone, "
                // never the time now: the definitions come before her system prompt, and a text that changes every minute
                // makes the model's server read the whole prompt again on every turn (its cache keeps only what is the same)
                + zone.getId() + ". At most " + Alerts.MAX + " alerts.", schema, (continuation, arguments) -> {
            try {
                Alert alert = alertService.add(joi, text(arguments, "when"), text(arguments, "note"), text(arguments, "function"),
                        object(arguments.get("arguments")), true);
                ZonedDateTime next = alertService.next(alert);
                continuation.complete("Alert " + alert.id() + " set" + (alert.once() ? "" : " (" + alert.shortCron() + ")") + ": "
                        + (alert.once() ? "it goes off on " : "it goes off first on ") + (next == null ? "?" : WHEN.format(next)) + " (now "
                        + WHEN.format(alertService.now()) + ").");
            } catch (IllegalArgumentException e) {
                continuation.fail(e.getMessage());
            } catch (Exception e) {
                log.warn("She could not set an alert: {}", e.getMessage(), e);
                continuation.fail("It failed: " + StringUtils.defaultIfBlank(e.getMessage(), e.getClass().getSimpleName()));
            }
        });
    }

    private FunctionDefinition listAlerts(Joi joi) {
        ObjectNode schema = jackson.createObjectNode().put("type", "object");
        schema.putObject("properties");
        return FunctionDefinition.dynamic(LIST_ALERTS, "Lists your alerts: id, when, the next time, the note and the function.", schema,
                (continuation, _) -> {
                    try {
                        continuation.complete(list(alertService.alerts(joi)));
                    } catch (Exception e) {
                        log.warn("Her alerts could not be listed: {}", e.getMessage(), e);
                        continuation.fail("It failed: " + StringUtils.defaultIfBlank(e.getMessage(), e.getClass().getSimpleName()));
                    }
                });
    }

    String list(List<Alert> alerts) {
        // the time now is told here, in the result, and never in the definitions (they come before her prompt)
        String now = " It is now " + WHEN.format(alertService.now()) + ".";
        if (alerts.isEmpty()) {
            return "You have no alerts." + now;
        }
        StringBuilder out = new StringBuilder("Your alerts (id — when — next time — note — function):" + now);
        for (Alert alert : alerts) {
            ZonedDateTime next = alertService.next(alert);
            out.append("\n- ").append(alert.id()).append(" — ").append(alert.once() ? "once" : alert.shortCron()).append(" — ")
                    .append(next == null ? "never" : WHEN.format(next)).append(" — ")
                    .append(StringUtils.defaultIfBlank(alert.note(), "(no note)")).append(" — ")
                    .append(StringUtils.defaultIfBlank(alert.call(), "(a reminder)"));
        }
        return out.toString();
    }

    private FunctionDefinition removeAlert(Joi joi) {
        ObjectNode schema = jackson.createObjectNode().put("type", "object");
        schema.putObject("properties").putObject("id").put("type", "string").put("description", "The id of the alert, from " + LIST_ALERTS + ".");
        schema.putArray("required").add("id");
        return FunctionDefinition.dynamic(REMOVE_ALERT, "Removes one of your alerts.", schema, (continuation, arguments) -> {
            try {
                String id = text(arguments, "id");
                if (id == null) {
                    continuation.fail("Give the id of the alert (see " + LIST_ALERTS + ")");
                } else if (alertService.remove(joi, id)) {
                    continuation.complete("Alert " + id + " removed.");
                } else {
                    continuation.fail("No alert " + id + "; your alerts: " + alertService.alerts(joi).stream().map(Alert::id)
                            .reduce((a, b) -> a + ", " + b).orElse("none"));
                }
            } catch (Exception e) {
                log.warn("Her alert could not be removed: {}", e.getMessage(), e);
                continuation.fail("It failed: " + StringUtils.defaultIfBlank(e.getMessage(), e.getClass().getSimpleName()));
            }
        });
    }

    private static String text(Map<String, Object> arguments, String name) {
        Object value = arguments == null ? null : arguments.get(name);
        return value == null ? null : StringUtils.defaultIfBlank(String.valueOf(value).strip(), null);
    }

    /** The arguments of her function as JSON: an object, or its text. */
    static JsonObject object(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof String text) {
            if (StringUtils.isBlank(text)) {
                return null;
            }
            JsonElement parsed;
            try {
                parsed = JsonParser.parseString(text);
            } catch (RuntimeException e) {
                throw new IllegalArgumentException("The arguments are a JSON object, e.g. {\"days\": 1}");
            }
            if (!parsed.isJsonObject()) {
                throw new IllegalArgumentException("The arguments are a JSON object, e.g. {\"days\": 1}");
            }
            return parsed.getAsJsonObject();
        }
        JsonElement tree = GSON.toJsonTree(value);
        if (!tree.isJsonObject()) {
            throw new IllegalArgumentException("The arguments are a JSON object, e.g. {\"days\": 1}");
        }
        return tree.getAsJsonObject();
    }
}
