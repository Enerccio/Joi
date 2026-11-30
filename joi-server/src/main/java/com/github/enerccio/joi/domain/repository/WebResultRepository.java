package com.github.enerccio.joi.domain.repository;

import com.github.enerccio.joi.domain.collections.WebResultKind;
import com.github.enerccio.joi.domain.model.impl.Joi;
import com.github.enerccio.joi.domain.model.impl.WebResult;
import com.github.enerccio.llm.commons.domain.repository.ExtendableRepository;

import java.util.Date;
import java.util.List;

/** What her searches, pages and tasks brought back from the web. */
public interface WebResultRepository extends ExtendableRepository<WebResult> {

    /** The newest of the kind and key kept since then, null for none. */
    WebResult findNewest(Joi joi, WebResultKind kind, String cacheKey, Date since) throws Exception;

    /** Hers with the id, null for none (or another assistant's). */
    WebResult findOf(Joi joi, Long id) throws Exception;

    /** Her newest ones, newest first. */
    List<WebResult> findLatest(Joi joi, int count) throws Exception;

    /** Removes hers kept before then; how many. */
    int deleteBefore(Joi joi, Date before) throws Exception;
}
