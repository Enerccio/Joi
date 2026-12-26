package com.github.enerccio.joi.domain.bodies;

import com.github.enerccio.joi.domain.model.impl.Joi;

/**
 * Something that shows a character to the user: her body moving, her face, her mood. The core tells every bean of this type what to show;
 * they are found by their type ({@link CharacterStages}), and with none she is not seen anywhere.
 */
public interface CharacterStage {

    /**
     * She plays an animation once.
     *
     * @param animation the uuid of the animation ({@code AnimationPack})
     * @return in how many places she is shown now (0 for none: nobody saw it)
     */
    int animate(Joi joi, String animation, String name);

    /**
     * Shows an expression on her face for a moment; the face goes back to her mood's by itself.
     *
     * @param expression the name of the expression, one of her body's
     * @param weight     how strong, 0.1 to 1; null for the default
     * @param seconds    how long; null for the default
     * @return in how many places she is shown now (0 for none: nobody saw it)
     */
    int express(Joi joi, String expression, Double weight, Double seconds);

    /**
     * Her body is another one, or looks or moves differently (a part, an outfit, its files): it is to be read again. Called when the
     * change is committed.
     *
     * @param profile the id of the profile it changed in, for who shows her in that one only; null for all of them
     */
    void bodyChanged(Joi joi, String profile);

    /** Her mood, or how a mood shows on her face, may have changed. Called in the scope of her user. */
    void mood(Joi joi);

    /** The animation she holds, her stance, changed; {@code joi} may be older than the change. Called in the scope of her user. */
    void stance(Joi joi);

    /** Privacy mode was turned on or off ({@code joi} has it as it is now). */
    void privacy(Joi joi);
}
