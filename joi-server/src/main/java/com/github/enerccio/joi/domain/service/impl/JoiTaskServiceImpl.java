package com.github.enerccio.joi.domain.service.impl;

import com.github.enerccio.joi.domain.collections.JoiTaskStatus;
import com.github.enerccio.joi.domain.model.impl.Joi;
import com.github.enerccio.joi.domain.model.impl.JoiTask;
import com.github.enerccio.joi.domain.repository.JoiTaskRepository;
import com.github.enerccio.joi.domain.service.JoiTaskService;
import com.github.enerccio.joi.domain.summary.ConversationHold;
import com.github.enerccio.llm.commons.domain.service.impl.ExtendableServiceImpl;
import com.github.enerccio.llm.commons.domain.traits.CommonTxReadOnly;

import java.util.Collection;
import java.util.List;

public class JoiTaskServiceImpl extends ExtendableServiceImpl<JoiTask, JoiTaskRepository> implements JoiTaskService, ConversationHold {

    @Override
    @CommonTxReadOnly
    public List<JoiTask> findByStatus(Joi joi, Collection<JoiTaskStatus> statuses) throws Exception {
        return getRepository().findByStatus(joi, statuses);
    }

    @Override
    @CommonTxReadOnly
    public List<JoiTask> findOpen(Joi joi) throws Exception {
        return getRepository().findByStatus(joi, List.of(JoiTaskStatus.QUEUED, JoiTaskStatus.RUNNING, JoiTaskStatus.WAITING));
    }

    /** A conversation with an open task is not at its end: the result is told in it. */
    @Override
    @CommonTxReadOnly
    public boolean holds(Joi joi) throws Exception {
        return !findOpen(joi).isEmpty();
    }

    @Override
    @CommonTxReadOnly
    public List<JoiTask> findQueued(Joi joi) throws Exception {
        return getRepository().findByStatus(joi, List.of(JoiTaskStatus.QUEUED));
    }
}
