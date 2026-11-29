package com.github.enerccio.joi.domain.tools;

import java.util.Locale;

/**
 * A tool of the server that needs approval: it reaches outside (the web), so the administrator, the user and the
 * assistant each say whether it runs, waits for the user, or never runs (see {@code DESIGN.md} → Tool permissions).
 * Tools that only touch her own things (memory, body) are not here: they always run.
 */
public enum ServerTool implements ApprovableTool {

    /** She searches the web and reads the pages it finds: a task of the stronger model. */
    WEB_SEARCH("web_search", ToolPermission.ASK, "Search the web and read the pages found, with the stronger model"),
    /** She reads a page the user gave her: a task of the stronger model. */
    FETCH_PAGE("fetch_page", ToolPermission.ASK, "Read one page the user named and answer from it, with the stronger model"),
    /**
     * She searches the web and reads pages herself, in her own turn ({@code search_web_now} and {@code read_web_page_now}, one
     * permission): the results are in front of her before she answers. With {@code ASK} the call becomes a task that waits for
     * the user and, approved, does that one search or page and tells her as an event.
     */
    WEB_DIRECT("search_web_now", ToolPermission.ASK, "Search the web and read pages herself, in her own turn");

    private final String function;
    private final ToolPermission fallback;
    private final String description;

    ServerTool(String function, ToolPermission fallback, String description) {
        this.function = function;
        this.fallback = fallback;
        this.description = description;
    }

    @Override
    public String description() {
        return description;
    }

    @Override
    public String function() {
        return function;
    }

    @Override
    public ToolPermission fallback() {
        return fallback;
    }

    /** The tool of a function name, null for none. */
    public static ServerTool of(String function) {
        for (ServerTool tool : values()) {
            if (tool.function.equals(function) || tool.name().equals(function == null ? null : function.toUpperCase(Locale.ROOT))) {
                return tool;
            }
        }
        return null;
    }
}
