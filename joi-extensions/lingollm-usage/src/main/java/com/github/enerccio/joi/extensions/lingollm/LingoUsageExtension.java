package com.github.enerccio.joi.extensions.lingollm;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.github.enerccio.joi.domain.model.impl.Joi;
import com.github.enerccio.joi.domain.tools.ToolPermission;
import com.github.enerccio.joi.extensions.ExtensionConfig;
import com.github.enerccio.joi.extensions.ExtensionSetting;
import com.github.enerccio.joi.extensions.ExtensionSettings;
import com.github.enerccio.joi.extensions.ExtensionTool;
import com.github.enerccio.joi.extensions.JoiExtension;
import com.github.enerccio.joi.extensions.JoiExtensionContext;
import com.github.enerccio.llm.commons.domain.service.function.FunctionDefinition;
import com.github.enerccio.llm.commons.utils.AppClock;
import com.google.gson.JsonObject;
import org.apache.commons.lang3.StringUtils;
import org.osgi.framework.Bundle;

import java.time.Clock;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.function.BiFunction;

/**
 * LingoLLM's usage: she sees what the user learns in LingoLLM (the user's language-learning application) through its HTTP API, with a
 * key the user makes there with the scope {@code READ}. Three functions of her turn: {@code lingollm_profiles} lists the language
 * profiles, {@code lingollm_usage} gives what was done, day by day, and {@code lingollm_alerts} sets, lists and removes her alerts: at
 * the times of a cron expression the extension checks what the user did that day and tells her in an event
 * ({@link JoiExtensionContext#tell}), so she can praise or nudge. Nothing is written into LingoLLM.
 */
public class LingoUsageExtension implements JoiExtension {

    static final String URL = "url";
    static final String API_KEY = "apiKey";
    /** The kind of her event when an alert goes off ({@code extension.lingollm-usage.usage_alert}). */
    static final String ALERT_EVENT = "usage_alert";

    static final ExtensionSettings SETTINGS = new ExtensionSettings("LingoLLM",
            "Where your LingoLLM is and the key she sees your learning with: make it in LingoLLM → Settings → API keys, with the scope READ only.",
            List.of(ExtensionSetting.text(URL, "LingoLLM's address", "The address you open LingoLLM at, e.g. https://lingo.example.org"),
                    ExtensionSetting.secret(API_KEY, "API key (READ)", "The key made in LingoLLM → Settings → API keys, scope READ")));

    static final ExtensionTool PROFILES = new ExtensionTool("lingollm_profiles", "LingoLLM: list the language profiles",
            "Lists the languages the user learns in LingoLLM, with their levels", ToolPermission.ALLOW);
    static final ExtensionTool USAGE = new ExtensionTool("lingollm_usage", "LingoLLM: what was learned",
            "Tells what the user did in LingoLLM, day by day: lessons, reviews, new items, tests, stories, chats", ToolPermission.ALLOW);
    static final ExtensionTool ALERTS = new ExtensionTool("lingollm_alerts", "LingoLLM: alerts",
            "Sets, lists and removes the times at which she is told what the user did in LingoLLM that day", ToolPermission.ALLOW);

    private static final DateTimeFormatter WHEN = DateTimeFormatter.ofPattern("EEE yyyy-MM-dd HH:mm", Locale.ENGLISH);

    /** Makes the client of the settings; the tests give their own. */
    private final BiFunction<String, String, LingoClient> clients;
    private final Clock clock;
    private volatile Alerts alerts;
    private volatile JoiExtensionContext context;

    public LingoUsageExtension() {
        this(LingoClient::new, AppClock.INSTANCE);
    }

    LingoUsageExtension(BiFunction<String, String, LingoClient> clients, Clock clock) {
        this.clients = clients;
        this.clock = clock;
    }

    @Override
    public void onJoiLoad(Bundle bundle, JoiExtensionContext context) {
        this.context = context;
        context.declareSettings(SETTINGS);
        context.declareTool(PROFILES);
        context.declareTool(USAGE);
        context.declareTool(ALERTS);
        context.offerTools(joi -> configured(context.settings(joi)) ? List.of(profiles(joi), usage(joi), alerts(joi)) : List.of());
        alerts = new Alerts(context, clock, this::alertWentOff);
        alerts.start();
        context.log().info("LingoLLM's usage is offered to the assistants whose user set LingoLLM's address and key; {} alert times wait",
                alerts.timed());
    }

    @Override
    public void onJoiUnload(Bundle bundle, JoiExtensionContext context) {
        Alerts timed = alerts;
        alerts = null;
        if (timed != null) {
            timed.close();
        }
    }

    /** The alerts, while the extension is loaded (for the tests). */
    Alerts alerts() {
        return alerts;
    }

    /** Whether the address and the key are set. */
    static boolean configured(ExtensionConfig config) {
        return StringUtils.isNotBlank(config.value(URL)) && StringUtils.isNotBlank(config.value(API_KEY));
    }

    /** The client of the settings in force for the assistant. */
    LingoClient client(Joi joi) throws Exception {
        ExtensionConfig config = context.settings(joi);
        if (!configured(config)) {
            throw new IllegalStateException("LingoLLM is not set up: the user sets its address and key in User Settings → Tools");
        }
        return clients.apply(config.value(URL), config.value(API_KEY));
    }

    // --- lingollm_profiles --------------------------------------------------------------------------------------------

    private FunctionDefinition profiles(Joi joi) {
        ObjectNode schema = new ObjectMapper().createObjectNode().put("type", "object");
        schema.putObject("properties");
        return FunctionDefinition.dynamic(PROFILES.function(), "Lists the languages the user learns in LingoLLM, their language-learning "
                + "application: each language profile with its language, the user's level (CEFR) and note. To see what they did, use "
                + USAGE.function() + ".", schema, (continuation, _) -> {
            try {
                continuation.complete(profilesText(client(joi).profiles()));
            } catch (Exception e) {
                context.log().warn("The profiles could not be listed: {}", e.getMessage());
                continuation.fail(message(e));
            }
        });
    }

    static String profilesText(List<LingoClient.Profile> profiles) {
        if (profiles.isEmpty()) {
            return "The user has no language profiles in LingoLLM.";
        }
        StringBuilder out = new StringBuilder("The user's language profiles in LingoLLM (name — language — level — id):");
        for (LingoClient.Profile profile : profiles) {
            out.append("\n- ").append(profile.label()).append(" — ").append(StringUtils.defaultString(profile.template(), "?")).append(" — ")
                    .append(StringUtils.defaultIfBlank(profile.level(), "level not set")).append(" — ").append(profile.uuid());
            if (profile.lastUsed()) {
                out.append(" (the one LingoLLM opens)");
            }
            if (StringUtils.isNotBlank(profile.note())) {
                out.append("\n  Note: ").append(StringUtils.abbreviate(StringUtils.normalizeSpace(profile.note()), 300));
            }
        }
        return out.toString();
    }

    // --- lingollm_usage -----------------------------------------------------------------------------------------------

    private FunctionDefinition usage(Joi joi) {
        ObjectNode schema = new ObjectMapper().createObjectNode().put("type", "object");
        ObjectNode properties = schema.putObject("properties");
        properties.putObject("days").put("type", "integer").put("minimum", 1).put("maximum", LingoClient.MAX_DAYS)
                .put("description", "How many days back, today the last: 1 for today only. 7 when left out.");
        properties.putObject("profile").put("type", "string").put("description",
                "One language profile (its name, its language such as JAPANESE, or its id); leave it out for all of them.");
        return FunctionDefinition.dynamic(USAGE.function(), "Tells what the user did in LingoLLM, their language-learning application: per "
                + "language profile the logins, lessons finished, answers graded (right and wrong), items learned, SRS level ups and "
                + "downs, tests, stories and chat messages, the login streak, and for more than one day the days that had anything. The "
                + "days are LingoLLM's, today the last.", schema, (continuation, args) -> {
            try {
                continuation.complete(usageText(client(joi), number(args.get("days"), 7), string(args.get("profile"))));
            } catch (Exception e) {
                context.log().warn("The usage could not be read: {}", e.getMessage());
                continuation.fail(message(e));
            }
        });
    }

    static String usageText(LingoClient client, int days, String profile) throws LingoException {
        if (StringUtils.isBlank(profile)) {
            return UsageText.all(client.usage(days));
        }
        return UsageText.one(client.usage(client.profile(profile).uuid(), days));
    }

    // --- lingollm_alerts ----------------------------------------------------------------------------------------------

    private FunctionDefinition alerts(Joi joi) {
        ObjectNode schema = new ObjectMapper().createObjectNode().put("type", "object");
        ObjectNode properties = schema.putObject("properties");
        ObjectNode action = properties.putObject("action").put("type", "string").put("description",
                "list: your alerts; add: a new one (cron, note); remove: one (id)");
        action.putArray("enum").add("list").add("add").add("remove");
        properties.putObject("cron").put("type", "string").put("description", "For add: when, as a cron expression of five fields "
                + "(minute hour day-of-month month day-of-week), e.g. \"0 21 * * *\" every day at 21:00, \"30 19 * * MON-FRI\" on workdays at "
                + "19:30. At most once an hour.");
        properties.putObject("note").put("type", "string").put("description",
                "For add: what it is for, in a few words (\"remind about kanji if nothing was done\"); you are given it when it goes off.");
        properties.putObject("id").put("type", "string").put("description", "For remove: the id of the alert, from list.");
        schema.putArray("required").add("action");
        ZonedDateTime now = ZonedDateTime.now(clock);
        return FunctionDefinition.dynamic(ALERTS.function(), "Your alerts about the user's language learning in LingoLLM: at each time you "
                + "set, LingoLLM is checked and you are told in an event what the user did that day (or that they did nothing), so you "
                + "can praise them or remind them. Set one when the user asks you to keep an eye on their studying. Times are the "
                + "server's: zone " + now.getZone() + ", now " + WHEN.format(now) + ". At most " + Alerts.MAX + " alerts.", schema,
                (continuation, args) -> {
                    try {
                        continuation.complete(alertsAction(joi, string(args.get("action")), string(args.get("cron")),
                                string(args.get("note")), string(args.get("id"))));
                    } catch (IllegalArgumentException e) {
                        continuation.fail(e.getMessage());
                    } catch (Exception e) {
                        context.log().warn("The alerts could not be changed: {}", e.getMessage(), e);
                        continuation.fail(message(e));
                    }
                });
    }

    /** What {@code lingollm_alerts} does, in the request scope of her user. */
    String alertsAction(Joi joi, String action, String cron, String note, String id) throws Exception {
        Alerts timed = alerts;
        if (timed == null) {
            throw new IllegalStateException("The extension is being unloaded");
        }
        List<Alerts.Alert> list = new ArrayList<>(timed.of(joi));
        switch (StringUtils.defaultString(action).strip().toLowerCase(Locale.ROOT)) {
            case "list" -> {
                if (list.isEmpty()) {
                    return "You have no alerts.";
                }
                StringBuilder out = new StringBuilder("Your alerts (id — cron — next time — note):");
                for (Alerts.Alert alert : list) {
                    ZonedDateTime next = timed.next(alert);
                    out.append("\n- ").append(alert.id()).append(" — ").append(shortCron(alert.cron())).append(" — ")
                            .append(next == null ? "never" : WHEN.format(next)).append(" — ")
                            .append(StringUtils.defaultIfBlank(alert.note(), "(no note)"));
                }
                return out.toString();
            }
            case "add" -> {
                if (list.size() >= Alerts.MAX) {
                    throw new IllegalArgumentException("You have " + Alerts.MAX + " alerts already: remove one first");
                }
                String normal = Alerts.normalize(cron);
                ZonedDateTime first = timed.check(normal);
                Alerts.Alert alert = new Alerts.Alert(UUID.randomUUID().toString().substring(0, 8), normal,
                        StringUtils.abbreviate(StringUtils.normalizeSpace(StringUtils.defaultIfBlank(note, null)), 300),
                        timed.now().toInstant().toString());
                list.add(alert);
                timed.save(joi, list);
                return "Alert " + alert.id() + " set (" + shortCron(normal) + "): it goes off first on " + WHEN.format(first) + ".";
            }
            case "remove" -> {
                String wanted = StringUtils.strip(id);
                if (StringUtils.isBlank(wanted)) {
                    throw new IllegalArgumentException("Give the id of the alert (see list)");
                }
                if (!list.removeIf(alert -> alert.id().equals(wanted))) {
                    throw new IllegalArgumentException("No alert " + wanted + "; your alerts: "
                            + list.stream().map(Alerts.Alert::id).reduce((a, b) -> a + ", " + b).orElse("none"));
                }
                timed.save(joi, list);
                return "Alert " + wanted + " removed.";
            }
            default -> throw new IllegalArgumentException("The action is list, add or remove");
        }
    }

    /** The cron expression as she wrote it: without the seconds we put before five fields. */
    private static String shortCron(String cron) {
        return cron.startsWith("0 ") && cron.split(" ").length == 6 ? cron.substring(2) : cron;
    }

    // --- an alert goes off --------------------------------------------------------------------------------------------

    /** On the timer's thread: checks LingoLLM for today and tells her, in the request scope of her user. */
    void alertWentOff(Joi joi, Alerts.Alert alert) {
        try {
            context.asUserOf(joi, () -> {
                Alerts timed = alerts;
                if (timed == null || timed.of(joi).stream().noneMatch(a -> a.id().equals(alert.id()))) {
                    return null;
                }
                context.tell(joi, ALERT_EVENT, alertText(joi, alert), payload(alert));
                return null;
            });
        } catch (Exception e) {
            context.log().warn("The alert {} of assistant {} did not reach her: {}", alert.id(), joi.getId(), e.getMessage(), e);
        }
    }

    /** What she is told: her alert, and what the user did today in LingoLLM (or why it could not be checked). */
    String alertText(Joi joi, Alerts.Alert alert) {
        StringBuilder out = new StringBuilder("Your LingoLLM alert ").append(alert.id()).append(" (").append(shortCron(alert.cron()))
                .append(") went off");
        if (StringUtils.isNotBlank(alert.note())) {
            out.append(". You set it for: ").append(alert.note());
        }
        out.append(".\n");
        try {
            out.append("What the user did in LingoLLM today. ").append(UsageText.all(client(joi).usage(1)));
        } catch (Exception e) {
            context.log().warn("The alert {} could not check LingoLLM: {}", alert.id(), e.getMessage());
            out.append("LingoLLM could not be checked: ").append(message(e));
        }
        return out.toString();
    }

    private static JsonObject payload(Alerts.Alert alert) {
        JsonObject payload = new JsonObject();
        payload.addProperty("alert", alert.id());
        payload.addProperty("cron", alert.cron());
        return payload;
    }

    // ----------------------------------------------------------------------------------------------------------------

    private static String message(Exception e) {
        return StringUtils.defaultIfBlank(e.getMessage(), e.getClass().getSimpleName());
    }

    private static String string(Object value) {
        return value == null ? null : StringUtils.defaultIfBlank(String.valueOf(value).strip(), null);
    }

    private static int number(Object value, int fallback) {
        if (value instanceof Number number) {
            return number.intValue();
        }
        try {
            return value == null ? fallback : (int) Double.parseDouble(String.valueOf(value).strip());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }
}
