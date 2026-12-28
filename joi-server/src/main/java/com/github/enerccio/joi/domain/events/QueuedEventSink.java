package com.github.enerccio.joi.domain.events;

import com.github.enerccio.joi.domain.model.impl.QueuedEvent;
import com.github.enerccio.joi.domain.service.NodeService;
import com.github.enerccio.joi.domain.service.QueuedEventService;
import com.github.enerccio.joi.domain.service.impl.NodeServiceImpl;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.Map;

/**
 * The assistant's {@link EventSink}: an event becomes a {@link QueuedEvent}, which waits until a node connects ({@link QueuedEventPlan}).
 * Two kinds are different: a summary is told at once through a node that is connected and only waits when none is, and what is new to her
 * ({@link JoiEvents#BODY_ADDED}) is added to the event of its kind that waits already.
 */
public class QueuedEventSink implements EventSink {

    @Autowired
    private QueuedEventService queuedEventService;

    @Autowired
    private NodeService nodeService;

    @Override
    public CharacterEvent happened(NewEvent event) throws Exception {
        return switch (event.kind()) {
            case JoiEvents.SUMMARY_CREATED ->
                    nodeService.tell(event.joi(), event.text(), NodeServiceImpl.SUMMARY_CREATED) ? null : queue(event);
            case JoiEvents.BODY_ADDED -> appendOrQueue(event);
            default -> queue(event);
        };
    }

    private QueuedEvent queue(NewEvent event) throws Exception {
        QueuedEvent queued = new QueuedEvent();
        queued.setJoi(event.joi());
        queued.setKind(event.kind());
        queued.setOccurredAt(event.at());
        queued.setText(event.text());
        queued.setPayload(event.payload().toString());
        return queuedEventService.save(queued);
    }

    /** The event of the kind that waits for her gets the text added to it (and its payload's lists), else a new one is queued. */
    private QueuedEvent appendOrQueue(NewEvent event) throws Exception {
        QueuedEvent waiting = queuedEventService.findWaiting(event.joi()).stream().filter(other -> event.kind().equals(other.getKind()))
                .reduce((first, second) -> second).orElse(null);
        if (waiting == null) {
            return queue(event);
        }
        waiting.setText(waiting.getText() + "\n" + event.text());
        JsonObject merged = waiting.getPayload() == null ? new JsonObject() : JsonParser.parseString(waiting.getPayload()).getAsJsonObject();
        for (Map.Entry<String, JsonElement> entry : event.payload().entrySet()) {
            if (entry.getValue().isJsonArray() && merged.has(entry.getKey()) && merged.get(entry.getKey()).isJsonArray()) {
                merged.getAsJsonArray(entry.getKey()).addAll(entry.getValue().getAsJsonArray());
            } else {
                merged.add(entry.getKey(), entry.getValue());
            }
        }
        waiting.setPayload(merged.toString());
        return queuedEventService.save(waiting);
    }
}
