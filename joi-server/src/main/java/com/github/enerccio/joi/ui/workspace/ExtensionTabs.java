package com.github.enerccio.joi.ui.workspace;

import com.github.enerccio.joi.domain.extensions.JoiExtensions;
import com.github.enerccio.joi.ui.tabs.CoreTab;
import com.github.enerccio.joi.ui.tabs.WorkspaceContributor;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.List;

/**
 * The tabs Joi's extensions add to the workspace: those of the extensions that are loaded when it opens; one loaded later shows in the next
 * workspace.
 */
public class ExtensionTabs implements WorkspaceContributor {

    @Autowired
    private JoiExtensions extensions;

    /** After the user's settings, the last tab of the core. */
    @Override
    public int order() {
        return CoreTab.WORKSPACE_SETTINGS.order() + 100;
    }

    @Override
    public List<Tab> tabs() {
        return extensions.parts().stream()
                .map(extension -> new Tab(extension.key(), PartIcon.EXTENSION, extension.part().caption(), new ExtensionTab(extension.part())))
                .toList();
    }
}
