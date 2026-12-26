package com.github.enerccio.joi.domain.events;

import com.github.enerccio.joi.domain.model.impl.Joi;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.Date;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * The {@link EventSink} of the application of the core's tests: keeps every event as the core reported it, so that a test can say what a
 * character would be told. Nothing is told, joined or thrown away; what is reported in a transaction that is rolled back is not kept.
 */
public class RecordingEventSink implements EventSink {

    /** An event as it was reported ({@link NewEvent}), its payload as JSON. */
    public record Reported(Long joi, String kind, Date at, String text, String payload) implements CharacterEvent {

        @Override
        public String getKind() {
            return kind;
        }

        @Override
        public String getText() {
            return text;
        }

        public String getPayload() {
            return payload;
        }
    }

    private final List<Reported> reported = new CopyOnWriteArrayList<>();

    @Override
    public CharacterEvent happened(NewEvent event) {
        Reported kept = new Reported(event.joi().getId(), event.kind(), event.at(), event.text(), event.payload().toString());
        reported.add(kept);
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCompletion(int status) {
                    if (status == STATUS_ROLLED_BACK) {
                        reported.removeIf(other -> other == kept);
                    }
                }
            });
        }
        return kept;
    }

    /** What was reported of the character, the oldest first. The tests share the application, so a test asks for its own. */
    public List<Reported> of(Joi joi) {
        return reported.stream().filter(event -> Objects.equals(event.joi(), joi.getId())).toList();
    }
}
