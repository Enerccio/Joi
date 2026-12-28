package com.github.enerccio.joi.domain.service;

import com.github.enerccio.joi.domain.alerts.Alert;
import com.github.enerccio.joi.domain.model.impl.Joi;
import com.google.gson.JsonObject;

import java.time.ZonedDateTime;
import java.util.List;

/**
 * Her alerts ({@code set_alert}, see {@code DESIGN.md} → Her alerts): kept on her ({@code Joi.alerts}) and timed by one thread of
 * the server. When one goes off, her function (if any) is called with its arguments, outside a turn
 * ({@link com.github.enerccio.joi.domain.chat.ChatService#alertFunctions}), and she is told her note and what it answered: a turn on
 * a connected node, else a waiting event ({@code alert.went_off}). Every call but {@link #now()} runs in the request scope of her user.
 */
public interface AlertService {

    /** Her alerts, in the order she set them. */
    List<Alert> alerts(Joi joi) throws Exception;

    /**
     * Sets an alert.
     *
     * @param when      a cron expression or a time ({@code AlertTime})
     * @param note      what it is for; null for none
     * @param function  the function called when it goes off, null for a reminder
     * @param arguments its arguments, null for none
     * @param check     whether the function must be offered to her now and the arguments fit its parameters (false for an extension
     *                  that moves its own alerts over, whose functions may not be offered yet)
     * @throws IllegalArgumentException with what is wrong, for her
     */
    Alert add(Joi joi, String when, String note, String function, JsonObject arguments, boolean check) throws Exception;

    /** Removes an alert; false when she has none of that id. */
    boolean remove(Joi joi, String id) throws Exception;

    /** When the alert goes off next, null for never. */
    ZonedDateTime next(Alert alert);

    /** The server's time now, in its zone. */
    ZonedDateTime now();

    /**
     * Makes the alert go off now, as its time would (the tests): her function is called and she is told. A one-time alert is removed.
     *
     * @return what she is told
     */
    String goOff(Joi joi, String id) throws Exception;
}
