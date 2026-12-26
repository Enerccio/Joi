package com.github.enerccio.joi.domain.events;

/**
 * Takes the events the core reports about its characters, and decides when and how each is told to her: at once, later, together with
 * others. The application on the core has one bean of this type, or none when its characters are not told what happens around them; the
 * core finds it by its type ({@link EventSinks}).
 */
public interface EventSink {

    /**
     * Takes the event, in the thread and the transaction of the caller: what it stores is undone with the change that is reported.
     *
     * @return the event as it is kept for her, so that a caller who tells her himself can take it out; null when nothing is kept (she
     * is told already)
     */
    CharacterEvent happened(NewEvent event) throws Exception;
}
