package com.github.enerccio.joi.domain.web;

import com.github.enerccio.joi.domain.documents.DocumentLimit;
import com.github.enerccio.joi.domain.model.impl.Joi;
import com.github.enerccio.joi.domain.service.WebToolSettingsService;
import org.springframework.beans.factory.annotation.Autowired;

/** How much of a document's text is kept: the option of the page reader in force for her. */
public class PageDocumentLimit implements DocumentLimit {

    @Autowired
    private WebToolSettingsService webToolSettings;

    @Override
    public long maxChars(Joi joi) throws Exception {
        return webToolSettings.pages(joi).config().documentMaxChars();
    }
}
