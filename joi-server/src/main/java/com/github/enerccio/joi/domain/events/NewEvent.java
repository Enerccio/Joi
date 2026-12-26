package com.github.enerccio.joi.domain.events;

import com.github.enerccio.joi.domain.model.impl.Joi;
import com.google.gson.JsonObject;

import java.util.Date;

/**
 * Something that happened around a character, as the core reports it ({@link EventSinks#report}).
 *
 * @param joi     whom it is about
 * @param kind    what happened ({@link JoiEvents})
 * @param at      when
 * @param text    what she is told of it, ready to be read by the model
 * @param payload its data, as the kind describes them
 */
public record NewEvent(Joi joi, String kind, Date at, String text, JsonObject payload) {

    /** The change of a value from one to another (the payload's {@code from} and {@code to}, each null for none). */
    public static NewEvent change(Joi joi, String kind, Date at, String text, String from, String to) {
        JsonObject payload = new JsonObject();
        payload.addProperty("from", from);
        payload.addProperty("to", to);
        return new NewEvent(joi, kind, at, text, payload);
    }
}
