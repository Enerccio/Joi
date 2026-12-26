package com.github.enerccio.joi.ui.tabs;

/**
 * The core's own tabs with their numbers in their place. The numbers are 100 apart, so that an application on the core puts its tabs
 * between two of them, or after the last; it keeps its own numbers in a class of its own.
 */
public enum CoreTab {
    DIALOG_ABOUT(TabPlace.JOI_DIALOG, 100),
    DIALOG_BODIES(TabPlace.JOI_DIALOG, 200),
    DIALOG_ANIMATIONS(TabPlace.JOI_DIALOG, 400),
    DIALOG_TEMPLATES(TabPlace.JOI_DIALOG, 500),
    DIALOG_MEMORIES(TabPlace.JOI_DIALOG, 600),
    DIALOG_SUMMARIES(TabPlace.JOI_DIALOG, 700),
    DIALOG_CHATS(TabPlace.JOI_DIALOG, 800),

    WORKSPACE_JOIS(TabPlace.WORKSPACE, 100),
    WORKSPACE_BODIES(TabPlace.WORKSPACE, 200),
    WORKSPACE_ANIMATIONS(TabPlace.WORKSPACE, 300),
    WORKSPACE_ANIMATION_PACKS(TabPlace.WORKSPACE, 400),
    WORKSPACE_MODELS(TabPlace.WORKSPACE, 500),
    WORKSPACE_TRASH(TabPlace.WORKSPACE, 600),
    WORKSPACE_SETTINGS(TabPlace.WORKSPACE, 700),

    ADMIN_USERS(TabPlace.ADMIN, 100),
    ADMIN_GPUS(TabPlace.ADMIN, 200),
    ADMIN_APP_SETTINGS(TabPlace.ADMIN, 300),
    ADMIN_API_ACCESS(TabPlace.ADMIN, 400),
    ADMIN_EXTENSIONS(TabPlace.ADMIN, 600),
    ADMIN_UPDATE(TabPlace.ADMIN, 700),
    ADMIN_JOBS(TabPlace.ADMIN, 800),
    ADMIN_DATABASE_BACKUPS(TabPlace.ADMIN, 900),
    ADMIN_CLEANUP(TabPlace.ADMIN, 1000),
    ADMIN_RESOURCE_FILES(TabPlace.ADMIN, 1100),

    SETTINGS_GENERAL(TabPlace.USER_SETTINGS, 100),
    SETTINGS_PROMPTS(TabPlace.USER_SETTINGS, 200),
    SETTINGS_PERSONALITIES(TabPlace.USER_SETTINGS, 300),
    SETTINGS_MOODS(TabPlace.USER_SETTINGS, 400),
    SETTINGS_ACCESS(TabPlace.USER_SETTINGS, 500),
    SETTINGS_EXTENSIONS(TabPlace.USER_SETTINGS, 700);

    private final TabPlace place;
    private final int order;

    CoreTab(TabPlace place, int order) {
        this.place = place;
        this.order = order;
    }

    public TabPlace place() {
        return place;
    }

    public int order() {
        return order;
    }
}
