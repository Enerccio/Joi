package com.github.enerccio.joi.extensions.nomd;

import com.github.enerccio.joi.domain.model.impl.Joi;
import com.github.enerccio.joi.extensions.ExtensionConfig;
import com.github.enerccio.joi.extensions.ExtensionHook;
import com.github.enerccio.joi.extensions.JoiExtensionContext;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.apache.commons.lang3.StringUtils;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

/**
 * nomd's outgoing webhooks, received at her address of the hook {@value #NAME}: each call is checked (the signature
 * {@code X-Nomd-Signature: sha256=<hex HMAC-SHA256(secret, X-Nomd-Timestamp + "." + raw body)>} with the secret of her settings, a
 * timestamp at most {@link #MAX_SKEW} off), an event seen before (nomd sends it again with the same id when an answer did not come) is
 * answered and dropped, and the call is answered at once; the event is told to her afterwards, on a thread of the extension, as
 * {@link WebhookText} writes it. Entries of the diary that come in a row (logging a meal is often several) wait until none came for
 * {@link #quiet} (at most {@link #longest}) and are told as one event; another event tells the waiting entries first. A ping, a type
 * not known and a type she was not set to hear of are answered 200 and told nothing.
 */
final class NomdWebhook implements ExtensionHook {

    static final String NAME = "webhook";
    /** How far the timestamp of a call may be from now. */
    static final Duration MAX_SKEW = Duration.ofMinutes(5);
    /** How many events' ids are remembered (per server, over all assistants). */
    static final int SEEN = 5000;
    /** The version of nomd's envelope this reads. */
    static final int VERSION = 1;

    private final JoiExtensionContext context;
    private final Clock clock;
    private final Duration quiet;
    private final Duration longest;
    /** The client of an assistant's settings, to ask nomd which key is hers. */
    private final ClientOf clients;
    /** Which key is hers, by assistant id: found once for the address and the key of her settings. */
    private final Map<Long, OwnKey> ownKeys = new java.util.concurrent.ConcurrentHashMap<>();
    /** Tells her the events, one at a time, in the order they came. */
    private final ScheduledExecutorService worker;
    /** The ids of the events seen, oldest first: assistant id and event id. */
    private final Set<String> seen = new LinkedHashSet<>();
    /** The entries that wait to be told, by assistant id. */
    private final Map<Long, Batch> batches = new HashMap<>();

    /** The client of the settings in force for an assistant; throws when nomd is not set up. */
    @FunctionalInterface
    interface ClientOf {
        NomdClient of(Joi joi) throws Exception;
    }

    /** The uuid of her key in nomd, for the address and the key (a hash of them) it was asked with. */
    private record OwnKey(String settings, String uuid) {
    }

    /** Entries of one assistant that wait. */
    private static final class Batch {
        final Joi joi;
        final long first;
        final List<JsonObject> events = new ArrayList<>();
        ScheduledFuture<?> flush;

        Batch(Joi joi, long first) {
            this.joi = joi;
            this.first = first;
        }
    }

    NomdWebhook(JoiExtensionContext context, Clock clock, Duration quiet, Duration longest, ClientOf clients) {
        this.context = context;
        this.clients = clients;
        this.clock = clock;
        this.quiet = quiet;
        this.longest = longest;
        this.worker = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread thread = new Thread(r, "nomd-webhook");
            thread.setDaemon(true);
            return thread;
        });
    }

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public String label() {
        return "nomd's webhook address";
    }

    @Override
    public String description() {
        return "Paste it into nomd → Settings → Webhooks, and the secret nomd shows there into the webhook secret above.";
    }

    @Override
    public Answer handle(Joi joi, Call call) throws Exception {
        if (!"POST".equals(call.method())) {
            return new Answer(405, "Use POST");
        }
        ExtensionConfig config = context.settings(joi);
        String secret = StringUtils.strip(config.value(NomdExtension.WEBHOOK_SECRET));
        if (StringUtils.isEmpty(secret)) {
            return new Answer(403, "The webhook secret is not set in Joi");
        }
        String problem = verify(secret, call.header("X-Nomd-Timestamp"), call.header("X-Nomd-Signature"), call.body(), clock.millis() / 1000);
        if (problem != null) {
            context.log().info("A call of nomd's webhook of the assistant {} was refused: {}", joi.getId(), problem);
            return new Answer(401, problem);
        }
        JsonObject event;
        try {
            JsonElement parsed = JsonParser.parseString(call.text());
            if (!parsed.isJsonObject()) {
                return new Answer(400, "Not an event");
            }
            event = parsed.getAsJsonObject();
        } catch (RuntimeException e) {
            return new Answer(400, "Not JSON");
        }
        String id = StringUtils.defaultIfBlank(NomdText.text(event, "id"), call.header("X-Nomd-Delivery"));
        String type = NomdText.text(event, "type");
        if (id == null || type == null) {
            return new Answer(400, "The event has no id or type");
        }
        if (!remember(joi.getId() + "/" + id)) {
            return Answer.ok("Seen before");
        }
        Double version = NomdText.number(event, "version");
        if (version != null && version.intValue() != VERSION) {
            context.log().info("nomd sent an event of version {}, not {}: ignored", version, VERSION);
            return Answer.ok("Version not known");
        }
        if (WebhookText.PING.equals(type)) {
            return Answer.ok("Pong");
        }
        if (!WebhookText.TYPES.contains(type)) {
            return Answer.ok("Type not known");
        }
        if (!wanted(config, type)) {
            return Answer.ok("Not one she hears of");
        }
        worker.execute(() -> accept(joi, type, event));
        return Answer.ok("Received");
    }

    /**
     * Why the call is refused, null when the signature is the secret's over the timestamp and the raw body and the timestamp is at most
     * {@link #MAX_SKEW} from now.
     */
    static String verify(String secret, String timestamp, String signature, byte[] body, long now) {
        if (StringUtils.isBlank(timestamp) || StringUtils.isBlank(signature)) {
            return "The signature or the timestamp is missing";
        }
        long seconds;
        try {
            seconds = Long.parseLong(timestamp.strip());
        } catch (NumberFormatException e) {
            return "The timestamp is not a number";
        }
        if (Math.abs(now - seconds) > MAX_SKEW.toSeconds()) {
            return "The timestamp is too old or too new";
        }
        byte[] expected = sign(secret, timestamp.strip(), body).getBytes(StandardCharsets.US_ASCII);
        byte[] given = signature.strip().toLowerCase(Locale.ROOT).getBytes(StandardCharsets.US_ASCII);
        return MessageDigest.isEqual(expected, given) ? null : "The signature is wrong";
    }

    /** {@code sha256=<hex HMAC-SHA256(secret's UTF-8 bytes, timestamp + "." + body)>}, as nomd signs. */
    static String sign(String secret, String timestamp, byte[] body) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            mac.update((timestamp + ".").getBytes(StandardCharsets.UTF_8));
            return "sha256=" + java.util.HexFormat.of().formatHex(mac.doFinal(body));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("HMAC-SHA256 is not available", e);
        }
    }

    /** Whether the user set her to hear of the type: all of them when the setting is empty. */
    static boolean wanted(ExtensionConfig config, String type) {
        String events = StringUtils.strip(config.value(NomdExtension.WEBHOOK_EVENTS));
        if (StringUtils.isEmpty(events)) {
            return true;
        }
        return Arrays.stream(events.split("[,\\s]+")).map(s -> s.strip().toLowerCase(Locale.ROOT)).anyMatch(s -> s.equals(type)
                || s.endsWith(".*") && type.startsWith(s.substring(0, s.length() - 1)));
    }

    /** Remembers the id; false when it was seen already. Keeps the newest {@link #SEEN}. */
    private boolean remember(String key) {
        synchronized (seen) {
            if (!seen.add(key)) {
                return false;
            }
            if (seen.size() > SEEN) {
                seen.remove(seen.iterator().next());
            }
            return true;
        }
    }

    /** On the worker: an entry waits for the next; anything else tells the waiting entries, then itself. */
    private void accept(Joi joi, String type, JsonObject event) {
        try {
            if (type.startsWith("diary.entry.") && hers(joi, event)) {
                return;
            }
            if (WebhookText.entry(type)) {
                long now = clock.millis();
                Batch batch = batches.computeIfAbsent(joi.getId(), _ -> new Batch(joi, now));
                batch.events.add(event);
                if (batch.flush != null) {
                    batch.flush.cancel(false);
                }
                long wait = Math.max(0, Math.min(quiet.toMillis(), batch.first + longest.toMillis() - now));
                batch.flush = worker.schedule(() -> flush(joi.getId()), wait, TimeUnit.MILLISECONDS);
                return;
            }
            flush(joi.getId());
            String text = WebhookText.text(event);
            if (text != null) {
                tell(joi, WebhookText.kind(type), text, payload(List.of(event)));
            }
        } catch (Throwable t) {
            context.log().warn("nomd's event {} could not be told: {}", type, t.getMessage(), t);
        }
    }

    /**
     * Whether the change of a diary entry the event is about was made with her own key (her functions logging food): nomd names the key
     * that made a change of its API or MCP as {@code actor.key}, and she knows what she did. An event without an actor, from another key,
     * or when nomd can not be asked which key is hers, is not hers: it is told. What follows from her change (the budget passed) is not
     * hers: she did not see it happen.
     */
    private boolean hers(Joi joi, JsonObject event) {
        String actor = NomdText.text(NomdText.object(event, "actor"), "key");
        if (actor == null) {
            return false;
        }
        try {
            // on the worker: her settings are read as her user
            return context.asUserOf(joi, () -> {
                ExtensionConfig config = context.settings(joi);
                if (!NomdExtension.configured(config)) {
                    return false;
                }
                String settings = fingerprint(config.value(NomdExtension.URL), config.value(NomdExtension.API_KEY));
                OwnKey known = ownKeys.get(joi.getId());
                if (known == null || !known.settings().equals(settings)) {
                    String uuid = clients.of(joi).keyId();
                    known = new OwnKey(settings, uuid);
                    if (uuid != null) {
                        ownKeys.put(joi.getId(), known);
                    }
                }
                return actor.equals(known.uuid());
            });
        } catch (Exception e) {
            context.log().info("nomd's event could not be checked for being her own change, told: {}", e.getMessage());
            return false;
        }
    }

    /** A hash of what the key is asked with, so the key itself is not kept. */
    private static String fingerprint(String url, String key) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            digest.update(StringUtils.strip(url).getBytes(StandardCharsets.UTF_8));
            digest.update((byte) 0);
            digest.update(StringUtils.strip(key).getBytes(StandardCharsets.UTF_8));
            return java.util.HexFormat.of().formatHex(digest.digest());
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("SHA-256 is not available", e);
        }
    }

    /** On the worker: tells the assistant's waiting entries as one event. */
    private void flush(Long joiId) {
        Batch batch = batches.remove(joiId);
        if (batch == null || batch.events.isEmpty()) {
            return;
        }
        if (batch.flush != null) {
            batch.flush.cancel(false);
        }
        try {
            tell(batch.joi, WebhookText.kind(WebhookText.ADDED), WebhookText.entries(batch.events), payload(batch.events));
        } catch (Throwable t) {
            context.log().warn("nomd's entries could not be told: {}", t.getMessage(), t);
        }
    }

    private void tell(Joi joi, String kind, String text, JsonObject payload) throws Exception {
        context.asUserOf(joi, () -> context.tell(joi, kind, text, payload));
    }

    /** What is stored with a queued event: nomd's events as they came. */
    private static JsonObject payload(List<JsonObject> events) {
        JsonObject payload = new JsonObject();
        JsonArray all = new JsonArray();
        events.forEach(all::add);
        payload.add("events", all);
        return payload;
    }

    /** Tells every waiting entry now, and waits until it is told (the extension's unload, the tests). */
    void drain() throws Exception {
        worker.submit(() -> new ArrayList<>(batches.keySet()).forEach(this::flush)).get(30, TimeUnit.SECONDS);
    }

    /** Tells what waits and stops the worker. */
    void close() {
        try {
            drain();
        } catch (Exception e) {
            context.log().warn("nomd's waiting entries could not be told: {}", e.getMessage());
        }
        worker.shutdownNow();
    }

    /** The ids remembered, for tests. */
    int seenCount() {
        synchronized (seen) {
            return seen.size();
        }
    }
}
