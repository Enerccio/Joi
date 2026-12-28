package com.github.enerccio.joi.domain.service;

import com.github.enerccio.joi.domain.model.impl.ChatMessage;
import com.github.enerccio.joi.domain.model.impl.Joi;
import com.github.enerccio.joi.domain.model.impl.QueuedEvent;
import com.github.enerccio.joi.domain.repository.QueuedEventRepository;
import com.github.enerccio.llm.commons.domain.service.ExtendableService;

import java.util.List;

/** The events that wait for a connected node. */
public interface QueuedEventService extends ExtendableService<QueuedEvent, QueuedEventRepository> {

    /** The events not handled yet, in the order they happened. */
    List<QueuedEvent> findWaiting(Joi joi) throws Exception;

    /**
     * Her upcoming events: the ones that wait to be told to her at the next connection, in the order she is told them
     * (the oldest first). Empty when she is not the current user's.
     */
    List<QueuedEvent> findUpcoming(Joi joi) throws Exception;

    /**
     * Deletes one of her upcoming events (by its uuid), so she is never told it. False when it is not hers, not the current
     * user's, already told or gone.
     */
    boolean deleteUpcoming(Joi joi, String uuid) throws Exception;

    /** Marks the event as delivered in the message (null: dropped, it no longer matters). */
    QueuedEvent markDelivered(QueuedEvent event, ChatMessage message) throws Exception;

    /** The events wait again: the turn that was to tell her did not (it failed or was stopped). A deleted one stays deleted. */
    void waitAgain(List<Long> ids) throws Exception;
}
