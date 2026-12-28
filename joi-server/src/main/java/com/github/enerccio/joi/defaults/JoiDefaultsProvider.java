package com.github.enerccio.joi.defaults;

import com.github.enerccio.llm.commons.loc.Language;

/** Joi's defaults: {@link JoiDefaults} as they are, in English for every prompt language. */
public class JoiDefaultsProvider implements DefaultsProvider {

    private static final JoiDefaults ENGLISH = new JoiDefaults();

    @Override
    public JoiDefaults forLanguage(Language language) {
        return ENGLISH;
    }
}
