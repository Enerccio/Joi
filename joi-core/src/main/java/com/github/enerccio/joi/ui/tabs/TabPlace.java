package com.github.enerccio.joi.ui.tabs;

/** Where an application on the core can add tabs of its own. */
public enum TabPlace {
    /** Her dialog ({@link JoiDialogContributor}). */
    JOI_DIALOG,
    /** The page after the login ({@link WorkspaceContributor}). */
    WORKSPACE,
    /** The administration ({@link SettingsTabContributor}). */
    ADMIN,
    /** User Settings ({@link SettingsTabContributor}). */
    USER_SETTINGS
}
