package com.github.enerccio.joi.domain.events;

/** An event about a character as the application's {@link EventSink} keeps it, to tell her. */
public interface CharacterEvent {

    /** The kind of the event ({@link JoiEvents}). */
    String getKind();

    /** What she is told. */
    String getText();
}
