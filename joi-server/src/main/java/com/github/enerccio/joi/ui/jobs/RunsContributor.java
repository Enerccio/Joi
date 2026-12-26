package com.github.enerccio.joi.ui.jobs;

import com.github.enerccio.joi.domain.model.impl.Joi;

import java.util.Date;
import java.util.List;

/**
 * Adds what an assistant does now beside her turns and her summaries to the list on {@code /jobs} ({@link AssistantsRunsGrid}). The list
 * asks every bean of this type for every assistant, each time it is refreshed (every two seconds, in the administrator's session).
 */
public interface RunsContributor {

    /**
     * One thing she does or that waits.
     *
     * @param what  what it is, in the language of the page
     * @param state whether it runs or waits, and for what
     * @param since when it started, null when it did not yet
     */
    record Run(String what, String state, Date since) {
    }

    /** What the assistant does now, empty for nothing. */
    List<Run> runs(Joi joi) throws Exception;
}
