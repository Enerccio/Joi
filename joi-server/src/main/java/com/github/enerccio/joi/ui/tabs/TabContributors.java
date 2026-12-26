package com.github.enerccio.joi.ui.tabs;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** The tabs, and the fields of settings, the application adds to the core's: of every bean of the contributors' types, looked up when a dialog or a page is built. */
public class TabContributors implements SmartInitializingSingleton {

    @Autowired
    private ObjectProvider<JoiDialogContributor> dialog;

    @Autowired
    private ObjectProvider<WorkspaceContributor> workspace;

    @Autowired
    private ObjectProvider<SettingsTabContributor> settings;

    @Autowired
    private ObjectProvider<SettingsFieldsContributor> fields;

    /** Two tabs with one number would stand in the order the beans happen to be made in, or hide each other: the server does not start with them. */
    @Override
    public void afterSingletonsInstantiated() {
        Map<TabPlace, Map<Integer, String>> taken = new EnumMap<>(TabPlace.class);
        for (CoreTab tab : CoreTab.values()) {
            take(taken, tab.place(), tab.order(), "the core's " + tab);
        }
        dialog.forEach(bean -> bean.dialogTabs().forEach(tab -> take(taken, TabPlace.JOI_DIALOG, tab.order(), bean.getClass().getName())));
        workspace.forEach(bean -> take(taken, TabPlace.WORKSPACE, bean.order(), bean.getClass().getName()));
        settings.forEach(bean -> bean.settingsTabs().forEach(tab -> take(taken, tab.place(), tab.order(), bean.getClass().getName())));
    }

    private static void take(Map<TabPlace, Map<Integer, String>> taken, TabPlace place, int order, String who) {
        String other = taken.computeIfAbsent(place, _ -> new HashMap<>()).putIfAbsent(order, who);
        if (other != null) {
            throw new IllegalStateException("Two tabs of " + place + " have the order " + order + ": " + other + " and " + who);
        }
    }

    /** The tabs added to her dialog, in no order. */
    public List<JoiDialogContributor.Tab> dialogTabs() {
        return dialog.stream().flatMap(bean -> bean.dialogTabs().stream()).toList();
    }

    /** Who adds tabs to the workspace, in no order. */
    public List<WorkspaceContributor> workspace() {
        return workspace.stream().toList();
    }

    /** The tabs added to the administration or to User Settings, in no order. */
    public List<SettingsTabContributor.Tab> settingsTabs(TabPlace place) {
        return settings.stream().flatMap(bean -> bean.settingsTabs().stream()).filter(tab -> tab.place() == place).toList();
    }

    /** New fields the application adds to an App settings page, in their order. */
    public List<SettingsFieldsContributor.AppFields> appFields() {
        return fields.orderedStream().map(SettingsFieldsContributor::appFields).toList();
    }

    /** New fields the application adds to the General tab of User Settings, in their order. */
    public List<SettingsFieldsContributor.UserFields> userFields() {
        return fields.orderedStream().map(SettingsFieldsContributor::userFields).toList();
    }
}
