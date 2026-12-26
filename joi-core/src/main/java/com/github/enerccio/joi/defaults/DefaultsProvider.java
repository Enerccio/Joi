package com.github.enerccio.joi.defaults;

import com.github.enerccio.llm.commons.loc.Language;

/**
 * Gives the built-in texts and values of the application, the last link of the chain of a setting: a bean the application on the core
 * registers, asked by {@code PersonaService.defaults()}. An application with other texts (its own master template, personalities, moods,
 * name of a new assistant) gives a subclass of {@link JoiDefaults} of its own.
 */
public interface DefaultsProvider {

    /** The defaults in the prompt language, those of the default language when there are none for it. */
    JoiDefaults forLanguage(Language language);
}
