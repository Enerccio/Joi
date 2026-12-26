package com.github.enerccio.joi.domain.bodies;

import com.github.enerccio.joi.domain.model.impl.Joi;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * The {@link CharacterStage} of the application of the core's tests: records what the core tells it, as a line of text. It shows nobody, as
 * a server without a connected node, until a test says that it shows a character ({@link #show}).
 */
public class RecordingStage implements CharacterStage {

    private record Told(Long joi, String what) {
    }

    private final List<Told> told = new CopyOnWriteArrayList<>();
    private final Map<Long, Integer> places = new ConcurrentHashMap<>();

    /** From now on she is shown in so many places. */
    public void show(Joi joi, int count) {
        places.put(joi.getId(), count);
    }

    /** What the stage was told of the character, the oldest first. The tests share the application, so a test asks for its own. */
    public List<String> of(Joi joi) {
        return told.stream().filter(line -> Objects.equals(line.joi(), joi.getId())).map(Told::what).toList();
    }

    private int tell(Joi joi, String what) {
        told.add(new Told(joi.getId(), what));
        return places.getOrDefault(joi.getId(), 0);
    }

    @Override
    public int animate(Joi joi, String animation, String name) {
        return tell(joi, "animate " + animation + " " + name);
    }

    @Override
    public int express(Joi joi, String expression, Double weight, Double seconds) {
        return tell(joi, "express " + expression + " " + weight + " " + seconds);
    }

    @Override
    public void bodyChanged(Joi joi, String profile) {
        tell(joi, "body " + profile);
    }

    @Override
    public void mood(Joi joi) {
        tell(joi, "mood " + joi.getMood());
    }

    @Override
    public void stance(Joi joi) {
        tell(joi, "stance");
    }

    @Override
    public void privacy(Joi joi) {
        tell(joi, "privacy " + joi.isPrivacyMode());
    }
}
