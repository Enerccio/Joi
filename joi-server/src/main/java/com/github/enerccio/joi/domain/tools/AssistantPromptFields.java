package com.github.enerccio.joi.domain.tools;

import com.github.enerccio.joi.domain.persona.PromptField;
import com.github.enerccio.joi.domain.persona.PromptFieldContributor;

import java.util.List;

/** Adds the assistant's prompt templates ({@link AssistantPromptField}) to the core's. */
public class AssistantPromptFields implements PromptFieldContributor {

    @Override
    public List<PromptField> promptFields() {
        return List.of(AssistantPromptField.values());
    }
}
