package com.github.enerccio.joi.ui;

/**
 * The CSS classes of the assistant's stylesheet ({@code frontend/styles/assistant-styles.css}): the tools, the tasks, the events and the
 * profiles. The core's are {@link JoiCssStyles}. A constant and its rule are added together.
 */
public final class AssistantCssStyles {

    /** The Events tab: her upcoming events, scrolled. */
    public static final String EVENTS_PANEL = "events-panel";
    public static final String JOI_PROFILES = "joi-profiles";
    /** Administration and User Settings → Tools: the column of the permissions and the web options (scrolls). */
    public static final String TOOLS_PANEL = "tools-panel";
    /** The settings of the extensions on the Tools pages. */
    public static final String EXTENSION_SETTINGS = "extension-settings";
    /** The address of an extension's hook in her dialog (a webhook to paste elsewhere). */
    public static final String EXTENSION_HOOK = "extension-hook";
    /** The rows of the permissions of the tools. */
    public static final String TOOL_PERMISSIONS = "tool-permissions";
    /** The grid of the search sources. */
    public static final String WEB_SOURCES = "web-sources";
    /** What a test of a source or a page found, or why it failed. */
    public static final String TEST_RESULT = "test-result";
    /** The Tasks tab: scrolls when its settings and the grid are taller than the dialog. */
    public static final String TASKS_PANEL = "tasks-panel";
    /** The Tasks tab: what the selected task asked, found and did, under the grid. */
    public static final String TASK_DETAILS = "task-details";
    /** A message of a task's transcript. */
    public static final String TASK_STEP = "task-step";
    /** The line of facts above a task's details: tool, model, when, how long. */
    public static final String TASK_META = "task-meta";
    /** A block of a task's details (what was asked, the result, the error). */
    public static final String TASK_BLOCK = "task-block";
    /** What the task found: the block that stands out. */
    public static final String TASK_RESULT = "task-result";
    /** Why the task failed. */
    public static final String TASK_ERROR = "task-error";
    /** The head of a step of the transcript: its number, model and tokens. */
    public static final String TASK_STEP_HEAD = "task-step-head";

    /** The converter page: its head over the settings and the preview. */
    public static final String CONVERTER_VIEW = "converter-view";

    /** The buttons of the converter page under the state of the conversion. */
    public static final String CONVERTER_ACTIONS = "converter-actions";

    /** The converter page has nothing to preview yet: on a phone the settings take all of it. */
    public static final String CONVERTER_NO_PREVIEW = "converter-no-preview";

    private AssistantCssStyles() {
    }
}
