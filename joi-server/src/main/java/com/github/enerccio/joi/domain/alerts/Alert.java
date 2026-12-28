package com.github.enerccio.joi.domain.alerts;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import org.apache.commons.lang3.StringUtils;

import java.time.Instant;

/**
 * An alert she set ({@code set_alert}): at a time, or at the times of a cron expression, the server calls her function with the
 * arguments and tells her the note and what it answered (see {@code AlertService}). Kept on her as JSON ({@code Joi.alerts}, {@link Alerts}).
 *
 * @param id        short, random, what she removes it by
 * @param cron      the cron expression as Spring reads it (six fields), null for a one-time alert
 * @param at        when a one-time alert goes off, null for a repeating one
 * @param note      what it is for, in her words; null for none
 * @param function  the function called when it goes off, null for a reminder
 * @param arguments the arguments of the function (a JSON object), null for none
 * @param created   when she set it
 * @param last      when a repeating alert last went off (its time, not when it ran), null before the first time; a time after it that
 *                  passed while the server was down is made up for once at the start
 */
public record Alert(String id, String cron, Instant at, String note, String function, JsonObject arguments, Instant created, Instant last) {

    public Alert(String id, String cron, Instant at, String note, String function, JsonObject arguments, Instant created) {
        this(id, cron, at, note, function, arguments, created, null);
    }

    /** The same alert, gone off at {@code time}. */
    public Alert wentOff(Instant time) {
        return new Alert(id, cron, at, note, function, arguments, created, time);
    }

    /** Whether it goes off once. */
    public boolean once() {
        return cron == null;
    }

    /** The cron expression as she wrote it: without the seconds put before five fields. */
    public String shortCron() {
        return cron == null ? null : AlertTime.shortCron(cron);
    }

    /** The function and its arguments as she is told them ({@code lingollm_usage {"days":1}}), null for none. */
    public String call() {
        if (function == null) {
            return null;
        }
        return arguments == null || arguments.isEmpty() ? function : function + " " + arguments;
    }

    JsonObject json() {
        JsonObject json = new JsonObject();
        json.addProperty("id", id);
        if (cron != null) {
            json.addProperty("cron", cron);
        }
        if (at != null) {
            json.addProperty("at", at.toString());
        }
        if (note != null) {
            json.addProperty("note", note);
        }
        if (function != null) {
            json.addProperty("function", function);
        }
        if (arguments != null && !arguments.isEmpty()) {
            json.add("arguments", arguments.deepCopy());
        }
        if (created != null) {
            json.addProperty("created", created.toString());
        }
        if (last != null) {
            json.addProperty("last", last.toString());
        }
        return json;
    }

    /** The alert of the JSON, null when it is not one (no id, or neither a cron nor a time). */
    static Alert of(JsonObject json) {
        String id = text(json, "id");
        String cron = text(json, "cron");
        Instant at = instant(text(json, "at"));
        if (StringUtils.isBlank(id) || (cron == null) == (at == null)) {
            return null;
        }
        JsonElement arguments = json.get("arguments");
        return new Alert(id, cron, at, text(json, "note"), text(json, "function"),
                arguments != null && arguments.isJsonObject() ? arguments.getAsJsonObject().deepCopy() : null, instant(text(json, "created")),
                instant(text(json, "last")));
    }

    private static String text(JsonObject json, String name) {
        JsonElement value = json.get(name);
        return value == null || !value.isJsonPrimitive() ? null : StringUtils.defaultIfBlank(value.getAsString(), null);
    }

    private static Instant instant(String text) {
        try {
            return text == null ? null : Instant.parse(text);
        } catch (RuntimeException e) {
            return null;
        }
    }
}
