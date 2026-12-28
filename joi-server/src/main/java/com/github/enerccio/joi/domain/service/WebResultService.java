package com.github.enerccio.joi.domain.service;

import com.github.enerccio.joi.domain.collections.WebResultKind;
import com.github.enerccio.joi.domain.model.impl.Joi;
import com.github.enerccio.joi.domain.model.impl.WebResult;
import com.github.enerccio.joi.domain.repository.WebResultRepository;
import com.github.enerccio.llm.commons.domain.service.ExtendableService;

import java.util.List;

/**
 * What her searches, pages and tasks brought back from the web: a cache while a result is fresh, and what she reads again by its
 * reference ({@code r<id>}) when her history shows only a note of it.
 */
public interface WebResultService extends ExtendableService<WebResult, WebResultRepository> {

    /** How long a result is kept at all, in days; older ones are removed when a new one is kept. */
    int KEPT_DAYS = 30;

    /** Hers of the kind and key kept in the last minutes, null for none (or minutes 0: no cache). */
    WebResult fresh(Joi joi, WebResultKind kind, String cacheKey, int minutes) throws Exception;

    /** Keeps a new one (and removes hers older than {@link #KEPT_DAYS}). */
    WebResult keep(Joi joi, WebResultKind kind, String cacheKey, String label, String content) throws Exception;

    /** Hers by its reference ({@code r12}, {@code 12}), null for none. */
    WebResult byReference(Joi joi, String reference) throws Exception;

    /** Her newest ones, newest first. */
    List<WebResult> latest(Joi joi, int count) throws Exception;
}
