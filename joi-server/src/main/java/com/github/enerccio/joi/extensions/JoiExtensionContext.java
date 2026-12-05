package com.github.enerccio.joi.extensions;

import com.github.enerccio.joi.domain.chat.turn.TurnEvent;
import com.github.enerccio.joi.domain.chat.turn.TurnEvents;
import com.github.enerccio.joi.domain.model.impl.Joi;
import org.slf4j.Logger;

/**
 * What a {@link JoiExtension} may do to Joi: look up the server's services, and add things that go away with the extension (when it
 * is unloaded, stopped, replaced, or the server stops, what it registered here is removed: it needs no clean up of its own).
 */
public interface JoiExtensionContext {

    /** The symbolic name of the extension's bundle: who the registrations are of. */
    String owner();

    /** The logger of the extension: its own log file in the extensions folder (Administration → Extensions → Log). */
    Logger log();

    /**
     * A service or a repository of the server, for example {@code ChatService}, {@code JoiService}, {@code MemoryService}. Services
     * check their user as usual: call them in a request scope of a user (a turn, a page).
     *
     * @throws IllegalArgumentException when the server has no such bean
     */
    <T> T bean(Class<T> type);

    /** Offers functions to her turns, see {@link ToolProvider}; {@link ToolProvider#withTurn} for functions that need the turn (her images). */
    void offerTools(ToolProvider provider);

    /**
     * The functions of this extension whose calls and results stay in her history: her later prompts give them again, so she can go on
     * from what she read (a part of a book, a file). Off for any other function: what only does something (plays, switches, notifies) is
     * left out of her history. Call it once, as for {@link #offerTools}; the choice is stored with each call.
     */
    void keepResults(String... functions);

    /** Adds a tab to the workspace, see {@link ExtensionPart}. */
    void addWorkspacePart(ExtensionPart part);

    /**
     * Listens to an event of every turn of every assistant, see {@link TurnEvent}: the same hook the server's own steps use to change
     * the prompt, the reply or the tools of a turn.
     */
    void onTurnEvent(TurnEvents event, TurnEvent listener);

    /**
     * Puts a function of the extension under the chain of permissions (see {@link ExtensionTool}): it is on the Tools pages and in her
     * Tasks tab, and a function of a {@link ToolProvider} of that name is offered only when the chain allows it. A name declared twice
     * (here or by another extension, or a tool of the server) is refused.
     *
     * @throws IllegalArgumentException when the name is taken
     */
    void declareTool(ExtensionTool tool);

    /**
     * Offers a function to her turns that runs as a task, see {@link ExtensionTask}; its tool is declared with it.
     *
     * @throws IllegalArgumentException when the name is taken
     */
    void offerTask(ExtensionTask task);

    /**
     * Asks for settings (an address, a key...), shown on the Tools pages of the administrator and the user, see
     * {@link ExtensionSettings}. Once per extension: a second call replaces the first.
     */
    void declareSettings(ExtensionSettings settings);

    /**
     * Adds an address that another application calls (a webhook), one per assistant, see {@link ExtensionHook}. Its address is shown with
     * the extension's settings in her dialog, so an extension with a hook declares settings too (the secret it checks calls with).
     *
     * @throws IllegalArgumentException when the name is not {@link ExtensionHook#NAME} or the extension has a hook of that name
     */
    void addHook(ExtensionHook hook);

    /**
     * The path of the assistant's address of the hook, after the server's address: {@code /api/v1/hooks/<extension>/<name>/<her uuid>}.
     */
    String hookPath(Joi joi, String name);

    /**
     * The extension's settings in force for the assistant: hers (her dialog → Tasks → Extension settings), else the user's, else the
     * administrator's, each value apart (null: the user's, else the administrator's). Call it in the request scope
     * of a user (a turn, a task, a page): the user's place is the current user's.
     */
    ExtensionConfig settings(Joi joi) throws Exception;

    /**
     * Runs work in the request scope of the user the assistant belongs to: what the services need when the extension acts on its own
     * (a timer of its own, a thread), not in a turn or a page. Called within another scope, that scope is current again afterwards.
     *
     * @throws IllegalStateException when her user is gone
     */
    <T> T asUserOf(Joi joi, java.util.concurrent.Callable<T> work) throws Exception;

    /**
     * The extension's own data on the assistant (a copy: change it and {@link #saveData save} it), empty when it kept none. Kept in
     * her attributes under the extension's name, so it needs no table, goes with her backups and stays when the extension is unloaded.
     * Call it in the request scope of her user.
     */
    com.google.gson.JsonObject data(Joi joi) throws Exception;

    /** Stores the extension's data on the assistant, see {@link #data}; null or empty removes it. In the request scope of her user. */
    void saveData(Joi joi, com.google.gson.JsonObject data) throws Exception;

    /**
     * Every assistant, of every user, on which the extension keeps data ({@link #saveData}): what an extension that wakes up by itself
     * (an alert at a time) looks at when it is loaded. Not in a request scope.
     */
    java.util.List<Joi> assistantsWithData() throws Exception;

    /**
     * Tells her something the extension saw or was asked to watch for (an alert she set): one event, through a node of hers that is
     * connected now, else kept for when one connects (Joi dialog → Events). The text goes into the template {@code EXTENSION_EVENT}, which
     * marks it as data: write what happened, not what she should do. Call it in the request scope of her user.
     *
     * @param kind    what it is, for the extension (letters, digits, {@code _}): the event's kind is {@code extension.<name>.<kind>}
     * @param payload stored with a queued event; may be null
     * @return true when a node took it now, false when it waits
     */
    boolean tell(Joi joi, String kind, String text, com.google.gson.JsonObject payload) throws Exception;

    /**
     * Sets an alert of hers, as her {@code set_alert} does (see {@code DESIGN.md} → Her alerts): at {@code when} the server calls her
     * function with the arguments and tells her the note and what it answered. For an extension that moves alerts it kept itself over
     * to hers: the function need not be offered now. Call it in the request scope of her user.
     *
     * @param when      a cron expression of five fields, or a time ({@code 18:30}, {@code 2026-12-03T18:00}, {@code 20m})
     * @param function  one of her functions, null for a reminder
     * @param arguments its arguments, null for none
     * @return the id of the alert
     * @throws IllegalArgumentException when the time cannot be read, or she has as many alerts as she may
     */
    String setAlert(Joi joi, String when, String note, String function, com.google.gson.JsonObject arguments) throws Exception;
}
