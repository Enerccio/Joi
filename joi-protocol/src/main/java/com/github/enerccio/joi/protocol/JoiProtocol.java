package com.github.enerccio.joi.protocol;

/**
 * The version and the paths of Joi's API. It is the core's API ({@link CoreProtocol}, the JAR {@code joi-core-protocol}) and what
 * the assistant adds: tasks, offered files, hooks and the node WebSocket. The JSON Schemas and the descriptions
 * ({@code openapi.yaml}, {@code asyncapi.yaml}) in {@code joi-protocol/}, a folder of both JARs, are the source of truth; the records of
 * {@link com.github.enerccio.joi.protocol.http} and {@link com.github.enerccio.joi.protocol.node} follow them (checked by a test). The login of clients (the OAuth device login,
 * the local token, the pairing link) is the platform's: {@link com.github.enerccio.llm.commons.protocol.auth.AuthProtocol} and the
 * records of its package (the JAR {@code llm-vaadin-commons-protocol}).
 * <p>
 * Versioning: {@code major.minor}. A minor version only adds fields, calls and events; clients ignore what they do not
 * know. A new major version gets a new path ({@code /api/v2}).
 */
public final class JoiProtocol {

    /** The version of the API, one for the core's calls, Joi's and the node WebSocket ({@link #NODE}, since 1.2). */
    public static final String VERSION = CoreProtocol.VERSION;

    /** The version of the node WebSocket. */
    public static final String NODE_VERSION = VERSION;

    /** The calls of the API; {@code GET} of it is the {@link com.github.enerccio.joi.protocol.http.ServerInfo} and needs no auth. */
    public static final String API = CoreProtocol.API;

    /**
     * The node WebSocket: {@code GET} with {@code Upgrade: websocket}, authenticated as the API (or by
     * {@link com.github.enerccio.joi.protocol.node.Hello#token()}); its messages are
     * {@link com.github.enerccio.joi.protocol.node.Frame}s.
     */
    public static final String NODE = API + "/node";

    /** The media type of a streamed chat (server-sent events). */
    public static final String EVENT_STREAM = CoreProtocol.EVENT_STREAM;

    private JoiProtocol() {
    }
}
