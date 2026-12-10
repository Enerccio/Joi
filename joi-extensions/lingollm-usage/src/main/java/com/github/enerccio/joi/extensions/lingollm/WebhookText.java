package com.github.enerccio.joi.extensions.lingollm;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import org.apache.commons.lang3.StringUtils;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * LingoLLM's webhook events as the short, factual texts of her events ({@code EXTENSION_EVENT}): what the user did in LingoLLM, never
 * what she should do. A value LingoLLM left out is left out here too.
 */
final class WebhookText {

    static final String ANSWERED = "study.answered";
    static final String LESSON = "lesson.finished";
    static final String TEST = "test.finished";
    static final String TRANSLATION = "translation.graded";
    static final String SYNCED = "practice.synced";
    static final String REVIEWS_DUE = "reviews.due";
    static final String STREAK = "streak.at_risk";
    static final String WEEKLY = "summary.weekly";
    static final String PING = "ping";

    /** The types that become events, in LingoLLM's order (ping never does). */
    static final List<String> TYPES = List.of(ANSWERED, LESSON, TEST, TRANSLATION, SYNCED, REVIEWS_DUE, STREAK, WEEKLY);

    /** LingoLLM's SRS levels, lowest first, to tell a level up from a level down. */
    static final List<String> LEVELS = List.of("NONE", "APPRENTICE_1", "APPRENTICE_2", "APPRENTICE_3", "APPRENTICE_4", "GURU_1", "GURU_2",
            "MASTER", "ENLIGHTENED", "BURNED");

    /** How many wrong items of a study session are named. */
    static final int MAX_WRONG = 10;
    /** How much of the model's summary of a translation goes into her event. */
    static final int MAX_SUMMARY = 1500;

    private WebhookText() {
    }

    /** The kind of her event: {@code extension.lingollm-usage.<kind>}. */
    static String kind(String type) {
        return ANSWERED.equals(type) ? "studied" : type.replace('.', '_').toLowerCase(Locale.ROOT);
    }

    /** The text of one event that is not an answer; null for a type it does not know. */
    static String text(JsonObject event) {
        String type = LingoClient.text(event, "type");
        JsonObject data = object(event, "data");
        if (type == null) {
            return null;
        }
        return switch (type) {
            case ANSWERED -> answers(List.of(event));
            case LESSON -> lesson(data);
            case TEST -> test(data);
            case TRANSLATION -> translation(data);
            case SYNCED -> "LingoLLM synchronized " + StringUtils.defaultIfBlank(LingoClient.text(data, "service"), "a practice site") + " for "
                    + profile(data) + ": " + count(data, "reviews", "answer") + " there, " + count(data, "itemsUpdated", "item")
                    + " whose level moved.";
            case REVIEWS_DUE -> reviewsDue(data);
            case STREAK -> streak(data);
            case WEEKLY -> weekly(data);
            default -> null;
        };
    }

    /**
     * One text for answers in a row (a study session), in the order they came: per profile, how many and how many right, by where they
     * were given, the items answered wrong, the items started and the levels gained and lost.
     */
    static String answers(List<JsonObject> events) {
        Map<String, Session> sessions = new LinkedHashMap<>();
        for (JsonObject event : events) {
            JsonObject data = object(event, "data");
            sessions.computeIfAbsent(profile(data), _ -> new Session()).add(data);
        }
        StringBuilder out = new StringBuilder("The user studied in LingoLLM:");
        sessions.forEach((profile, session) -> out.append("\n- ").append(profile).append(": ").append(session));
        return out.toString();
    }

    /** The answers of one profile. */
    private static final class Session {
        int answers;
        int right;
        int started;
        int up;
        int down;
        int burned;
        final Map<String, Integer> sources = new LinkedHashMap<>();
        final List<String> wrong = new ArrayList<>();

        void add(JsonObject data) {
            answers++;
            JsonElement correct = data == null ? null : data.get("correct");
            boolean ok = correct != null && correct.isJsonPrimitive() && correct.getAsBoolean();
            if (ok) {
                right++;
            } else {
                String item = item(object(data, "item"));
                if (!wrong.contains(item)) {
                    wrong.add(item);
                }
            }
            String source = LingoClient.text(data, "source");
            if (source != null) {
                sources.merge(source(source), 1, Integer::sum);
            }
            int before = LEVELS.indexOf(StringUtils.defaultString(LingoClient.text(data, "levelBefore"), "NONE"));
            int after = LEVELS.indexOf(StringUtils.defaultString(LingoClient.text(data, "levelAfter"), "NONE"));
            if (before == 0 && after > 0) {
                started++;
            } else if (before >= 0 && after > before) {
                up++;
            } else if (after >= 0 && after < before) {
                down++;
            }
            if (after == LEVELS.size() - 1 && before != after) {
                burned++;
            }
        }

        @Override
        public String toString() {
            StringBuilder out = new StringBuilder();
            out.append(answers).append(answers == 1 ? " answer, " : " answers, ").append(right).append(" right");
            if (!sources.isEmpty() && !(sources.size() == 1 && sources.containsKey(source("STUDY")))) {
                List<String> parts = new ArrayList<>();
                sources.forEach((name, n) -> parts.add(n + " " + name));
                out.append(" (").append(String.join(", ", parts)).append(')');
            }
            out.append('.');
            if (!wrong.isEmpty()) {
                List<String> named = wrong.subList(0, Math.min(MAX_WRONG, wrong.size()));
                out.append(" Wrong: ").append(String.join(", ", named));
                if (wrong.size() > named.size()) {
                    out.append(" and ").append(wrong.size() - named.size()).append(" more");
                }
                out.append('.');
            }
            List<String> levels = new ArrayList<>();
            if (started > 0) {
                levels.add(started + (started == 1 ? " item" : " items") + " started");
            }
            if (up > 0) {
                levels.add(up + " up a level");
            }
            if (down > 0) {
                levels.add(down + " down a level");
            }
            if (burned > 0) {
                levels.add(burned + " burned (learned for good)");
            }
            if (!levels.isEmpty()) {
                out.append(" SRS: ").append(String.join(", ", levels)).append('.');
            }
            return out.toString();
        }
    }

    private static String source(String source) {
        return switch (source) {
            case "STUDY" -> "in the Study tab";
            case "LESSON" -> "in a lesson";
            case "RANDOM_TEST" -> "in the random test of writing";
            case "WANIKANI" -> "on WaniKani";
            case "BUNPRO" -> "on Bunpro";
            default -> source.toLowerCase(Locale.ROOT);
        };
    }

    /** An item: its name, with its reading or meaning when there is one. */
    private static String item(JsonObject item) {
        String name = StringUtils.defaultIfBlank(LingoClient.text(item, "name"), "?");
        String more = StringUtils.defaultIfBlank(LingoClient.text(item, "reading"), LingoClient.text(item, "meaning"));
        return StringUtils.isBlank(more) || more.equals(name) ? name : name + " (" + more + ")";
    }

    private static String lesson(JsonObject data) {
        JsonObject lesson = object(data, "lesson");
        StringBuilder out = new StringBuilder("The user finished the lesson \"")
                .append(StringUtils.defaultIfBlank(LingoClient.text(lesson, "title"), "?")).append('"');
        String kind = LingoClient.text(lesson, "kind");
        if (kind != null) {
            out.append(" (").append(kind.toLowerCase(Locale.ROOT).replace('_', ' ')).append(')');
        }
        out.append(" in LingoLLM, ").append(profile(data)).append(": ").append(count(data, "items", "item"));
        Integer judged = integer(data, "judged");
        if (judged != null && judged > 0) {
            out.append(", ").append(integer(data, "correct") == null ? 0 : integer(data, "correct")).append(" of ").append(judged)
                    .append(" exercises right");
        }
        return out.append('.').toString();
    }

    private static String test(JsonObject data) {
        JsonObject test = object(data, "test");
        StringBuilder out = new StringBuilder("The user finished the test \"")
                .append(StringUtils.defaultIfBlank(LingoClient.text(test, "name"), "?")).append('"');
        String type = LingoClient.text(test, "type");
        if (type != null) {
            out.append(" (").append(type.toLowerCase(Locale.ROOT).replace('_', ' ')).append(')');
        }
        out.append(" in LingoLLM, ").append(profile(data)).append(": score ").append(number(data, "score")).append(" of ")
                .append(number(data, "maxScore"));
        Integer questions = integer(data, "questions");
        if (questions != null) {
            out.append("; of ").append(questions).append(" questions ").append(integer(data, "correct") == null ? 0 : integer(data, "correct"))
                    .append(" right");
            Integer partial = integer(data, "partial");
            if (partial != null && partial > 0) {
                out.append(", ").append(partial).append(" partly");
            }
        }
        String level = LingoClient.text(data, "level");
        if (level != null) {
            out.append("; the test gives the level ").append(level);
        }
        return out.append('.').toString();
    }

    private static String translation(JsonObject data) {
        StringBuilder out = new StringBuilder("LingoLLM graded the user's translation");
        String topic = LingoClient.text(data, "topic");
        if (StringUtils.isNotBlank(topic)) {
            out.append(" about \"").append(topic).append('"');
        }
        String level = LingoClient.text(data, "level");
        if (level != null) {
            out.append(" (level ").append(level).append(')');
        }
        out.append(", ").append(profile(data)).append(": score ").append(number(data, "score")).append(" of ").append(number(data, "maxScore"));
        Map<String, Integer> verdicts = new LinkedHashMap<>();
        for (JsonElement verdict : array(data, "verdicts")) {
            String name = verdict.isJsonNull() ? "not judged" : switch (verdict.getAsString()) {
                case "CORRECT" -> "correct";
                case "PARTIAL" -> "partly right";
                case "WRONG" -> "wrong";
                default -> verdict.getAsString().toLowerCase(Locale.ROOT).replace('_', ' ');
            };
            verdicts.merge(name, 1, Integer::sum);
        }
        if (!verdicts.isEmpty()) {
            List<String> parts = new ArrayList<>();
            verdicts.forEach((name, n) -> parts.add(n + " " + name));
            out.append("; sentences: ").append(String.join(", ", parts));
        }
        out.append('.');
        String summary = StringUtils.abbreviate(StringUtils.defaultString(LingoClient.text(data, "summary")).strip(), MAX_SUMMARY);
        if (!summary.isEmpty()) {
            out.append("\nLingoLLM's summary: ").append(summary);
        }
        return out.toString();
    }

    private static String reviewsDue(JsonObject data) {
        List<String> parts = new ArrayList<>();
        for (JsonElement element : array(data, "profiles")) {
            if (element.isJsonObject()) {
                JsonObject profile = element.getAsJsonObject();
                String part = profile(profile) + " " + count(profile, "review", "review");
                Integer learn = integer(profile, "learn");
                if (learn != null && learn > 0) {
                    part += " and " + count(profile, "learn", "new item");
                }
                parts.add(part);
            }
        }
        return "In LingoLLM " + count(data, "review", "review") + " wait now: " + String.join("; ", parts) + ".";
    }

    private static String streak(JsonObject data) {
        List<String> parts = new ArrayList<>();
        for (JsonElement element : array(data, "profiles")) {
            if (element.isJsonObject()) {
                JsonObject profile = element.getAsJsonObject();
                parts.add(profile(profile) + " (a streak of " + count(profile, "streak", "day") + ")");
            }
        }
        return "Nothing is done in LingoLLM today yet for " + String.join(", ", parts) + ".";
    }

    private static String weekly(JsonObject data) {
        StringBuilder out = new StringBuilder("The user's week in LingoLLM, ").append(LingoClient.text(data, "from")).append(" to ")
                .append(LingoClient.text(data, "to")).append(':');
        for (JsonElement element : array(data, "profiles")) {
            if (element.isJsonObject()) {
                JsonObject profile = element.getAsJsonObject();
                out.append("\n- ").append(profile(profile)).append(": ").append(integer(profile, "daysActive") == null ? 0 : integer(profile, "daysActive"))
                        .append(" of 7 days active, ").append(count(profile, "lessons", "lesson")).append(", ").append(count(profile, "answers", "answer"))
                        .append(" (").append(integer(profile, "correct") == null ? 0 : integer(profile, "correct")).append(" right)");
                Integer outside = integer(profile, "outsideReviews");
                if (outside != null && outside > 0) {
                    out.append(", ").append(outside).append(" on WaniKani or Bunpro");
                }
                out.append(", a streak of ").append(count(profile, "streak", "day"));
            }
        }
        return out.toString();
    }

    /** The profile an event is about: its own name, else its language; the object itself when it is a profile. */
    static String profile(JsonObject data) {
        JsonObject profile = data != null && data.has("profile") ? object(data, "profile") : data;
        String name = LingoClient.text(profile, "name");
        String language = LingoClient.text(profile, "language");
        String lang = language == null ? null : StringUtils.capitalize(language.toLowerCase(Locale.ROOT).replace('_', ' '));
        if (StringUtils.isNotBlank(name)) {
            return lang == null || name.equalsIgnoreCase(lang) ? name : name + " (" + lang + ")";
        }
        return StringUtils.defaultString(lang, "a profile");
    }

    /** "1 answer", "3 answers". */
    private static String count(JsonObject object, String name, String noun) {
        Integer n = integer(object, name);
        int value = n == null ? 0 : n;
        return value + " " + noun + (value == 1 ? "" : "s");
    }

    private static Integer integer(JsonObject object, String name) {
        JsonElement element = object == null ? null : object.get(name);
        return element != null && element.isJsonPrimitive() && element.getAsJsonPrimitive().isNumber() ? element.getAsInt() : null;
    }

    /** A number as LingoLLM gave it, without a ".0"; "?" when it is not there. */
    private static String number(JsonObject object, String name) {
        JsonElement element = object == null ? null : object.get(name);
        if (element == null || !element.isJsonPrimitive() || !element.getAsJsonPrimitive().isNumber()) {
            return "?";
        }
        double value = element.getAsDouble();
        return value == Math.rint(value) ? String.valueOf((long) value) : String.valueOf(Math.round(value * 10) / 10.0);
    }

    static JsonObject object(JsonObject object, String name) {
        JsonElement element = object == null ? null : object.get(name);
        return element != null && element.isJsonObject() ? element.getAsJsonObject() : null;
    }

    private static JsonArray array(JsonObject object, String name) {
        JsonElement element = object == null ? null : object.get(name);
        return element != null && element.isJsonArray() ? element.getAsJsonArray() : new JsonArray();
    }
}
