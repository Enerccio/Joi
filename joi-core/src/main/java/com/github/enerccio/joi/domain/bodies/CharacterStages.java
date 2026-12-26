package com.github.enerccio.joi.domain.bodies;

import com.github.enerccio.joi.domain.model.impl.Joi;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * All the places a character is shown in: the {@link CharacterStage}s of the application, told together. They are looked up at each call
 * and not injected: they use services that use this one.
 */
public class CharacterStages {

    @Autowired
    private ObjectProvider<CharacterStage> stages;

    /** See {@link CharacterStage#animate}; the sum of all. */
    public int animate(Joi joi, String animation, String name) {
        return stages.stream().mapToInt(stage -> stage.animate(joi, animation, name)).sum();
    }

    /** See {@link CharacterStage#express}; the sum of all. */
    public int express(Joi joi, String expression, Double weight, Double seconds) {
        return stages.stream().mapToInt(stage -> stage.express(joi, expression, weight, seconds)).sum();
    }

    /** See {@link CharacterStage#bodyChanged}. */
    public void bodyChanged(Joi joi, String profile) {
        stages.forEach(stage -> stage.bodyChanged(joi, profile));
    }

    /** See {@link CharacterStage#mood}. */
    public void mood(Joi joi) {
        stages.forEach(stage -> stage.mood(joi));
    }

    /** See {@link CharacterStage#stance}. */
    public void stance(Joi joi) {
        stages.forEach(stage -> stage.stance(joi));
    }

    /** See {@link CharacterStage#privacy}. */
    public void privacy(Joi joi) {
        stages.forEach(stage -> stage.privacy(joi));
    }
}
