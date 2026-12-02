package com.github.enerccio.joi.extensions.lingollm;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import org.apache.commons.lang3.StringUtils;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * LingoLLM's usage (the JSON of {@code GET usage} and {@code GET languages/<uuid>/usage}) in short lines the model reads: per profile
 * what was done (only the counts that are not zero), the login streak, and for more than a day the days that had anything.
 */
final class UsageText {

    private UsageText() {
    }

    /** The usage of all the profiles ({@code GET usage}). */
    static String all(JsonObject usage) {
        StringBuilder out = new StringBuilder();
        String from = LingoClient.text(usage, "from");
        String to = LingoClient.text(usage, "to");
        out.append(period(from, to)).append(':');
        JsonArray profiles = array(usage, "profiles");
        Map<String, String> names = new HashMap<>();
        if (profiles.isEmpty()) {
            out.append("\n- The user has no language profiles in LingoLLM.");
            return out.toString();
        }
        for (JsonElement element : profiles) {
            JsonObject profile = element.getAsJsonObject();
            String name = name(profile);
            names.put(LingoClient.text(profile, "uuid"), StringUtils.defaultIfBlank(StringUtils.strip(LingoClient.text(profile, "name")),
                    StringUtils.defaultString(LingoClient.text(profile, "template"), "?")));
            out.append("\n- ").append(name).append(": ").append(counts(object(profile, "totals"))).append(streak(profile));
        }
        if (!StringUtils.equals(from, to)) {
            out.append("\nAll profiles together: ").append(counts(object(usage, "totals"))).append('.');
            days(out, usage, names);
        }
        return out.toString();
    }

    /** The usage of one profile ({@code GET languages/<uuid>/usage}). */
    static String one(JsonObject usage) {
        StringBuilder out = new StringBuilder();
        String from = LingoClient.text(usage, "from");
        String to = LingoClient.text(usage, "to");
        out.append(name(object(usage, "profile"))).append(", ").append(StringUtils.uncapitalize(period(from, to))).append(": ")
                .append(counts(object(usage, "totals"))).append(streak(usage));
        if (!StringUtils.equals(from, to)) {
            days(out, usage, Map.of());
        }
        return out.toString();
    }

    /** The days that had anything, with their counts (and, for all profiles, which profiles). */
    private static void days(StringBuilder out, JsonObject usage, Map<String, String> names) {
        List<String> lines = new ArrayList<>();
        for (JsonElement element : array(usage, "days")) {
            JsonObject day = element.getAsJsonObject();
            if (empty(day)) {
                continue;
            }
            StringBuilder line = new StringBuilder("\n  ").append(LingoClient.text(day, "day")).append(": ").append(counts(day));
            JsonArray used = array(day, "profiles");
            if (!used.isEmpty() && !names.isEmpty()) {
                List<String> which = new ArrayList<>();
                used.forEach(p -> which.add(names.getOrDefault(LingoClient.text(p.getAsJsonObject(), "uuid"), "?")));
                line.append(" (").append(String.join(", ", which)).append(')');
            }
            lines.add(line.toString());
        }
        out.append(lines.isEmpty() ? "\nNo day had anything." : "\nBy day:" + String.join("", lines));
    }

    private static String period(String from, String to) {
        return StringUtils.equals(from, to) ? "On " + from : "From " + from + " to " + to;
    }

    private static String name(JsonObject profile) {
        String name = LingoClient.text(profile, "name");
        String template = LingoClient.text(profile, "template");
        return StringUtils.isBlank(name) ? StringUtils.defaultString(template, "?")
                : template == null ? name.strip() : name.strip() + " (" + template + ")";
    }

    private static String streak(JsonObject object) {
        JsonElement streak = object.get("loginStreak");
        return streak != null && streak.isJsonPrimitive() ? "; login streak " + streak.getAsInt() + " day" + (streak.getAsInt() == 1 ? "" : "s") : "";
    }

    /** Whether a day did nothing. */
    static boolean empty(JsonObject counts) {
        return counts(counts).equals(NOTHING);
    }

    private static final String NOTHING = "nothing";

    /** The counts that are not zero, in words; "nothing" when all are. */
    static String counts(JsonObject counts) {
        List<String> parts = new ArrayList<>();
        add(parts, number(counts, "logins"), "login", "logins");
        add(parts, number(counts, "lessons"), "lesson finished", "lessons finished");
        JsonObject reviews = object(counts, "reviews");
        int total = number(reviews, "total");
        if (total > 0) {
            parts.add(total + (total == 1 ? " answer" : " answers") + " graded (" + number(reviews, "right") + " right, "
                    + number(reviews, "wrong") + " wrong)");
        }
        JsonObject learned = object(counts, "learned");
        add(parts, number(learned, "started"), "item learned for the first time", "items learned for the first time");
        add(parts, number(learned, "levelUps"), "SRS level up", "SRS level ups");
        add(parts, number(learned, "levelDowns"), "SRS level down", "SRS level downs");
        add(parts, number(learned, "burned"), "item burned", "items burned");
        add(parts, number(counts, "tests"), "test started", "tests started");
        add(parts, number(counts, "stories"), "story written", "stories written");
        add(parts, number(counts, "chatMessages"), "chat message written", "chat messages written");
        return parts.isEmpty() ? NOTHING : String.join(", ", parts);
    }

    private static void add(List<String> parts, int count, String one, String many) {
        if (count > 0) {
            parts.add(count + " " + (count == 1 ? one : many));
        }
    }

    private static int number(JsonObject object, String name) {
        JsonElement value = object == null ? null : object.get(name);
        try {
            return value == null || !value.isJsonPrimitive() ? 0 : value.getAsInt();
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static JsonObject object(JsonObject object, String name) {
        JsonElement value = object == null ? null : object.get(name);
        return value != null && value.isJsonObject() ? value.getAsJsonObject() : new JsonObject();
    }

    private static JsonArray array(JsonObject object, String name) {
        JsonElement value = object == null ? null : object.get(name);
        return value != null && value.isJsonArray() ? value.getAsJsonArray() : new JsonArray();
    }
}
