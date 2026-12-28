package com.github.enerccio.joi.domain.events;

/**
 * The kinds of the assistant's own events, beside the core's {@link JoiEvents}: her tasks, her alerts and the extensions. A kind is
 * stored, so it never changes.
 */
public final class AssistantEvents {

    /**
     * A task of hers ended (payload: {@code task}, its uuid; {@code status}: {@code done}, {@code failed}, {@code denied} or
     * {@code cancelled}). The text has what she is told, the result of a search included.
     */
    public static final String TASK_ENDED = "task.ended";

    /** An alert she set went off ({@code AlertService}); payload: {@code alert}, {@code function}. */
    public static final String ALERT_WENT_OFF = "alert.went_off";

    /**
     * What an extension told her ({@code JoiExtensionContext.tell}): {@code extension.<symbolic name>.<kind>}, the kind the
     * extension's own (payload: the extension's).
     */
    public static String extension(String owner, String kind) {
        return "extension." + owner + "." + kind;
    }

    private AssistantEvents() {
    }
}
