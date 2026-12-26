package com.github.enerccio.joi.ui.tabs;

import com.github.enerccio.joi.ui.dialogs.JoiDialog;
import com.github.enerccio.joi.ui.dialogs.joi.JoiDialogPart;

import java.util.List;
import java.util.function.Function;

/** Adds tabs to her dialog ({@link JoiDialog}). Every bean of this type is asked each time the dialog is opened ({@link TabContributors}). */
public interface JoiDialogContributor {

    /**
     * A tab of her dialog.
     *
     * @param order its place among the tabs ({@link CoreTab} has the core's); no two tabs have the same one (the server does not start)
     * @param part  makes the part for a dialog; the core's parts are made already ({@link JoiDialog#getBodiesPart})
     */
    record Tab(int order, Function<JoiDialog, JoiDialogPart> part) {
    }

    /** Its tabs, the same ones each time. */
    List<Tab> dialogTabs();
}
