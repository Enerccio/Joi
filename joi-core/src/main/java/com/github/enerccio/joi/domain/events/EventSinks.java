package com.github.enerccio.joi.domain.events;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.Optional;

/**
 * Where the core reports what happened around a character: hands it to the {@link EventSink} of the application. The sink is looked up
 * when something is reported and not injected: it uses services that use the core's.
 */
public class EventSinks {

    @Autowired
    private ObjectProvider<EventSink> sink;

    /**
     * Reports the event, in the caller's thread and transaction.
     *
     * @return the event as it is kept for her; empty when nothing is kept (there is no sink, or she was told at once)
     */
    public Optional<CharacterEvent> report(NewEvent event) throws Exception {
        EventSink found = sink.getIfAvailable();
        return found == null ? Optional.empty() : Optional.ofNullable(found.happened(event));
    }
}
