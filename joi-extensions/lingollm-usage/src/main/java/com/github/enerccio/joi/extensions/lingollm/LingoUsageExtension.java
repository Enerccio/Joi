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
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import org.apache.commons.lang3.StringUtils;
import org.osgi.framework.Bundle;

import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.BiFunction;

/**
 * LingoLLM's usage: she sees what the user learns in LingoLLM (the user's language-learning application) through its HTTP API, with a
 * key the user makes there with the scope {@code READ} (and {@code WRITE} for her notes). The functions of her turn:
 * {@code lingollm_profiles} lists the language profiles, {@code lingollm_usage} gives what was done, day by day,
 * {@code lingollm_notes} lists and reads the notes of a profile, and {@code lingollm_write_note} writes, changes and deletes them: the
 * only function that writes into LingoLLM. A daily check is her own alert ({@code set_alert} with {@code lingollm_usage}); the alerts
 * this extension kept itself before are moved over to hers when it is loaded ({@link #moveAlerts}). LingoLLM's outgoing webhooks come
 * to her address of the hook {@link LingoWebhook}, checked with the webhook secret of her settings, and are told to her as events
 * ({@link WebhookText}); her functions do not change with them.
 */
public class LingoUsageExtension implements JoiExtension {

    static final String URL = "url";
    static final String API_KEY = "apiKey";
    static final String WEBHOOK_SECRET = "webhookSecret";
    static final String WEBHOOK_EVENTS = "webhookEvents";

    /** How long the answers of cards wait for the next before they are told to her as one study session, and how long at most. */
    static final Duration ANSWERS_QUIET = Duration.ofMinutes(3);
    static final Duration ANSWERS_LONGEST = Duration.ofMinutes(30);

    static final ExtensionSettings SETTINGS = new ExtensionSettings("LingoLLM",
            "Where your LingoLLM is and the key she sees your learning with: make it in LingoLLM → Settings → API keys, with the scope READ, "
                    + "and WRITE too if she may write your notes. For LingoLLM to tell her what you study, add a webhook in LingoLLM → "
                    + "Settings → Webhooks with her address (her dialog → Tasks → Extension settings) and paste the secret LingoLLM shows here.",
            List.of(ExtensionSetting.text(URL, "LingoLLM's address", "The address you open LingoLLM at, e.g. https://lingo.example.org"),
                    ExtensionSetting.secret(API_KEY, "API key", "The key made in LingoLLM → Settings → API keys: READ, and WRITE if she "
                            + "may write your notes"),
                    ExtensionSetting.secret(WEBHOOK_SECRET, "Webhook secret",
                            "The secret LingoLLM shows once when you add her webhook address (LingoLLM → Settings → Webhooks)"),
                    ExtensionSetting.text(WEBHOOK_EVENTS, "Webhook events she hears of",
                            "LingoLLM's events that become events for her, separated by commas, e.g. lesson.finished, streak.at_risk, "
                                    + "summary.*; all when empty: " + String.join(", ", WebhookText.TYPES))));

    static final ExtensionTool PROFILES = new ExtensionTool("lingollm_profiles", "LingoLLM: list the language profiles",
            "Lists the languages the user learns in LingoLLM, with their levels", ToolPermission.ALLOW);
    static final ExtensionTool USAGE = new ExtensionTool("lingollm_usage", "LingoLLM: what was learned",
            "Tells what the user did in LingoLLM, day by day: lessons, reviews, new items, tests, stories, chats", ToolPermission.ALLOW);
    static final ExtensionTool NOTES = new ExtensionTool("lingollm_notes", "LingoLLM: read the notes",
            "Lists and reads the notes of a language profile in LingoLLM", ToolPermission.ALLOW);
    static final ExtensionTool WRITE_NOTE = new ExtensionTool("lingollm_write_note", "LingoLLM: write the notes",
            "Writes, changes and deletes (to LingoLLM's trash) the notes of a language profile in LingoLLM; needs a key with WRITE",
            ToolPermission.ALLOW);

    /** Makes the client of the settings; the tests give their own. */
    private final BiFunction<String, String, LingoClient> clients;
    private volatile JoiExtensionContext context;
    private volatile LingoWebhook webhook;

    public LingoUsageExtension() {
        this(LingoClient::new);
    }

    LingoUsageExtension(BiFunction<String, String, LingoClient> clients) {
        this.clients = clients;
    }

    @Override
    public void onJoiLoad(Bundle bundle, JoiExtensionContext context) {
        this.context = context;
        context.declareSettings(SETTINGS);
        context.declareTool(PROFILES);
        context.declareTool(USAGE);
        context.declareTool(NOTES);
        context.declareTool(WRITE_NOTE);
        context.offerTools(joi -> configured(context.settings(joi))
                ? List.of(profiles(joi), usage(joi), notes(joi), writeNote(joi)) : List.of());
        moveAlerts();
        // LingoLLM's webhooks: what the user studies told to her (each assistant has her own address, with her own secret)
        webhook = new LingoWebhook(context, Clock.systemUTC(), ANSWERS_QUIET, ANSWERS_LONGEST);
        context.addHook(webhook);
        context.log().info("LingoLLM's usage is offered to the assistants whose user set LingoLLM's address and key");
    }

    @Override
    public void onJoiUnload(Bundle bundle, JoiExtensionContext context) {
        LingoWebhook own = webhook;
        webhook = null;
        if (own != null) {
            own.close();
        }
    }

    /** The webhook, for tests. */
    LingoWebhook webhook() {
        return webhook;
    }

    /**
     * The alerts this extension kept itself (before her own alerts, {@code {"alerts": [{"id", "cron", "note"}]}} in its data on her) become
     * hers: the same times, her note, {@code lingollm_usage} for that day. The data is dropped once they are moved.
     */
    void moveAlerts() {
        try {
            for (Joi joi : context.assistantsWithData()) {
                try {
                    context.asUserOf(joi, () -> {
                        JsonObject data = context.data(joi);
                        JsonElement old = data.get("alerts");
                        if (old == null || !old.isJsonArray()) {
                            return null;
                        }
                        JsonObject arguments = new JsonObject();
                        arguments.addProperty("days", 1);
                        for (JsonElement element : old.getAsJsonArray()) {
                            if (!element.isJsonObject()) {
                                continue;
                            }
                            String cron = LingoClient.text(element.getAsJsonObject(), "cron");
                            String note = LingoClient.text(element.getAsJsonObject(), "note");
                            if (cron == null) {
                                continue;
                            }
                            try {
                                context.setAlert(joi, cron, StringUtils.defaultIfBlank(note, "What the user learned in LingoLLM today"),
                                        USAGE.function(), arguments);
                            } catch (IllegalArgumentException e) {
                                context.log().warn("The LingoLLM alert {} of assistant {} was not moved: {}", cron, joi.getId(), e.getMessage());
                            }
                        }
                        data.remove("alerts");
                        context.saveData(joi, data);
                        return null;
                    });
                } catch (Exception e) {
                    context.log().warn("The LingoLLM alerts of assistant {} were not moved: {}", joi.getId(), e.getMessage());
                }
            }
        } catch (Exception e) {
            context.log().warn("The LingoLLM alerts were not moved: {}", e.getMessage(), e);
        }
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

    // --- lingollm_notes -----------------------------------------------------------------------------------------------

    private static final String PROFILE_ARGUMENT = "The language profile: its name, its language such as JAPANESE, or its id.";

    private FunctionDefinition notes(Joi joi) {
        ObjectNode schema = new ObjectMapper().createObjectNode().put("type", "object");
        ObjectNode properties = schema.putObject("properties");
        ObjectNode action = properties.putObject("action").put("type", "string").put("description",
                "list: the notes of the profile (title, category, id, the start of the text); read: one note whole (id)");
        action.putArray("enum").add("list").add("read");
        properties.putObject("profile").put("type", "string").put("description", PROFILE_ARGUMENT);
        ObjectNode category = properties.putObject("category").put("type", "string").put("description",
                "For list: only the notes of this category.");
        LingoClient.NOTE_CATEGORIES.forEach(category.putArray("enum")::add);
        properties.putObject("id").put("type", "string").put("description", "For read: the id of the note, from list.");
        schema.putArray("required").add("action").add("profile");
        return FunctionDefinition.dynamic(NOTES.function(), "Lists and reads the user's notes in LingoLLM, their language-learning "
                + "application: per language profile, notes of grammar, words or other things, in Markdown. To write one, use "
                + WRITE_NOTE.function() + ".", schema, (continuation, args) -> {
            try {
                continuation.complete(notesAction(client(joi), string(args.get("action")), string(args.get("profile")),
                        category(args.get("category")), string(args.get("id"))));
            } catch (IllegalArgumentException e) {
                continuation.fail(e.getMessage());
            } catch (Exception e) {
                context.log().warn("The notes could not be read: {}", e.getMessage());
                continuation.fail(message(e));
            }
        });
    }

    static String notesAction(LingoClient client, String action, String profileWords, String category, String id) throws LingoException {
        LingoClient.Profile profile = client.profile(profileWords);
        switch (StringUtils.defaultString(action).toLowerCase(Locale.ROOT)) {
            case "list" -> {
                JsonArray notes = client.notes(profile.uuid(), category);
                if (notes.isEmpty()) {
                    return "The profile " + profile.label() + " has no notes" + (category == null ? "" : " of the category " + category) + ".";
                }
                StringBuilder out = new StringBuilder("The notes of ").append(profile.label())
                        .append(", the newest change first (title — category — id — changed):");
                for (JsonElement element : notes) {
                    if (element.isJsonObject()) {
                        JsonObject note = element.getAsJsonObject();
                        out.append("\n- ").append(noteLine(note));
                        String text = LingoClient.text(note, "text");
                        if (StringUtils.isNotBlank(text)) {
                            out.append("\n  ").append(StringUtils.abbreviate(StringUtils.normalizeSpace(text), 200));
                        }
                    }
                }
                return out.toString();
            }
            case "read" -> {
                return noteText(profile, client.note(profile.uuid(), required(id, "Give the id of the note (see list)")));
            }
            default -> throw new IllegalArgumentException("The action is list or read");
        }
    }

    private static String noteLine(JsonObject note) {
        return StringUtils.defaultIfBlank(LingoClient.text(note, "title"), "(no title)") + " — "
                + StringUtils.defaultString(LingoClient.text(note, "category"), "OTHER") + " — " + LingoClient.text(note, "uuid") + " — "
                + StringUtils.defaultString(LingoClient.text(note, "modified"), "?")
                + (Boolean.parseBoolean(LingoClient.text(note, "forLessonPlanner")) ? " (given to the lesson planner)" : "");
    }

    static String noteText(LingoClient.Profile profile, JsonObject note) {
        String text = LingoClient.text(note, "text");
        return "A note of " + profile.label() + " (title — category — id — changed): " + noteLine(note) + "\n"
                + (StringUtils.isBlank(text) ? "(no text)" : text);
    }

    // --- lingollm_write_note ------------------------------------------------------------------------------------------

    private FunctionDefinition writeNote(Joi joi) {
        ObjectNode schema = new ObjectMapper().createObjectNode().put("type", "object");
        ObjectNode properties = schema.putObject("properties");
        ObjectNode action = properties.putObject("action").put("type", "string").put("description",
                "write: a new note (title required); change: a note (id) in the fields you give, the others kept; delete: a note (id), "
                        + "to LingoLLM's trash");
        action.putArray("enum").add("write").add("change").add("delete");
        properties.putObject("profile").put("type", "string").put("description", PROFILE_ARGUMENT);
        properties.putObject("id").put("type", "string").put("description", "For change and delete: the id of the note, from "
                + NOTES.function() + ".");
        properties.putObject("title").put("type", "string").put("maxLength", 255).put("description", "The title, at most 255 characters.");
        ObjectNode category = properties.putObject("category").put("type", "string").put("description",
                "GRAMMAR, WORDS or OTHER (OTHER for a new note when left out).");
        LingoClient.NOTE_CATEGORIES.forEach(category.putArray("enum")::add);
        properties.putObject("text").put("type", "string").put("description",
                "The text, in Markdown. For change it replaces the whole text: read the note first to add to it; an empty text clears it.");
        properties.putObject("forLessonPlanner").put("type", "boolean").put("description",
                "Whether LingoLLM gives the note to its model when it writes a lesson (false for a new note when left out).");
        schema.putArray("required").add("action").add("profile");
        return FunctionDefinition.dynamic(WRITE_NOTE.function(), "Writes, changes or deletes a note of the user in LingoLLM, their "
                + "language-learning application, in a language profile: grammar, words or other things they want to remember. Write "
                + "only what the user asked for or agreed to.", schema, (continuation, args) -> {
            try {
                continuation.complete(writeNoteAction(client(joi), args));
            } catch (IllegalArgumentException e) {
                continuation.fail(e.getMessage());
            } catch (Exception e) {
                context.log().warn("The note could not be written: {}", e.getMessage());
                continuation.fail(message(e));
            }
        });
    }

    static String writeNoteAction(LingoClient client, Map<String, Object> args) throws LingoException {
        String action = StringUtils.defaultString(string(args.get("action"))).toLowerCase(Locale.ROOT);
        if (!List.of("write", "change", "delete").contains(action)) {
            throw new IllegalArgumentException("The action is write, change or delete");
        }
        LingoClient.Profile profile = client.profile(string(args.get("profile")));
        if (action.equals("delete")) {
            String id = required(string(args.get("id")), "Give the id of the note (see " + NOTES.function() + ")");
            JsonObject note = client.note(profile.uuid(), id);
            client.deleteNote(profile.uuid(), id);
            return "The note \"" + LingoClient.text(note, "title") + "\" of " + profile.label() + " is in LingoLLM's trash.";
        }
        JsonObject fields = new JsonObject();
        String title = string(args.get("title"));
        if (title != null) {
            if (title.length() > 255) {
                throw new IllegalArgumentException("The title is at most 255 characters");
            }
            fields.addProperty("title", title);
        }
        String category = category(args.get("category"));
        if (category != null) {
            fields.addProperty("category", category);
        }
        if (args.containsKey("text")) {
            Object text = args.get("text");
            if (text == null || StringUtils.isBlank(String.valueOf(text))) {
                fields.add("text", com.google.gson.JsonNull.INSTANCE);
            } else {
                fields.addProperty("text", String.valueOf(text));
            }
        }
        Object planner = args.get("forLessonPlanner");
        if (planner != null) {
            fields.addProperty("forLessonPlanner", planner instanceof Boolean b ? b : Boolean.parseBoolean(String.valueOf(planner).strip()));
        }
        if (action.equals("write")) {
            if (title == null) {
                throw new IllegalArgumentException("A new note needs a title");
            }
            JsonObject note = client.createNote(profile.uuid(), fields);
            return "Written. " + noteText(profile, note);
        }
        String id = required(string(args.get("id")), "Give the id of the note (see " + NOTES.function() + ")");
        if (fields.isEmpty()) {
            throw new IllegalArgumentException("Give what to change: title, category, text or forLessonPlanner");
        }
        JsonObject note = client.changeNote(profile.uuid(), id, fields);
        return "Changed. " + noteText(profile, note);
    }

    private static String category(Object value) {
        String category = string(value);
        if (category == null) {
            return null;
        }
        String upper = category.toUpperCase(Locale.ROOT);
        if (!LingoClient.NOTE_CATEGORIES.contains(upper)) {
            throw new IllegalArgumentException("The category is one of " + String.join(", ", LingoClient.NOTE_CATEGORIES));
        }
        return upper;
    }

    private static String required(String value, String message) {
        if (StringUtils.isBlank(value)) {
            throw new IllegalArgumentException(message);
        }
        return value.strip();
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
