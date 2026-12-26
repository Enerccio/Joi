package com.github.enerccio.joi.ui.main;

import com.github.enerccio.joi.domain.tools.ToolScope;
import com.github.enerccio.joi.loc.A_L;
import com.github.enerccio.joi.ui.dialogs.joi.JoiEventsPart;
import com.github.enerccio.joi.ui.dialogs.joi.JoiFilesPart;
import com.github.enerccio.joi.ui.dialogs.joi.JoiProfilesPart;
import com.github.enerccio.joi.ui.dialogs.joi.JoiTasksPart;
import com.github.enerccio.joi.ui.tabs.CoreTab;
import com.github.enerccio.joi.ui.tabs.JoiDialogContributor;
import com.github.enerccio.joi.ui.settings.PhoneReturnField;
import com.github.enerccio.joi.ui.settings.FileOfferFields;
import com.github.enerccio.joi.ui.tabs.SettingsFieldsContributor;
import com.github.enerccio.joi.ui.tabs.SettingsTabContributor;
import com.github.enerccio.joi.ui.tabs.TabPlace;
import com.github.enerccio.joi.ui.tools.ToolsPanel;

import java.util.List;

/**
 * The tabs the assistant adds to the core's, with their numbers among them ({@link CoreTab}): in her dialog her profiles with the nodes in
 * them, her tasks, her upcoming events and the files of her workspace; in the administration and in User Settings the tools. And the fields
 * it adds to the core's settings: how long an offered file can be downloaded, the time a phone may be away.
 */
public class AssistantTabs implements JoiDialogContributor, SettingsTabContributor, SettingsFieldsContributor {

    /** Between her bodies and her animations. */
    private static final int DIALOG_PROFILES = 300;
    private static final int DIALOG_TASKS = 900;
    private static final int DIALOG_EVENTS = 1000;
    private static final int DIALOG_FILES = 1100;
    /** Before the extensions, in both. */
    private static final int ADMIN_TOOLS = 500;
    private static final int SETTINGS_TOOLS = 600;

    @Override
    public List<JoiDialogContributor.Tab> dialogTabs() {
        return List.of(new JoiDialogContributor.Tab(DIALOG_PROFILES, dialog -> new JoiProfilesPart(dialog.getBodiesPart())),
                new JoiDialogContributor.Tab(DIALOG_TASKS, _ -> new JoiTasksPart()),
                new JoiDialogContributor.Tab(DIALOG_EVENTS, _ -> new JoiEventsPart()),
                new JoiDialogContributor.Tab(DIALOG_FILES, _ -> new JoiFilesPart()));
    }

    @Override
    public List<SettingsTabContributor.Tab> settingsTabs() {
        return List.of(new SettingsTabContributor.Tab(TabPlace.ADMIN, ADMIN_TOOLS, A_L.LABEL_TOOLS, () -> new ToolsPanel(ToolScope.APP)),
                new SettingsTabContributor.Tab(TabPlace.USER_SETTINGS, SETTINGS_TOOLS, A_L.LABEL_TOOLS, () -> new ToolsPanel(ToolScope.USER)));
    }

    @Override
    public AppFields appFields() {
        return new FileOfferFields();
    }

    @Override
    public UserFields userFields() {
        return new PhoneReturnField();
    }
}
