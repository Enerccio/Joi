package com.github.enerccio.joi.defaults;

import com.github.enerccio.llm.commons.loc.Language;

/** The defaults of the application of the core's tests: {@link JoiDefaults} as they are, in English for every prompt language. */
public class CoreDefaultsProvider implements DefaultsProvider {

    private static final JoiDefaults ENGLISH = new JoiDefaults();

    @Override
    public JoiDefaults forLanguage(Language language) {
        return ENGLISH;
    }
}
