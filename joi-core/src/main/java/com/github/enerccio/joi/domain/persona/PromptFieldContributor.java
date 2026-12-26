package com.github.enerccio.joi.domain.persona;

import java.util.List;

/**
 * Adds prompt templates of the application to the core's ({@link JoiPromptField}): a bean of this type is found by {@link PromptFields}, so
 * both Templates tabs show them and the user can change them.
 */
public interface PromptFieldContributor {

    /** Its templates, the same ones each time. */
    List<PromptField> promptFields();
}
