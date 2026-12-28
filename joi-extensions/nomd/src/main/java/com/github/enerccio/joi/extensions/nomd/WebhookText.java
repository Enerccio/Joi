package com.github.enerccio.joi.extensions.nomd;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import org.apache.commons.lang3.StringUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import static com.github.enerccio.joi.extensions.nomd.NomdText.array;
import static com.github.enerccio.joi.extensions.nomd.NomdText.number;
import static com.github.enerccio.joi.extensions.nomd.NomdText.object;

/**
 * nomd's webhook events as the short, factual texts of her events ({@code EXTENSION_EVENT}): what happened in nomd, never what she
 * should do. Energy is kcal, the macronutrients grams (nomd's units in its webhooks); a value nomd left out is left out here too.
 */
final class WebhookText {

    static final String ADDED = "diary.entry.added";
    static final String CHANGED = "diary.entry.changed";
    static final String DELETED = "diary.entry.deleted";
    static final String DAY_FINISHED = "diary.day.finished";
    /** nomd's evaluation of a finished day. */
    static final String EVALUATION = "diary.evaluation.ready";
    /** nomd's evaluation of a day not finished yet: what is logged so far. */
    static final String EVALUATION_UNFINISHED = "diary.evaluation.unfinished";
    static final String BUDGET_EXCEEDED = "budget.exceeded";
    /** A cheat meal set or taken back on the day, or what the day repays of one changed. */
    static final String CHEAT_CHANGED = "diary.cheat.changed";
    static final String TARGETS_SHORT = "targets.short";
    static final String NOTHING_LOGGED = "diary.nothing_logged";
    static final String BIOMETRIC = "biometric.recorded";
    static final String WEEKLY = "summary.weekly";
    static final String PING = "ping";

    /** The types that become events, in nomd's order (ping never does). */
    static final List<String> TYPES = List.of(ADDED, CHANGED, DELETED, DAY_FINISHED, EVALUATION, EVALUATION_UNFINISHED, CHEAT_CHANGED, BUDGET_EXCEEDED, TARGETS_SHORT,
            NOTHING_LOGGED, BIOMETRIC, WEEKLY);

    /** How much of nomd's evaluation of a day goes into her event. */
    static final int MAX_EVALUATION = 4000;

    private WebhookText() {
    }

    /** Whether the type is one about an entry of the diary (several in a row become one event). */
    static boolean entry(String type) {
        return ADDED.equals(type) || CHANGED.equals(type) || DELETED.equals(type);
    }

    /** The kind of her event: {@code extension.nomd.<kind>}. */
    static String kind(String type) {
        return entry(type) ? "diary_entries" : type.replace('.', '_').toLowerCase(Locale.ROOT);
    }

    /** The text of one event that is not about an entry; null for a type it does not know. */
    static String text(JsonObject event) {
        String type = NomdText.text(event, "type");
        String day = NomdText.text(event, "day");
        JsonObject data = object(event, "data");
        if (type == null) {
            return null;
        }
        return switch (type) {
            case DAY_FINISHED -> dayFinished(day, data);
            case EVALUATION, EVALUATION_UNFINISHED -> {
                String text = StringUtils.abbreviate(StringUtils.defaultString(NomdText.text(data, "text")).strip(), MAX_EVALUATION);
                String which = EVALUATION.equals(type) ? "the day " + day : "the day " + day + " so far (the day is not finished: more may be eaten)";
                yield "nomd wrote its evaluation of " + which + (text.isEmpty() ? "." : ":\n" + text);
            }
            case BUDGET_EXCEEDED -> {
                JsonObject cheat = object(data, "cheat");
                String text = "The user went over the energy budget in nomd on " + day + ": eaten " + kcal(number(data, "eaten"))
                        + " of a budget of " + kcal(number(data, "budget")) + ".";
                String said = NomdText.cheat(cheat, day);
                yield said == null ? text : text + " " + said;
            }
            case CHEAT_CHANGED -> {
                JsonObject cheat = object(data, "cheat");
                String said = NomdText.cheat(cheat, day);
                yield said != null ? "nomd's cheat meal changed on " + day + ". " + said
                        : "In nomd, no cheat meal concerns the day " + day + " any more: its budget is not lowered by one.";
            }
            case TARGETS_SHORT -> {
                List<String> parts = new ArrayList<>();
                for (JsonElement element : array(data, "macros")) {
                    if (element.isJsonObject()) {
                        JsonObject macro = element.getAsJsonObject();
                        parts.add(NomdText.text(macro, "nutrient") + " " + grams(number(macro, "amount")) + " of " + grams(number(macro, "target")));
                    }
                }
                if (number(data, "water") != null) {
                    parts.add("water " + water(data));
                }
                yield "In nomd the user is short of their targets on " + day + " so far: " + (parts.isEmpty() ? "?" : String.join(", ", parts)) + ".";
            }
            case NOTHING_LOGGED -> "Nothing is logged in nomd's diary on " + day + " yet.";
            case BIOMETRIC -> biometric(data);
            case WEEKLY -> weekly(day, data);
            case ADDED, CHANGED, DELETED -> entries(List.of(event));
            default -> null;
        };
    }

    /** One text for entry events in a row, in the order they came: a line each, under the day (or days) they are on. */
    static String entries(List<JsonObject> events) {
        List<String> days = events.stream().map(e -> StringUtils.defaultString(NomdText.text(e, "day"), "?")).distinct().toList();
        StringBuilder out = new StringBuilder();
        if (events.size() == 1) {
            JsonObject event = events.getFirst();
            out.append("nomd's diary on ").append(days.getFirst()).append(cheatMeal(event) ? " (the user's cheat meal day)" : "").append(", ")
                    .append(verb(event)).append(": ")
                    .append(entryLine(object(event, "data"))).append('.');
            return out.toString();
        }
        out.append("nomd's diary changed (").append(events.size()).append(" entries");
        out.append(days.size() == 1 ? " on " + days.getFirst() : ", on " + String.join(", ", days)).append("):");
        for (JsonObject event : events) {
            out.append("\n- ").append(verb(event)).append(": ").append(entryLine(object(event, "data")));
            if (cheatMeal(event)) {
                out.append(" [cheat meal day]");
            }
            if (days.size() > 1) {
                out.append(" (").append(StringUtils.defaultString(NomdText.text(event, "day"), "?")).append(')');
            }
        }
        return out.toString();
    }

    /** Whether the entry is on the user's cheat meal day (going over the budget is intended there). */
    private static boolean cheatMeal(JsonObject event) {
        JsonObject data = object(event, "data");
        return data != null && data.has("cheatMeal") && data.get("cheatMeal").isJsonPrimitive() && data.get("cheatMeal").getAsBoolean();
    }

    /** What happened to the entry; one added as planned is food the user means to eat. */
    private static String verb(JsonObject event) {
        String type = NomdText.text(event, "type");
        boolean planned = NomdText.planned(object(event, "data"));
        return switch (StringUtils.defaultString(type)) {
            case ADDED -> planned ? "planned (not eaten yet)" : "logged";
            case CHANGED -> planned ? "changed (still planned)" : "changed";
            case DELETED -> planned ? "removed (it was planned)" : "removed";
            default -> type;
        };
    }

    /** {@code 150 g Greek yogurt (1 cup) at breakfast, 08:15 — 130 kcal, protein 15 g, carbs 6 g, fat 4 g} */
    static String entryLine(JsonObject data) {
        StringBuilder out = new StringBuilder();
        Double grams = number(data, "grams");
        if (grams != null) {
            out.append(grams(grams)).append(' ');
        }
        out.append(StringUtils.defaultIfBlank(NomdText.text(object(data, "food"), "name"), "a food"));
        JsonObject portion = object(data, "portion");
        if (NomdText.text(portion, "name") != null) {
            Double count = number(portion, "count");
            out.append(" (").append(count == null || count == 1 ? "" : NomdText.num(count) + " × ").append(NomdText.text(portion, "name")).append(')');
        }
        String group = NomdText.text(object(data, "mealGroup"), "name");
        if (group != null) {
            out.append(" at ").append(group.toLowerCase(Locale.ROOT));
        }
        String time = NomdText.text(data, "time");
        if (time != null) {
            out.append(group != null ? ", " : " at ").append(time);
        }
        List<String> values = new ArrayList<>();
        if (number(data, "energy") != null) {
            values.add(kcal(number(data, "energy")));
        }
        for (String macro : List.of("protein", "carbs", "fat")) {
            if (number(data, macro) != null) {
                values.add(macro + " " + grams(number(data, macro)));
            }
        }
        if (!values.isEmpty()) {
            out.append(" — ").append(String.join(", ", values));
        }
        return out.toString();
    }

    private static String dayFinished(String day, JsonObject data) {
        StringBuilder out = new StringBuilder("The user finished the day ").append(day).append(" in nomd: eaten ").append(kcal(number(data, "eaten")));
        if (number(data, "burned") != null && number(data, "burned") > 0) {
            out.append(", burned ").append(kcal(number(data, "burned")));
        }
        if (number(data, "budget") != null) {
            out.append(", budget ").append(kcal(number(data, "budget")));
        }
        Double left = number(data, "left");
        if (left != null) {
            out.append(left >= 0 ? ", " + kcal(left) + " left" : ", " + kcal(-left) + " over");
        }
        out.append('.');
        List<String> macros = new ArrayList<>();
        for (JsonElement element : array(data, "macros")) {
            if (!element.isJsonObject()) {
                continue;
            }
            JsonObject macro = element.getAsJsonObject();
            Double amount = number(macro, "amount");
            StringBuilder line = new StringBuilder(StringUtils.defaultString(NomdText.text(macro, "nutrient"), "?")).append(' ').append(grams(amount));
            if (number(macro, "target") != null) {
                line.append(" of ").append(grams(number(macro, "target")));
            }
            Double below = number(macro, "below");
            Double above = number(macro, "above");
            if (amount != null && below != null && amount < below) {
                line.append(" (too little)");
            } else if (amount != null && above != null && amount > above) {
                line.append(" (too much)");
            }
            macros.add(line.toString());
        }
        if (!macros.isEmpty()) {
            out.append(" Macronutrients: ").append(String.join(", ", macros)).append('.');
        }
        if (number(data, "water") != null) {
            out.append(" Water: ").append(water(data)).append('.');
        }
        String cheat = NomdText.cheat(object(data, "cheat"), day);
        if (cheat != null) {
            out.append(' ').append(cheat);
        }
        return out.toString();
    }

    private static String biometric(JsonObject data) {
        String metric = StringUtils.defaultString(NomdText.text(data, "metric"), "a measurement").replace('_', ' ');
        StringBuilder out = new StringBuilder("nomd recorded ");
        Double value = number(data, "value");
        if (value != null) {
            out.append(metric).append(' ').append(NomdText.num(value));
            String unit = NomdText.text(data, "unit");
            if (unit != null) {
                out.append(unit.equals("%") ? "" : " ").append(unit);
            }
        } else {
            out.append("a ").append(metric);
        }
        String at = NomdText.text(data, "measuredAt");
        if (at != null) {
            out.append(", measured ").append(at);
        }
        String origin = NomdText.text(data, "origin");
        if (origin != null) {
            out.append(" (").append(origin).append(')');
        }
        return out.append('.').toString();
    }

    private static String weekly(String day, JsonObject data) {
        String from = StringUtils.defaultString(NomdText.text(data, "from"), day);
        String to = NomdText.text(data, "to");
        StringBuilder out = new StringBuilder("nomd's summary of the week ").append(from).append(to == null ? "" : " to " + to).append(':');
        Double logged = number(data, "daysLogged");
        Double finished = number(data, "daysFinished");
        if (logged != null) {
            out.append(' ').append(Math.round(logged)).append(" days logged");
            if (finished != null) {
                out.append(", ").append(Math.round(finished)).append(" finished");
            }
            out.append('.');
        }
        JsonObject average = object(data, "average");
        List<String> values = new ArrayList<>();
        if (number(average, "energy") != null) {
            values.add(kcal(number(average, "energy")));
        }
        for (String macro : List.of("protein", "carbs", "fat")) {
            if (number(average, macro) != null) {
                values.add(macro + " " + grams(number(average, macro)));
            }
        }
        if (!values.isEmpty()) {
            out.append(" Average per logged day: ").append(String.join(", ", values)).append('.');
        }
        Double start = number(data, "weightStart");
        Double end = number(data, "weightEnd");
        Double change = number(data, "weightChange");
        if (start != null && end != null) {
            out.append(" Weight ").append(NomdText.num(start)).append(" → ").append(NomdText.num(end));
            if (change != null) {
                out.append(" (").append(change > 0 ? "+" : "").append(NomdText.num(change)).append(')');
            }
            out.append('.');
        }
        List<String> cheats = new ArrayList<>();
        for (JsonElement element : array(data, "cheatMeals")) {
            if (element.isJsonPrimitive()) {
                cheats.add(element.getAsString());
            }
        }
        if (!cheats.isEmpty()) {
            out.append(" Cheat meal days: ").append(String.join(", ", cheats)).append('.');
        }
        return out.toString();
    }

    /**
     * The day's water as nomd's water bar counts it: {@code water} drunk, {@code waterFood} in food and drinks and {@code waterEstimated}
     * for foods without a water value (the last two from nomd that sends them), against {@code waterGoal}:
     * {@code 2150 ml of 2300 ml (1250 ml drunk, 900 ml in food)}.
     */
    private static String water(JsonObject data) {
        double drunk = Math.max(0, number(data, "water"));
        double food = Math.max(0, number(data, "waterFood") == null ? 0 : number(data, "waterFood"));
        double estimated = Math.max(0, number(data, "waterEstimated") == null ? 0 : number(data, "waterEstimated"));
        StringBuilder out = new StringBuilder(NomdText.num(drunk + food + estimated)).append(" ml");
        if (number(data, "waterGoal") != null) {
            out.append(" of ").append(NomdText.num(number(data, "waterGoal"))).append(" ml");
        }
        if (food + estimated > 0) {
            out.append(" (").append(NomdText.num(drunk)).append(" ml drunk, ").append(NomdText.num(food)).append(" ml in food");
            if (estimated > 0) {
                out.append(", about ").append(NomdText.num(estimated)).append(" ml estimated");
            }
            out.append(')');
        }
        return out.toString();
    }

    private static String kcal(Double value) {
        return NomdText.num(value == null ? null : (double) Math.round(value)) + " kcal";
    }

    private static String grams(Double value) {
        return NomdText.num(value) + " g";
    }
}
