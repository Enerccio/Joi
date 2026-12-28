package com.github.enerccio.joi.domain.service.impl;

import com.github.enerccio.joi.domain.model.impl.ChatMessage;
import com.github.enerccio.joi.domain.model.impl.Joi;
import com.github.enerccio.joi.domain.model.impl.QueuedEvent;
import com.github.enerccio.joi.domain.repository.QueuedEventRepository;
import com.github.enerccio.joi.domain.service.JoiService;
import com.github.enerccio.joi.domain.service.QueuedEventService;
import com.github.enerccio.llm.commons.domain.service.impl.ExtendableServiceImpl;
import com.github.enerccio.llm.commons.domain.traits.CommonTx;
import com.github.enerccio.llm.commons.domain.traits.CommonTxReadOnly;

import org.springframework.beans.factory.annotation.Autowired;

import java.util.List;

public class QueuedEventServiceImpl extends ExtendableServiceImpl<QueuedEvent, QueuedEventRepository> implements QueuedEventService {

    @Autowired
    private JoiService joiService;

    /** The assistant as stored, when she is the current user's, else null. */
    private Joi owned(Joi joi) throws Exception {
        return joi == null || joi.getUuid() == null ? null : joiService.findForUser(joi.getUuid());
    }

    @Override
    @CommonTxReadOnly
    public List<QueuedEvent> findUpcoming(Joi joi) throws Exception {
        Joi stored = owned(joi);
        return stored == null ? List.of() : getRepository().findWaiting(stored);
    }

    @Override
    @CommonTx
    public boolean deleteUpcoming(Joi joi, String uuid) throws Exception {
        Joi stored = owned(joi);
        Long id = stored == null || uuid == null ? null : find(uuid);
        QueuedEvent event = id == null ? null : find(id);
        if (event == null || event.isDeleted() || event.isHandled() || event.getJoi() == null || !event.getJoi().getId().equals(stored.getId())) {
            return false;
        }
        delete(event, false);
        return true;
    }

    @Override
    @CommonTxReadOnly
    public List<QueuedEvent> findWaiting(Joi joi) throws Exception {
        return getRepository().findWaiting(joi);
    }

    @Override
    @CommonTx
    public QueuedEvent markDelivered(QueuedEvent event, ChatMessage message) throws Exception {
        event.setDeliveredIn(message);
        event.setHandled(true);
        return save(event);
    }

    @Override
    @CommonTx
    public void waitAgain(List<Long> ids) throws Exception {
        for (Long id : ids) {
            QueuedEvent event = find(id);
            if (event != null && !event.isDeleted()) {
                event.setHandled(false);
                event.setDeliveredIn(null);
                save(event);
            }
        }
    }
}
