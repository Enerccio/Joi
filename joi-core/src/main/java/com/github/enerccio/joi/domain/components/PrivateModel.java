package com.github.enerccio.joi.domain.components;

import com.github.enerccio.llm.commons.domain.model.impl.AI;
import com.google.gson.JsonObject;

/**
 * The mark of a text model that keeps what it is sent in the house: it runs on the user's own machine or network, so private
 * messages, the full text of the summaries and private memories may be sent to it (see {@code DESIGN.md} → Privacy mode). A
 * model without the mark is external: it gets the public text only. Off by default, kept in the AI's attributes under
 * {@code "joi"} like {@link TextModelTypes}: {@code {"joi": {"private": true}}}. Written through {@code AIService.save}.
 */
public final class PrivateModel {

    static final String PRIVATE = "private";

    private PrivateModel() {
    }

    /**
     * @return whether the AI is marked private (null is not)
     */
    public static boolean is(AI ai) {
        return ai != null && ai.getAttributes() != null && ai.getAttributes().get(TextModelTypes.ATTRIBUTE) instanceof JsonObject joi
                && joi.get(PRIVATE) != null && joi.get(PRIVATE).isJsonPrimitive() && joi.get(PRIVATE).getAsBoolean();
    }

    /**
     * Marks the AI private or not, keeping whatever else Joi stored on it. Save the AI afterwards.
     */
    public static void set(AI ai, boolean on) {
        if (ai.getAttributes() == null) {
            ai.setAttributes(new JsonObject());
        }
        JsonObject joi = ai.getAttributes().get(TextModelTypes.ATTRIBUTE) instanceof JsonObject existing ? existing : new JsonObject();
        if (on) {
            joi.addProperty(PRIVATE, true);
        } else {
            joi.remove(PRIVATE);
        }
        ai.getAttributes().add(TextModelTypes.ATTRIBUTE, joi);
    }
}
