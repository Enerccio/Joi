package com.github.enerccio.joi.ui.dialogs.joi;

import com.github.enerccio.joi.domain.model.impl.Joi;
import com.github.enerccio.llm.commons.loc.LocalizationKey;
import com.vaadin.flow.component.Component;

/**
 * A tab of the {@link com.github.enerccio.joi.ui.dialogs.JoiDialog} (after Marginalia's {@code ManuscriptDialogPart}).
 * A part stores its changes as they are made, through the dialog.
 */
public interface JoiDialogPart {

    /** The caption of the tab. */
    LocalizationKey caption();

    /** Builds the content of the tab, once. */
    Component create() throws Exception;

    /** Shows the assistant. */
    void load(Joi joi) throws Exception;

    /** The tab was selected. */
    default void shown() throws Exception {
    }
}
