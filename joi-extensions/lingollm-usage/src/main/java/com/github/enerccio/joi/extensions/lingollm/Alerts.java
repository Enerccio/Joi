package com.github.enerccio.joi.extensions.lingollm;

import com.github.enerccio.joi.domain.model.impl.Joi;
import com.github.enerccio.joi.extensions.JoiExtensionContext;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import org.apache.commons.lang3.StringUtils;
import org.springframework.scheduling.support.CronExpression;

import java.time.Clock;
import java.time.Duration;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiConsumer;

/**
 * The alerts she set: cron expressions at which the extension checks what the user did in LingoLLM that day and tells her. They are
 * kept as the extension's data on the assistant ({@code {"alerts": [...]}}, {@link JoiExtensionContext#saveData}), so they stay over a
 * restart; each is timed by one thread of the extension (in the server's time zone, the clock's). An alert that would have gone off
 * while the server was down is not made up for: the next time counts.
 */
final class Alerts implements AutoCloseable {

    /** The most alerts one assistant may have. */
    static final int MAX = 10;
    /** The shortest time between two times of one alert: she is told about a day, not every minute. */
    static final Duration MIN_INTERVAL = Duration.ofHours(1);

    /**
     * An alert.
     *
     * @param cron    as Spring reads it: seconds, minutes, hours, day of month, month, day of week (a five-field one is stored with
     *                {@code 0} seconds before it)
     * @param note    what she set it for, in her words; null for none
     * @param created when, ISO
     */
    record Alert(String id, String cron, String note, String created) {

        JsonObject json() {
            JsonObject json = new JsonObject();
            json.addProperty("id", id);
            json.addProperty("cron", cron);
            if (note != null) {
                json.addProperty("note", note);
            }
            json.addProperty("created", created);
            return json;
        }
    }

    private final JoiExtensionContext context;
    private final Clock clock;
    private final BiConsumer<Joi, Alert> fire;
    private final ScheduledExecutorService timer;
    /** The next time of each alert, by {@code <assistant id>:<alert id>}. */
    private final Map<String, ScheduledFuture<?>> scheduled = new ConcurrentHashMap<>();

    /**
     * @param fire what an alert does when its time comes (on the extension's thread)
     */
    Alerts(JoiExtensionContext context, Clock clock, BiConsumer<Joi, Alert> fire) {
        this.context = context;
        this.clock = clock;
        this.fire = fire;
        this.timer = Executors.newSingleThreadScheduledExecutor(Thread.ofPlatform().name("lingollm-alerts").daemon().factory());
    }

    // --- the stored alerts --------------------------------------------------------------------------------------------

    static List<Alert> read(JsonObject data) {
        List<Alert> alerts = new ArrayList<>();
        JsonElement list = data == null ? null : data.get("alerts");
        if (list != null && list.isJsonArray()) {
            for (JsonElement element : list.getAsJsonArray()) {
                if (element.isJsonObject()) {
                    JsonObject alert = element.getAsJsonObject();
                    String id = LingoClient.text(alert, "id");
                    String cron = LingoClient.text(alert, "cron");
                    if (id != null && cron != null) {
                        alerts.add(new Alert(id, cron, LingoClient.text(alert, "note"), LingoClient.text(alert, "created")));
                    }
                }
            }
        }
        return alerts;
    }

    /** The data with the alerts put in (the rest of the data kept); none removes the key. */
    static JsonObject write(JsonObject data, List<Alert> alerts) {
        JsonObject copy = data == null ? new JsonObject() : data.deepCopy();
        if (alerts.isEmpty()) {
            copy.remove("alerts");
        } else {
            JsonArray list = new JsonArray();
            alerts.forEach(alert -> list.add(alert.json()));
            copy.add("alerts", list);
        }
        return copy;
    }

    /** The alerts of the assistant, as stored now. In the request scope of her user. */
    List<Alert> of(Joi joi) throws Exception {
        return read(context.data(joi));
    }

    /** Stores her alerts and times them anew. In the request scope of her user. */
    void save(Joi joi, List<Alert> alerts) throws Exception {
        context.saveData(joi, write(context.data(joi), alerts));
        schedule(joi, alerts);
    }

    // --- the cron expressions ------------------------------------------------------------------------------------------

    /**
     * The expression as stored: five fields (minute, hour, day of month, month, day of week) get {@code 0} seconds before them; six
     * are taken as they are, and so are the macros ({@code @daily}...).
     *
     * @throws IllegalArgumentException with what is wrong, for her
     */
    ZonedDateTime check(String cron) {
        String normal = normalize(cron);
        CronExpression expression = parse(normal);
        ZonedDateTime first = expression.next(now());
        if (first == null) {
            throw new IllegalArgumentException("The cron expression \"" + cron + "\" never goes off");
        }
        ZonedDateTime second = expression.next(first);
        if (second != null && Duration.between(first, second).compareTo(MIN_INTERVAL) < 0) {
            throw new IllegalArgumentException("The cron expression \"" + cron + "\" goes off more often than once an hour: an alert is "
                    + "about a day, give it a time of day (e.g. \"0 21 * * *\" for 21:00 every day)");
        }
        return first;
    }

    static String normalize(String cron) {
        String text = StringUtils.normalizeSpace(StringUtils.defaultString(cron));
        if (text.isEmpty()) {
            throw new IllegalArgumentException("Give a cron expression, e.g. \"0 21 * * *\" for 21:00 every day");
        }
        return !text.startsWith("@") && text.split(" ").length == 5 ? "0 " + text : text;
    }

    private static CronExpression parse(String cron) {
        try {
            return CronExpression.parse(cron);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Not a cron expression: \"" + cron + "\" (" + e.getMessage() + "). Five fields: minute, hour, "
                    + "day of month, month, day of week, e.g. \"0 21 * * *\" for 21:00 every day, \"30 8 * * MON-FRI\" for 8:30 on workdays");
        }
    }

    /** When the alert goes off next, null for never. */
    ZonedDateTime next(Alert alert) {
        return next(alert, now());
    }

    private static ZonedDateTime next(Alert alert, ZonedDateTime after) {
        try {
            return CronExpression.parse(alert.cron()).next(after);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    ZonedDateTime now() {
        return ZonedDateTime.now(clock);
    }

    // --- the timer ----------------------------------------------------------------------------------------------------

    /** Times the alerts of every assistant that has some. Called when the extension is loaded. */
    void start() {
        try {
            for (Joi joi : context.assistantsWithData()) {
                try {
                    schedule(joi, context.asUserOf(joi, () -> of(joi)));
                } catch (Exception e) {
                    context.log().warn("The alerts of assistant {} were not timed: {}", joi.getId(), e.getMessage());
                }
            }
        } catch (Exception e) {
            context.log().warn("The alerts were not timed: {}", e.getMessage(), e);
        }
    }

    /** Times her alerts: the ones timed before are let go. */
    void schedule(Joi joi, List<Alert> alerts) {
        String prefix = joi.getId() + ":";
        synchronized (scheduled) {
            scheduled.entrySet().removeIf(entry -> {
                if (entry.getKey().startsWith(prefix)) {
                    entry.getValue().cancel(false);
                    return true;
                }
                return false;
            });
            for (Alert alert : alerts) {
                timeNext(joi, alert, now());
            }
        }
    }

    /** How many alert times wait (for the tests). */
    int timed() {
        return scheduled.size();
    }

    private void timeNext(Joi joi, Alert alert, ZonedDateTime after) {
        if (timer.isShutdown()) {
            return;
        }
        ZonedDateTime at = next(alert, after);
        if (at == null) {
            context.log().warn("The alert {} of assistant {} has no next time: {}", alert.id(), joi.getId(), alert.cron());
            return;
        }
        String key = joi.getId() + ":" + alert.id();
        long delay = Math.max(0, Duration.between(now(), at).toMillis());
        AtomicReference<ScheduledFuture<?>> self = new AtomicReference<>();
        synchronized (scheduled) {
            ScheduledFuture<?> future = timer.schedule(() -> {
                try {
                    fire.accept(joi, alert);
                } catch (Throwable t) {
                    context.log().warn("The alert {} of assistant {} failed: {}", alert.id(), joi.getId(), t.getMessage(), t);
                } finally {
                    // only while it is still this time of the alert (not let go or timed anew meanwhile); the next time after this one,
                    // not after now: a clock that ran a little early would fire twice
                    synchronized (scheduled) {
                        if (scheduled.get(key) == self.get()) {
                            scheduled.remove(key);
                            timeNext(joi, alert, at.isAfter(now()) ? at : now());
                        }
                    }
                }
            }, delay, TimeUnit.MILLISECONDS);
            self.set(future);
            scheduled.put(key, future);
        }
    }

    @Override
    public void close() {
        timer.shutdownNow();
        synchronized (scheduled) {
            scheduled.values().forEach(future -> future.cancel(false));
            scheduled.clear();
        }
    }
}
