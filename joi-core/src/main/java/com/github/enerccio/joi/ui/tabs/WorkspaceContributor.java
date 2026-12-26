package com.github.enerccio.joi.ui.tabs;

import com.github.enerccio.joi.ui.workspace.JoiWorkspace;
import com.github.enerccio.joi.ui.workspace.PartIcon;
import com.github.enerccio.joi.ui.workspace.WorkspacePart;

import java.util.List;

/**
 * Adds tabs to the workspace ({@link JoiWorkspace}). Every bean of this type is asked for each workspace that is opened
 * ({@link TabContributors}). Its tabs may change while the server runs, so they stand together in one place, which is the contributor's.
 */
public interface WorkspaceContributor {

    /**
     * A tab of the workspace.
     *
     * @param key     names it in the stored state of the workspace (what tab was open, what its part remembers): never changes, and is none
     *                of the core's
     * @param caption its caption in the language of the user
     * @param part    its part, a new one for every workspace
     */
    record Tab(String key, PartIcon icon, String caption, WorkspacePart part) {
    }

    /** The place of its tabs among the others ({@link CoreTab} has the core's); no two have the same one (the server does not start). */
    int order();

    /** The tabs to show in a workspace that opens now, in their order. */
    List<Tab> tabs();
}
