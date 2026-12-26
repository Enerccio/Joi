package com.github.enerccio.joi.ui.tabs;

import com.github.enerccio.llm.commons.loc.LocalizationKey;
import com.vaadin.flow.component.Component;

import java.util.List;
import java.util.function.Supplier;

/**
 * Adds tabs to the administration and to User Settings. Every bean of this type is asked each time one of them is built
 * ({@link TabContributors}).
 */
public interface SettingsTabContributor {

    /** The content of a tab. It stores what is changed in it at once: the Save of User Settings is not for it. */
    interface Panel {

        /** Builds the content, once. */
        Component create() throws Exception;

        /** Shows what is stored now: with the rest of the administration; in User Settings each time the tab is selected. */
        void refresh() throws Exception;
    }

    /**
     * A tab of the settings.
     *
     * @param place {@link TabPlace#ADMIN} or {@link TabPlace#USER_SETTINGS}
     * @param order its place among the tabs ({@link CoreTab} has the core's); no two tabs have the same one (the server does not start)
     * @param panel makes the content
     */
    record Tab(TabPlace place, int order, LocalizationKey caption, Supplier<Panel> panel) {
    }

    /** Its tabs, the same ones each time. */
    List<Tab> settingsTabs();
}
