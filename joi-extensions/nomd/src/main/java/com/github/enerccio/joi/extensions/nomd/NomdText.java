package com.github.enerccio.joi.extensions.nomd;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import org.apache.commons.lang3.StringUtils;

import java.math.BigDecimal;
import java.math.MathContext;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * nomd's JSON in short lines the model reads: a food with its id, values and portions (what she needs to log it), a food whole with
 * every nutrient, a day of the diary, nomd's proposal for a meal and the foods its model created.
 */
final class NomdText {

    private NomdText() {
    }

    /** A food as a list shows it, in one line: name, kind, id, energy and macronutrients, portions, what was logged last. */
    static String foodLine(JsonObject food) {
        StringBuilder out = new StringBuilder(name(food));
        out.append(" — ").append(StringUtils.defaultString(text(food, "kind"), "food")).append(" — id ").append(text(food, "id"));
        boolean perUnit = bool(food, "perUnit");
        out.append(" — ").append(macros(food)).append(perUnit ? " per " + StringUtils.defaultIfBlank(text(food, "unitName"), "unit") : " per 100 g");
        String portions = portions(food);
        if (!portions.isEmpty()) {
            out.append(" — portions: ").append(portions);
        }
        Double last = number(food, "lastAmount");
        if (last != null) {
            out.append(" — last logged: ").append(amount(food, last, text(food, "lastPortion")));
        }
        if (!bool(food, "own")) {
            out.append(" — from ").append(StringUtils.defaultIfBlank(text(food, "source"), "nomd's databases")).append(" (not the user's: cannot be changed)");
        }
        return out.toString();
    }

    /** Foods in lines, or {@code none} when there are none; at most {@code max}, with how many more. */
    static String foodLines(JsonArray foods, String none, int max) {
        if (foods.isEmpty()) {
            return none;
        }
        StringBuilder out = new StringBuilder();
        int shown = 0;
        for (JsonElement element : foods) {
            if (!element.isJsonObject()) {
                continue;
            }
            if (shown == max) {
                out.append("\n(and ").append(foods.size() - max).append(" more)");
                break;
            }
            out.append("\n- ").append(foodLine(element.getAsJsonObject()));
            shown++;
        }
        return out.toString();
    }

    /** A food whole: the line, its details, every value it has (with the catalog's names and units) and a recipe's ingredients. */
    static String foodWhole(JsonObject food, JsonObject catalog) {
        StringBuilder out = new StringBuilder(foodLine(food));
        detail(out, "Category", text(food, "category"));
        detail(out, "Barcodes", join(array(food, "barcodes")));
        detail(out, "Values from", text(food, "provenance"));
        detail(out, "Notes", text(food, "notes"));
        detail(out, "The user's description of it", text(food, "aiDescription"));
        detail(out, "The user's own version of nomd's food", text(food, "basedOn"));
        if (bool(food, "carbsWithoutFiber")) {
            out.append("\nIts carbs are a label's without fiber and the fiber is unknown: the total carbs are higher by the fiber.");
        }
        JsonArray ingredients = array(food, "ingredients");
        if (!ingredients.isEmpty()) {
            out.append("\nIngredients (").append(num(number(food, "rawWeight"))).append(" g raw");
            Double cooked = number(food, "finalWeight");
            if (cooked != null) {
                out.append(", ").append(num(cooked)).append(" g cooked");
            }
            out.append("):");
            for (JsonElement element : ingredients) {
                JsonObject ingredient = element.getAsJsonObject();
                JsonObject of = object(ingredient, "food");
                Double amount = number(ingredient, "amount");
                out.append("\n- ").append(amount == null ? "?" : amount(of, amount, text(ingredient, "portion")));
                Double grams = number(ingredient, "grams");
                if (grams != null && text(ingredient, "portion") != null) {
                    out.append(" (").append(num(grams)).append(" g)");
                }
                out.append(" ").append(name(of)).append(" — id ").append(text(of, "id"));
            }
        }
        out.append("\nValues per ").append(bool(food, "perUnit") ? StringUtils.defaultIfBlank(text(food, "unitName"), "unit") : "100 g")
                .append(" (a nutrient not listed is unknown, not zero): ").append(nutrients(array(food, "nutrients"), catalog, false));
        return out.toString();
    }

    /** A day of the diary: entries by group (with their ids), exercise, the energy budget, the totals, the note. */
    static String day(JsonObject day, JsonObject catalog, boolean allNutrients) {
        StringBuilder out = new StringBuilder("The diary of ").append(text(day, "day"));
        if (StringUtils.equals(text(day, "day"), text(day, "today"))) {
            out.append(" (today)");
        }
        out.append(bool(day, "completed") ? ", marked fully logged" : "").append(':');
        Map<String, String> groups = new LinkedHashMap<>();
        for (JsonElement element : array(day, "mealGroups")) {
            groups.put(text(element.getAsJsonObject(), "key"), text(element.getAsJsonObject(), "name"));
        }
        Map<String, List<JsonObject>> byGroup = new LinkedHashMap<>();
        groups.keySet().forEach(key -> byGroup.put(key, new ArrayList<>()));
        for (JsonElement element : array(day, "entries")) {
            JsonObject entry = element.getAsJsonObject();
            String group = text(entry, "mealGroup");
            byGroup.computeIfAbsent(group != null && groups.containsKey(group) ? group : null, _ -> new ArrayList<>()).add(entry);
        }
        if (array(day, "entries").isEmpty()) {
            out.append("\nNothing logged.");
        }
        String country = text(day, "country");
        if (country != null) {
            out.append("\nThe user spent the day in the country ").append(country).append(" (not where they live).");
        }
        for (Map.Entry<String, List<JsonObject>> group : byGroup.entrySet()) {
            if (group.getValue().isEmpty()) {
                continue;
            }
            out.append('\n').append(group.getKey() == null ? "Other" : groups.get(group.getKey())).append(" (group ")
                    .append(StringUtils.defaultString(group.getKey(), "none")).append("):");
            for (JsonObject entry : group.getValue()) {
                out.append("\n- ").append(entryLine(entry));
            }
        }
        JsonArray exercises = array(day, "exercises");
        if (!exercises.isEmpty()) {
            out.append("\nExercise:");
            for (JsonElement element : exercises) {
                JsonObject exercise = element.getAsJsonObject();
                out.append("\n- ").append(StringUtils.defaultIfBlank(text(exercise, "name"), "exercise"));
                Double minutes = number(exercise, "minutes");
                if (minutes != null) {
                    out.append(", ").append(num(minutes)).append(" min");
                }
                out.append(", ").append(num(number(exercise, "energy"))).append(" kcal burned");
            }
        }
        // planned entries count in nomd's totals and budget as the plan
        int planned = 0;
        double plannedEnergy = 0;
        for (JsonElement element : array(day, "entries")) {
            if (planned(element.getAsJsonObject())) {
                planned++;
                Double energy = number(element.getAsJsonObject(), "energy");
                plannedEnergy += energy == null ? 0 : energy;
            }
        }
        if (planned > 0) {
            out.append("\nPlanned, not eaten yet: ").append(planned).append(planned == 1 ? " entry, " : " entries, ").append(num(plannedEnergy))
                    .append(" kcal; the energy and the totals below include them as the plan.");
        }
        JsonObject budget = object(day, "budget");
        out.append("\nEnergy: ").append(num(number(budget, "eaten"))).append(planned > 0 ? " kcal eaten and planned" : " kcal eaten");
        Double burned = number(budget, "burned");
        if (burned != null && burned > 0) {
            out.append(", ").append(num(burned)).append(" burned");
        }
        Double limit = number(budget, "budget");
        if (limit != null) {
            out.append(", budget ").append(num(limit)).append(", ").append(num(number(budget, "left"))).append(" left");
        }
        out.append('.');
        String cheat = cheat(object(day, "cheat"), text(day, "day"));
        if (cheat != null) {
            out.append('\n').append(cheat);
        }
        out.append("\nTotals: ").append(nutrients(array(day, "totals"), catalog, !allNutrients));
        if (day.has("water")) {
            out.append('\n').append(water(day));
        }
        detail(out, "The user's note", text(day, "note"));
        detail(out, "nomd's evaluation", text(day, "aiNote"));
        return out.toString();
    }

    /**
     * The water of a day against its goal, as nomd's water bar counts it: what was drunk, the water in the food and drinks eaten (the
     * {@code water} nutrient of the day's totals, grams as millilitres; {@code water.food} when nomd sends it) and nomd's estimate for
     * foods without a water value ({@code water.estimated}, when sent): {@code Water: 2150 of 2300 ml (1250 ml drunk, 900 ml in food).}
     */
    static String water(JsonObject day) {
        JsonObject water = object(day, "water");
        double drunk = Math.max(0, valueOr(number(water, "amount"), 0));
        Double sent = number(water, "food");
        double food = Math.max(0, sent != null ? sent : valueOr(total(day, "water"), 0));
        double estimated = Math.max(0, valueOr(number(water, "estimated"), 0));
        StringBuilder out = new StringBuilder("Water: ").append(num(drunk + food + estimated)).append(" of ").append(num(number(water, "goal")))
                .append(" ml");
        if (food + estimated > 0) {
            out.append(" (").append(num(drunk)).append(" ml drunk, ").append(num(food)).append(" ml in food");
            if (estimated > 0) {
                out.append(", about ").append(num(estimated)).append(" ml estimated in foods without a water value");
            }
            out.append(')');
        }
        return out.append('.').toString();
    }

    /** A value of the day's totals by its nutrient code; null when not there. */
    private static Double total(JsonObject day, String code) {
        for (JsonElement element : array(day, "totals")) {
            if (element.isJsonObject() && code.equals(text(element.getAsJsonObject(), "code"))) {
                return number(element.getAsJsonObject(), "value");
            }
        }
        return null;
    }

    private static double valueOr(Double value, double fallback) {
        return value == null ? fallback : value;
    }

    /** Whether an entry is planned, not eaten yet. */
    static boolean planned(JsonObject entry) {
        return bool(entry, "planned");
    }

    /** An entry of the diary: planned or not, its id, the amount, the food, grams, energy and macronutrients, the time. */
    static String entryLine(JsonObject entry) {
        JsonObject food = object(entry, "food");
        StringBuilder out = new StringBuilder(planned(entry) ? "[planned] " : "");
        Double amount = number(entry, "amount");
        String unit = text(entry, "unitLabel");
        out.append(amount == null ? "" : num(amount) + (unit == null ? (bool(food, "perUnit") ? " " + StringUtils.defaultIfBlank(text(food, "unitName"), "units") : " g")
                : " × " + unit) + " ");
        out.append(name(food));
        Double grams = number(entry, "grams");
        if (grams != null && unit != null) {
            out.append(" (").append(num(grams)).append(" g)");
        }
        out.append(": ").append(macros(entry));
        if (text(entry, "time") != null) {
            out.append(", at ").append(text(entry, "time"));
        }
        if (bool(entry, "fromStack")) {
            out.append(", from a supplement stack");
        }
        out.append(" — entry ").append(text(entry, "id")).append(", food ").append(text(food, "id"));
        return out.toString();
    }

    /** nomd's answer to a meal: its words, the proposal (nothing logged yet) and the foods it created. */
    static String proposal(JsonObject answer, String day, String mealGroup) {
        StringBuilder out = new StringBuilder("nomd's model says: ").append(StringUtils.defaultIfBlank(text(answer, "text"), "(nothing)").strip());
        JsonArray proposal = array(answer, "proposal");
        if (proposal.isEmpty()) {
            out.append("\nIt proposes nothing to log.");
        } else {
            out.append("\nIts proposal for ").append(day).append(mealGroup == null ? "" : ", group " + mealGroup)
                    .append(" (NOT logged: log it with nomd_log add, the food ids, amounts and portion keys as they are, once the user agrees):");
            for (JsonElement element : proposal) {
                JsonObject entry = element.getAsJsonObject();
                JsonObject food = object(entry, "food");
                Double amount = number(entry, "amount");
                out.append("\n- ").append(amount == null ? "?" : amount(food, amount, text(entry, "portion"))).append(' ').append(name(food));
                String said = text(entry, "amountText");
                if (said != null) {
                    out.append(" (\"").append(said).append("\")");
                }
                Double grams = number(entry, "grams");
                if (grams != null) {
                    out.append(", ").append(num(grams)).append(" g");
                }
                out.append(": ").append(macros(entry)).append(" — food ").append(text(food, "id")).append(", amount ")
                        .append(amount == null ? "?" : num(amount));
                if (text(entry, "portion") != null) {
                    out.append(", portion ").append(text(entry, "portion"));
                }
                if (text(entry, "note") != null) {
                    out.append(" — ").append(text(entry, "note"));
                }
            }
        }
        created(out, array(answer, "created"));
        return out.toString();
    }

    /** nomd's answer to label photos: its words and the foods it found or created. */
    static String labels(JsonObject answer) {
        StringBuilder out = new StringBuilder("nomd's model says: ").append(StringUtils.defaultIfBlank(text(answer, "text"), "(nothing)").strip());
        JsonArray created = array(answer, "created");
        if (created.isEmpty()) {
            out.append("\nIt created no food.");
        }
        created(out, created);
        return out.toString();
    }

    private static void created(StringBuilder out, JsonArray created) {
        if (!created.isEmpty()) {
            out.append("\nFoods it created in nomd (the user's now):").append(foodLines(created, "", Integer.MAX_VALUE));
        }
    }

    /** The nutrients of the catalog: code, name, unit; and the meal groups. */
    static String catalog(JsonObject catalog) {
        StringBuilder out = new StringBuilder("nomd's nutrients (code — name — unit), values per 100 g (per unit for a supplement):");
        for (JsonElement element : array(catalog, "nutrients")) {
            JsonObject nutrient = element.getAsJsonObject();
            out.append("\n- ").append(text(nutrient, "code")).append(" — ").append(text(nutrient, "name")).append(" — ").append(text(nutrient, "unit"));
        }
        out.append("\nMeal groups of the diary (key — name):");
        for (JsonElement element : array(catalog, "mealGroups")) {
            out.append("\n- ").append(text(element.getAsJsonObject(), "key")).append(" — ").append(text(element.getAsJsonObject(), "name"));
        }
        return out.toString();
    }

    /** The main nutrients nomd shows first; with {@code mainOnly} only these. */
    private static final List<String> MAIN = List.of("energy", "protein", "carbs", "fiber", "sugars", "fat", "saturated_fat", "sodium");

    private static String nutrients(JsonArray values, JsonObject catalog, boolean mainOnly) {
        Map<String, String[]> known = new HashMap<>();
        for (JsonElement element : array(catalog, "nutrients")) {
            JsonObject nutrient = element.getAsJsonObject();
            known.put(text(nutrient, "code"), new String[] {text(nutrient, "name"), text(nutrient, "unit")});
        }
        List<String> parts = new ArrayList<>();
        for (JsonElement element : values) {
            JsonObject value = element.getAsJsonObject();
            String code = text(value, "code");
            if (mainOnly && !MAIN.contains(code)) {
                continue;
            }
            String[] info = known.get(code);
            parts.add((info == null ? code : StringUtils.defaultString(info[0], code)) + " " + num(number(value, "value"))
                    + (info == null || info[1] == null ? "" : " " + info[1]));
        }
        return parts.isEmpty() ? "none known" : String.join(", ", parts);
    }

    // --- pieces ----------------------------------------------------------------------------------------------------------

    private static String name(JsonObject food) {
        String brand = text(food, "brand");
        return StringUtils.defaultIfBlank(text(food, "name"), "?") + (StringUtils.isBlank(brand) ? "" : " (" + brand.strip() + ")");
    }

    private static String macros(JsonObject values) {
        return num(number(values, "energy")) + " kcal, protein " + num(number(values, "protein")) + " g, carbs " + num(number(values, "carbs"))
                + " g, fat " + num(number(values, "fat")) + " g";
    }

    /** The portions: name, grams, key; the default one marked. */
    private static String portions(JsonObject food) {
        List<String> parts = new ArrayList<>();
        String preferred = text(food, "defaultPortion");
        for (JsonElement element : array(food, "portions")) {
            JsonObject portion = element.getAsJsonObject();
            Double grams = number(portion, "grams");
            parts.add("\"" + text(portion, "name") + "\"" + (grams == null ? "" : " = " + num(grams) + " g") + " (key " + text(portion, "key") + ")"
                    + (StringUtils.equals(preferred, text(portion, "key")) ? " (default)" : ""));
        }
        return String.join("; ", parts);
    }

    /** An amount in a portion of the food (by its key), else in grams (units for a supplement). */
    private static String amount(JsonObject food, double amount, String portionKey) {
        if (portionKey != null && !portionKey.equals("@grams")) {
            for (JsonElement element : array(food, "portions")) {
                if (portionKey.equals(text(element.getAsJsonObject(), "key"))) {
                    return num(amount) + " × " + text(element.getAsJsonObject(), "name");
                }
            }
            return num(amount) + " × portion " + portionKey;
        }
        return num(amount) + (bool(food, "perUnit") ? " " + StringUtils.defaultIfBlank(text(food, "unitName"), "units") : " g");
    }

    private static void detail(StringBuilder out, String label, String value) {
        if (StringUtils.isNotBlank(value)) {
            out.append('\n').append(label).append(": ").append(value.strip());
        }
    }

    /** A number with three significant digits at most, no trailing zeros; {@code ?} for none. */
    /**
     * nomd's cheat meal as it concerns a day ({@code DayCheat}): the day's own (going over its budget is intended, the 7 days after it
     * pay it off), or the one before it that lowers its budget; null when none concerns it.
     */
    static String cheat(JsonObject cheat, String day) {
        if (cheat == null) {
            return null;
        }
        String blockedBy = text(cheat, "blockedBy");
        String of = text(cheat, "day");
        Double over = number(cheat, "over");
        Double deficit = number(cheat, "deficit");
        Double repay = number(cheat, "repay");
        Double remaining = number(cheat, "remaining");
        String until = text(cheat, "until");
        StringBuilder out = new StringBuilder();
        if (bool(cheat, "on")) {
            out.append("Cheat meal: ").append(day == null ? "this day" : day).append(" is the user's cheat meal day, so going over its budget is "
                    + "intended; what it eats over the budget");
            out.append(over != null && over > 0 ? " (" + num((double) Math.round(over)) + " kcal so far)" : "");
            out.append(" is taken off the budgets of the 7 days after it").append(until == null ? "" : ", until " + until).append('.');
        } else if (of != null) {
            out.append("Cheat meal of ").append(of);
            out.append(over != null ? " (" + num((double) Math.round(over)) + " kcal over its budget)" : "").append(": ");
            if (deficit != null && deficit > 0) {
                out.append("it takes ").append(num((double) Math.round(deficit))).append(" kcal off this day's budget");
                if (repay != null && repay > 0) {
                    out.append(", ").append(num((double) Math.round(repay))).append(" of them repaid early by the user");
                }
                out.append(" (its budget is already lowered by it); ");
            }
            out.append(remaining == null || remaining <= 0 ? "it is paid off." : num((double) Math.round(remaining)) + " kcal are left to pay"
                    + (until == null ? "." : ", until " + until + "."));
        }
        if (blockedBy != null) {
            out.append(out.isEmpty() ? "" : " ").append("No cheat meal can be set on this day: the one of ").append(blockedBy)
                    .append(" is in the way (only one at a time, until it is paid off).");
        }
        return out.isEmpty() ? null : out.toString();
    }

    static String num(Double value) {
        if (value == null) {
            return "?";
        }
        if (Math.abs(value) >= 1000) {
            return String.valueOf(Math.round(value));
        }
        return new BigDecimal(value).round(new MathContext(3)).stripTrailingZeros().toPlainString();
    }

    private static String join(JsonArray values) {
        List<String> parts = new ArrayList<>();
        values.forEach(v -> parts.add(v.getAsString()));
        return String.join(", ", parts);
    }

    static String text(JsonObject object, String name) {
        return NomdClient.text(object, name);
    }

    static Double number(JsonObject object, String name) {
        JsonElement value = object == null ? null : object.get(name);
        try {
            return value == null || !value.isJsonPrimitive() ? null : value.getAsDouble();
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static boolean bool(JsonObject object, String name) {
        JsonElement value = object == null ? null : object.get(name);
        return value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isBoolean() && value.getAsBoolean();
    }

    static JsonObject object(JsonObject object, String name) {
        JsonElement value = object == null ? null : object.get(name);
        return value != null && value.isJsonObject() ? value.getAsJsonObject() : new JsonObject();
    }

    static JsonArray array(JsonObject object, String name) {
        JsonElement value = object == null ? null : object.get(name);
        return value != null && value.isJsonArray() ? value.getAsJsonArray() : new JsonArray();
    }
}
