package com.github.enerccio.joi.extensions;

import com.github.enerccio.joi.domain.model.impl.Joi;

import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * An address on Joi's server that another application calls (a webhook), added with {@link JoiExtensionContext#addHook}. Each assistant
 * has her own: {@code <server>/api/v1/hooks/<extension>/<name>/<her uuid>}, shown with the extension's settings in her dialog (Tasks →
 * Extension settings) for the user to paste into the other application. Joi asks for no credentials there: the hook checks the call
 * itself (a signature with a secret from the extension's settings), and answers 2xx quickly (the sender waits; slow work goes to a
 * thread of the extension). The body is at most 1 MB.
 */
public interface ExtensionHook {

    /** The names of hooks: {@code [a-z0-9_-]}, at most 40. */
    Pattern NAME = Pattern.compile("^[a-z0-9_-]{1,40}$");

    /** Names the hook in its address: never changes, unique inside the extension. */
    String name();

    /** The label of its address in her dialog. */
    String label();

    /** A line under the address (what to paste it into), null for none. */
    default String description() {
        return null;
    }

    /**
     * A call of her address, in the request scope of her user (as {@link JoiExtensionContext#asUserOf}). An exception is logged and
     * answered 500.
     */
    Answer handle(Joi joi, Call call) throws Exception;

    /**
     * A call of a hook.
     *
     * @param method  the HTTP method, upper case
     * @param headers the headers, names in lower case
     * @param query   the parameters of the query string, the first value of each
     * @param body    the raw body, as it came (for a signature over its bytes)
     */
    record Call(String method, Map<String, String> headers, Map<String, String> query, byte[] body) {

        public Call {
            method = method == null ? "GET" : method.toUpperCase(Locale.ROOT);
            headers = Map.copyOf(headers);
            query = Map.copyOf(query);
            body = body == null ? new byte[0] : body;
        }

        /** The header, null when it was not sent. */
        public String header(String name) {
            return headers.get(name.toLowerCase(Locale.ROOT));
        }

        /** The body as UTF-8 text. */
        public String text() {
            return new String(body, StandardCharsets.UTF_8);
        }
    }

    /**
     * What a hook answers: a status and a short text (plain text, never a secret).
     */
    record Answer(int status, String text) {

        public Answer {
            if (status < 100 || status > 599) {
                throw new IllegalArgumentException("Not an HTTP status: " + status);
            }
            text = text == null ? "" : text;
        }

        /** 200 with the text. */
        public static Answer ok(String text) {
            return new Answer(200, text);
        }
    }
}
