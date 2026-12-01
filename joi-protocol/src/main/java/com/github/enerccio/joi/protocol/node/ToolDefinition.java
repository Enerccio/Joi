package com.github.enerccio.joi.protocol.node;

import com.google.gson.JsonObject;

/**
 * A tool of a node.
 *
 * @param name        unique in the node ({@code read_file}); she sees it as {@code <node>__<name>} (model APIs allow no dots in names)
 * @param description what it does, for the model
 * @param parameters  a JSON Schema of the arguments (an object)
 * @param tier        its harness tier
 * @param keepResult  whether her calls of it and what it answers stay in her history (since 1.18), null for no
 * @param privateOnly whether it is offered only in her turns in privacy mode (since 1.20), null for no
 */
public record ToolDefinition(String name, String description, JsonObject parameters, ToolTier tier, Boolean keepResult, Boolean privateOnly) {

    /** A tool whose results are not kept in her history. */
    public ToolDefinition(String name, String description, JsonObject parameters, ToolTier tier) {
        this(name, description, parameters, tier, null, null);
    }

    /** A tool offered to every model. */
    public ToolDefinition(String name, String description, JsonObject parameters, ToolTier tier, Boolean keepResult) {
        this(name, description, parameters, tier, keepResult, null);
    }

    /** The same tool, offered only in privacy mode (or in every turn). */
    public ToolDefinition withPrivateOnly(boolean on) {
        return new ToolDefinition(name, description, parameters, tier, keepResult, on ? Boolean.TRUE : null);
    }

    /** Whether it is offered only in her turns in privacy mode, which run on a model marked private on the server (since 1.20). */
    public boolean isPrivateOnly() {
        return Boolean.TRUE.equals(privateOnly);
    }

    /** Whether what it answers stays in her history. */
    public boolean isKeepResult() {
        return Boolean.TRUE.equals(keepResult);
    }
}
