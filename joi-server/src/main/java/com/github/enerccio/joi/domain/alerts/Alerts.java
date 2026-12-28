package com.github.enerccio.joi.domain.alerts;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import org.apache.commons.lang3.StringUtils;

import java.util.ArrayList;
import java.util.List;

/** Her alerts as they are kept on her ({@code Joi.alerts}): a JSON array of {@link Alert}s. */
public final class Alerts {

    /** The most alerts one assistant may have. */
    public static final int MAX = 20;
    /** The longest note. */
    public static final int NOTE_LENGTH = 300;

    private Alerts() {
    }

    /** The alerts of the JSON; what cannot be read is left out. */
    public static List<Alert> read(String json) {
        List<Alert> alerts = new ArrayList<>();
        if (StringUtils.isBlank(json)) {
            return alerts;
        }
        try {
            JsonElement parsed = JsonParser.parseString(json);
            if (parsed.isJsonArray()) {
                for (JsonElement element : parsed.getAsJsonArray()) {
                    Alert alert = element.isJsonObject() ? Alert.of(element.getAsJsonObject()) : null;
                    if (alert != null) {
                        alerts.add(alert);
                    }
                }
            }
        } catch (RuntimeException e) {
            // a broken value is no alerts
        }
        return alerts;
    }

    /** The JSON of the alerts, null for none. */
    public static String write(List<Alert> alerts) {
        if (alerts == null || alerts.isEmpty()) {
            return null;
        }
        JsonArray array = new JsonArray();
        alerts.forEach(alert -> array.add(alert.json()));
        return array.toString();
    }
}
