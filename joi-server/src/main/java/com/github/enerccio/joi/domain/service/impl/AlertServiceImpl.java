package com.github.enerccio.joi.domain.service.impl;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.github.enerccio.joi.domain.alerts.Alert;
import com.github.enerccio.joi.domain.alerts.AlertTime;
import com.github.enerccio.joi.domain.alerts.Alerts;
import com.github.enerccio.joi.domain.chat.ChatService;
import com.github.enerccio.joi.domain.events.AssistantEvents;
import com.github.enerccio.joi.domain.model.impl.Joi;
import com.github.enerccio.joi.domain.model.impl.QueuedEvent;
import com.github.enerccio.joi.domain.tools.AssistantPromptField;
import com.github.enerccio.joi.domain.service.AlertService;
import com.github.enerccio.joi.domain.service.JoiService;
import com.github.enerccio.joi.domain.service.NodeService;
import com.github.enerccio.joi.domain.service.PersonaService;
import com.github.enerccio.joi.domain.service.QueuedEventService;
import com.github.enerccio.joi.domain.templates.AlertEventTemplateData;
import com.github.enerccio.llm.commons.bound.ApiRequestAttributes;
import com.github.enerccio.llm.commons.bound.SessionPoint;
import com.github.enerccio.llm.commons.bound.ThreadCopyRequestAttributes.InRequestScope;
import com.github.enerccio.llm.commons.domain.security.model.User;
import com.github.enerccio.llm.commons.domain.security.service.UserService;
import com.github.enerccio.llm.commons.domain.service.function.FunctionDefinition;
import com.github.enerccio.llm.commons.domain.service.function.FunctionSet;
import com.github.enerccio.llm.commons.utils.AppClock;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import org.apache.commons.lang3.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Her alerts, timed by one thread ({@code joi-alerts}); what goes off runs on a virtual thread, as her user. A repeating alert is timed
 * again from the time it went off, and that time is kept on it ({@link Alert#last()}); a one-time alert is removed before its function is
 * called (it goes off once, also when the call hangs). At the start, after {@link #START_PROPERTY a few seconds}, the alerts of every
 * assistant are timed; what was due while the server was down goes off then, once and late: a one-time alert whose time passed, and a
 * repeating one with a time between its last one (or when it was set) and now (the latest such time; she is told when it was due).
 */
public class AlertServiceImpl implements AlertService, InitializingBean, DisposableBean {

    private static final Logger log = LoggerFactory.getLogger(AlertServiceImpl.class);

    /** How long her function may take. */
    static final Duration CALL_LIMIT = Duration.ofMinutes(2);
    /** How late a one-time alert may go off before she is told it was due earlier. */
    private static final Duration LATE = Duration.ofMinutes(1);
    private static final DateTimeFormatter WHEN = DateTimeFormatter.ofPattern("EEE yyyy-MM-dd HH:mm", Locale.ENGLISH);

    @Autowired
    private JoiService joiService;

    @Autowired
    private UserService userService;

    @Autowired
    private PersonaService personaService;

    @Autowired
    private QueuedEventService queuedEventService;

    @Autowired
    @Lazy
    private ChatService chatService;

    @Autowired
    @Lazy
    private NodeService nodeService;

    /** Seconds after the start before the alerts are read and timed (a system property); negative: never (the tests time them by hand). */
    public static final String START_PROPERTY = "joi.alerts.start-seconds";

    private Clock clock = AppClock.INSTANCE;
    private ScheduledExecutorService timer;
    private ExecutorService runner;
    /** The next time of each alert, by {@code <assistant id>:<alert id>}. */
    private final Map<String, ScheduledFuture<?>> scheduled = new ConcurrentHashMap<>();

    /** The clock (the tests). */
    public void setClock(Clock clock) {
        this.clock = clock;
    }

    @Override
    public void afterPropertiesSet() {
        timer = Executors.newSingleThreadScheduledExecutor(Thread.ofPlatform().name("joi-alerts").daemon().factory());
        runner = Executors.newThreadPerTaskExecutor(Thread.ofVirtual().name("joi-alert ", 0).factory());
        int startSeconds = Integer.getInteger(START_PROPERTY, 5);
        if (startSeconds >= 0) {
            timer.schedule(this::start, startSeconds, TimeUnit.SECONDS);
        }
    }

    @Override
    public void destroy() {
        if (timer != null) {
            timer.shutdownNow();
        }
        if (runner != null) {
            runner.shutdownNow();
        }
        scheduled.clear();
    }

    /** Times the alerts of every assistant that has some. */
    public void start() {
        try {
            for (Joi joi : joiService.findAll()) {
                if (joi.isDeleted() || StringUtils.isBlank(joi.getAlerts())) {
                    continue;
                }
                try {
                    List<Alert> alerts = Alerts.read(joi.getAlerts());
                    for (Alert alert : alerts) {
                        Instant missed = missed(alert);
                        if (missed != null) {
                            Long joiId = joi.getId();
                            runner.execute(() -> wentOff(joiId, alert.id(), missed));
                        }
                    }
                    schedule(joi, alerts);
                } catch (Exception e) {
                    log.warn("The alerts of assistant {} were not timed: {}", joi.getId(), e.getMessage());
                }
            }
        } catch (Exception e) {
            log.warn("The alerts were not timed: {}", e.getMessage(), e);
        }
    }

    // ----------------------------------------------------------------------------------------------------------------
    // her alerts
    // ----------------------------------------------------------------------------------------------------------------

    @Override
    public List<Alert> alerts(Joi joi) throws Exception {
        Joi stored = joiService.find(joi.getId());
        return stored == null ? List.of() : Alerts.read(stored.getAlerts());
    }

    @Override
    public Alert add(Joi joi, String when, String note, String function, JsonObject arguments, boolean check) throws Exception {
        AlertTime.When time = AlertTime.parse(when, now());
        String name = StringUtils.defaultIfBlank(StringUtils.strip(function), null);
        JsonObject args = arguments == null || arguments.isEmpty() ? null : arguments.deepCopy();
        if (name == null && args != null) {
            throw new IllegalArgumentException("Arguments without a function: name the function, or leave the arguments out for a reminder");
        }
        if (name != null && check) {
            FunctionSet functions = chatService.alertFunctions(joi, AssistantEvents.ALERT_WENT_OFF);
            FunctionDefinition definition = functions.getDefinitions().stream().filter(f -> f.getName().equals(name)).findFirst().orElse(null);
            if (definition == null) {
                throw new IllegalArgumentException("The function " + name + " cannot be called by an alert: it is not one of your functions "
                        + "now, or it is a tool of a node or an alert function");
            }
            String problem = checkArguments(definition.getParametersSchema(), args == null ? new JsonObject() : args);
            if (problem != null) {
                throw new IllegalArgumentException("The arguments do not fit " + name + ": " + problem);
            }
        }
        String text = StringUtils.defaultIfBlank(StringUtils.normalizeSpace(note), null);
        Alert alert = new Alert(UUID.randomUUID().toString().substring(0, 8), time.cron(), time.at(),
                StringUtils.abbreviate(text, Alerts.NOTE_LENGTH), name, args, clock.instant());
        List<Alert> saved = change(joi, list -> {
            if (list.size() >= Alerts.MAX) {
                throw new IllegalArgumentException("You have " + Alerts.MAX + " alerts already: remove one first");
            }
            list.add(alert);
        });
        schedule(joi, saved);
        return alert;
    }

    @Override
    public boolean remove(Joi joi, String id) throws Exception {
        String wanted = StringUtils.strip(id);
        boolean[] removed = new boolean[1];
        List<Alert> saved = change(joi, list -> removed[0] = list.removeIf(alert -> alert.id().equals(wanted)));
        if (removed[0]) {
            schedule(joi, saved);
        }
        return removed[0];
    }

    /** Changes her stored alerts; the list as saved. */
    private List<Alert> change(Joi joi, java.util.function.Consumer<List<Alert>> change) throws Exception {
        AtomicReference<List<Alert>> result = new AtomicReference<>();
        AtomicReference<RuntimeException> refused = new AtomicReference<>();
        synchronized (this) {
            joiService.update(joi, stored -> {
                List<Alert> list = new ArrayList<>(Alerts.read(stored.getAlerts()));
                try {
                    change.accept(list);
                } catch (RuntimeException e) {
                    refused.set(e);
                    return;
                }
                stored.setAlerts(Alerts.write(list));
                result.set(list);
            });
        }
        if (refused.get() != null) {
            throw refused.get();
        }
        return result.get() == null ? List.of() : result.get();
    }

    @Override
    public ZonedDateTime next(Alert alert) {
        if (alert.once()) {
            return alert.at().atZone(clock.getZone());
        }
        return AlertTime.next(alert.cron(), now());
    }

    @Override
    public ZonedDateTime now() {
        return ZonedDateTime.now(clock);
    }

    /**
     * Whether the arguments fit the function's parameters: the required ones are there, none is unknown (when the schema names them),
     * each has its type and, with an enum, one of its values. Null when they fit, else what is wrong.
     */
    static String checkArguments(ObjectNode schema, JsonObject arguments) {
        if (schema == null) {
            return null;
        }
        JsonNode properties = schema.get("properties");
        JsonNode required = schema.get("required");
        if (required != null && required.isArray()) {
            for (JsonNode name : required) {
                if (!arguments.has(name.asText()) || arguments.get(name.asText()).isJsonNull()) {
                    return "\"" + name.asText() + "\" is required";
                }
            }
        }
        if (properties == null || !properties.isObject()) {
            return null;
        }
        for (Map.Entry<String, JsonElement> entry : arguments.entrySet()) {
            JsonNode property = properties.get(entry.getKey());
            if (property == null) {
                List<String> known = new ArrayList<>();
                properties.fieldNames().forEachRemaining(known::add);
                return "no parameter \"" + entry.getKey() + "\" (the parameters: " + String.join(", ", known) + ")";
            }
            JsonElement value = entry.getValue();
            if (value.isJsonNull()) {
                continue;
            }
            String type = property.path("type").asText(null);
            if (type != null && !fits(type, value)) {
                return "\"" + entry.getKey() + "\" is not of the type " + type;
            }
            JsonNode allowed = property.get("enum");
            if (allowed != null && allowed.isArray() && value.isJsonPrimitive()) {
                boolean found = false;
                for (JsonNode option : allowed) {
                    found |= option.asText().equals(value.getAsString());
                }
                if (!found) {
                    List<String> options = new ArrayList<>();
                    allowed.forEach(option -> options.add(option.asText()));
                    return "\"" + entry.getKey() + "\" is one of " + String.join(", ", options);
                }
            }
        }
        return null;
    }

    private static boolean fits(String type, JsonElement value) {
        return switch (type) {
            case "string" -> value.isJsonPrimitive() && value.getAsJsonPrimitive().isString();
            case "boolean" -> value.isJsonPrimitive() && value.getAsJsonPrimitive().isBoolean();
            case "number" -> value.isJsonPrimitive() && value.getAsJsonPrimitive().isNumber();
            case "integer" -> value.isJsonPrimitive() && value.getAsJsonPrimitive().isNumber()
                    && value.getAsBigDecimal().stripTrailingZeros().scale() <= 0;
            case "object" -> value.isJsonObject();
            case "array" -> value.isJsonArray();
            default -> true;
        };
    }

    /**
     * The latest time of a repeating alert that passed while the server was down: after its last time (or when it was set) and before now;
     * null for none, and for a one-time alert (its own time is timed at once when it has passed).
     */
    public Instant missed(Alert alert) {
        if (alert.once()) {
            return null;
        }
        Instant since = alert.last() != null ? alert.last() : alert.created();
        if (since == null) {
            return null;
        }
        ZonedDateTime limit = now();
        ZonedDateTime latest = null;
        ZonedDateTime next = AlertTime.next(alert.cron(), since.atZone(clock.getZone()));
        // at most a year of times: a repeating alert is at most every 15 minutes
        for (int i = 0; next != null && next.isBefore(limit) && i < 40_000; i++) {
            latest = next;
            next = AlertTime.next(alert.cron(), next);
        }
        return latest == null ? null : latest.toInstant();
    }

    // ----------------------------------------------------------------------------------------------------------------
    // the timer
    // ----------------------------------------------------------------------------------------------------------------

    /** Times her alerts anew: the ones timed before are let go. */
    void schedule(Joi joi, List<Alert> alerts) {
        if (timer == null || timer.isShutdown()) {
            return;
        }
        String prefix = joi.getId() + ":";
        synchronized (scheduled) {
            for (Iterator<Map.Entry<String, ScheduledFuture<?>>> it = scheduled.entrySet().iterator(); it.hasNext(); ) {
                Map.Entry<String, ScheduledFuture<?>> entry = it.next();
                if (entry.getKey().startsWith(prefix)) {
                    entry.getValue().cancel(false);
                    it.remove();
                }
            }
            for (Alert alert : alerts) {
                timeNext(joi.getId(), alert, now());
            }
        }
    }

    /** How many alert times wait (the tests). */
    public int timed() {
        return scheduled.size();
    }

    private void timeNext(Long joiId, Alert alert, ZonedDateTime after) {
        if (timer.isShutdown()) {
            return;
        }
        ZonedDateTime at = alert.once() ? alert.at().atZone(clock.getZone()) : AlertTime.next(alert.cron(), after);
        if (at == null) {
            log.warn("The alert {} of assistant {} has no next time: {}", alert.id(), joiId, alert.cron());
            return;
        }
        String key = joiId + ":" + alert.id();
        long delay = Math.max(0, Duration.between(now(), at).toMillis());
        AtomicReference<ScheduledFuture<?>> self = new AtomicReference<>();
        synchronized (scheduled) {
            ScheduledFuture<?> future = timer.schedule(() -> {
                synchronized (scheduled) {
                    // let go or timed anew meanwhile
                    if (scheduled.get(key) != self.get()) {
                        return;
                    }
                    scheduled.remove(key);
                    if (!alert.once()) {
                        // the next time after this one, not after now: a clock that ran a little early would go off twice
                        timeNext(joiId, alert, at.isAfter(now()) ? at : now());
                    }
                }
                runner.execute(() -> wentOff(joiId, alert.id(), at.toInstant()));
            }, delay, TimeUnit.MILLISECONDS);
            self.set(future);
            scheduled.put(key, future);
        }
    }

    private void wentOff(Long joiId, String id, Instant due) {
        try {
            Joi joi = joiService.find(joiId);
            if (joi == null || joi.isDeleted()) {
                return;
            }
            asUserOf(joi, () -> fire(joi, id, due));
        } catch (Exception e) {
            log.warn("The alert {} of assistant {} did not reach her: {}", id, joiId, e.getMessage(), e);
        }
    }

    @Override
    public String goOff(Joi joi, String id) throws Exception {
        return fire(joi, id, clock.instant());
    }

    /** Calls her function and tells her; null when the alert is gone. In her user's scope. */
    private String fire(Joi joi, String id, Instant due) throws Exception {
        Alert alert = alerts(joi).stream().filter(a -> a.id().equals(id)).findFirst().orElse(null);
        if (alert == null) {
            return null;
        }
        if (alert.once()) {
            // it goes off once, also when what follows fails or hangs
            change(joi, list -> list.removeIf(a -> a.id().equals(id)));
        } else {
            // the time it went off: a time after it that the server misses is made up for at the start
            change(joi, list -> list.replaceAll(a -> a.id().equals(id) && (a.last() == null || due.isAfter(a.last())) ? a.wentOff(due) : a));
        }
        AlertEventTemplateData data = new AlertEventTemplateData();
        data.names(joiService.name(joi), personaService.userName());
        data.setNote(alert.note());
        data.setFunction(alert.call());
        Instant now = clock.instant();
        Instant dueAt = alert.once() ? alert.at() : due;
        if (Duration.between(dueAt, now).compareTo(LATE) > 0) {
            data.setDue(WHEN.format(dueAt.atZone(clock.getZone())));
        }
        if (alert.function() != null) {
            try {
                FunctionSet functions = chatService.alertFunctions(joi, AssistantEvents.ALERT_WENT_OFF);
                if (!functions.contains(alert.function())) {
                    data.setError("The function " + alert.function() + " is not one of your functions now (denied meanwhile, its extension "
                            + "not loaded, or not set up)");
                } else {
                    // the function runs on another thread: in her user's scope too, as in a turn (an extension reads its settings there)
                    RequestAttributes scope = RequestContextHolder.getRequestAttributes();
                    Executor inScope = work -> runner.execute(() -> {
                        try (InRequestScope _ = new InRequestScope(scope)) {
                            work.run();
                        }
                    });
                    String result = functions.call(alert.function(), alert.arguments() == null ? "{}" : alert.arguments().toString(), inScope,
                            () -> false).get(CALL_LIMIT.toSeconds(), TimeUnit.SECONDS);
                    data.setResult(StringUtils.defaultIfBlank(StringUtils.strip(result), "(nothing)"));
                }
            } catch (ExecutionException e) {
                Throwable cause = e.getCause() == null ? e : e.getCause();
                data.setError(StringUtils.defaultIfBlank(cause.getMessage(), cause.getClass().getSimpleName()));
            } catch (TimeoutException e) {
                data.setError("It took longer than " + CALL_LIMIT.toMinutes() + " minutes");
            } catch (Exception e) {
                log.warn("The function {} of the alert {} failed: {}", alert.function(), alert.id(), e.getMessage(), e);
                data.setError(StringUtils.defaultIfBlank(e.getMessage(), e.getClass().getSimpleName()));
            }
        }
        String rendered = personaService.render(joi, AssistantPromptField.ALERT_EVENT, data).strip();
        // a node plays it as a plain turn about events
        if (!nodeService.tell(joi, rendered, NodeServiceImpl.EVENTS_WAITED, AssistantEvents.ALERT_WENT_OFF)) {
            JsonObject payload = new JsonObject();
            payload.addProperty("alert", alert.id());
            if (alert.function() != null) {
                payload.addProperty("function", alert.function());
            }
            QueuedEvent event = new QueuedEvent();
            event.setJoi(joi);
            event.setKind(AssistantEvents.ALERT_WENT_OFF);
            event.setOccurredAt(AppClock.now());
            event.setText(rendered);
            // told only in privacy mode, when it came in it
            event.setSecret(joiService.find(joi.getId()).isPrivacyMode());
            event.setPayload(payload.toString());
            queuedEventService.save(event);
        }
        return rendered;
    }

    private <T> T asUserOf(Joi joi, Callable<T> work) throws Exception {
        User owner = joi.getOwner() == null ? null : userService.find(joi.getOwner().getId());
        if (owner == null || owner.isDeleted()) {
            throw new IllegalStateException("The user of the assistant " + joi.getId() + " is gone");
        }
        try (ApiRequestAttributes attributes = new ApiRequestAttributes(owner, new SessionPoint());
             InRequestScope _ = new InRequestScope(attributes)) {
            return work.call();
        }
    }
}
