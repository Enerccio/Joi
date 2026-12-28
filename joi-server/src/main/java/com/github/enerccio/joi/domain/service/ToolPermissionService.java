package com.github.enerccio.joi.domain.service;

import com.github.enerccio.joi.domain.model.impl.Joi;
import com.github.enerccio.joi.domain.model.impl.ToolMetadata;
import com.github.enerccio.joi.domain.tools.ApprovableTool;
import com.github.enerccio.joi.domain.tools.ToolPermission;
import com.github.enerccio.joi.domain.tools.ToolScope;

/**
 * What a server tool is for an assistant: the chain of the assistant, the user and the administrator (see
 * {@code DESIGN.md} → Tool permissions). The value is the first one set along the chain, else the built-in one of the
 * tool; the administrator's is also a ceiling, so what is set below it can only be as strict or stricter. The tool's
 * options follow the chain without the ceiling: the first place that has any. The private mark follows the chain as the
 * permission does ({@link #privacy}).
 */
public interface ToolPermissionService {

    /**
     * How the permission of a tool comes about.
     *
     * @param assistant what the assistant says, null for nothing (or no assistant)
     * @param user      what the user says, null for nothing
     * @param admin     what the administrator says, null for nothing
     * @param value     the first of the three that is set, else the tool's own
     * @param effective what is in force: the value, or the administrator's when that is stricter
     * @param source    where {@code effective} comes from, null for the tool's own
     */
    record Chain(ToolPermission assistant, ToolPermission user, ToolPermission admin, ToolPermission value,
                 ToolPermission effective, ToolScope source) {

        /** Whether the administrator's ceiling made it stricter than what was set below it. */
        public boolean capped() {
            return effective != value;
        }
    }

    /**
     * How a tool comes to be private (offered only in privacy mode): the first mark set along the chain, else not private; the
     * administrator's "private" is also a ceiling, so it is private whatever is set below it.
     *
     * @param assistant what the assistant says, null for nothing (or no assistant)
     * @param user      what the user says, null for nothing
     * @param admin     what the administrator says, null for nothing
     * @param value     the first of the three that is set, else false
     * @param effective what is in force: the value, or private when the administrator says so
     * @param source    where {@code effective} comes from, null for the built-in "not private"
     */
    record Privacy(Boolean assistant, Boolean user, Boolean admin, boolean value, boolean effective, ToolScope source) {

        /** Whether the administrator's mark made it private against what was set below it. */
        public boolean capped() {
            return effective != value;
        }
    }

    /** The options of a tool, and where they came from: {@code metadata} is null (and {@code from} too) for none. */
    record Config(ToolScope from, ToolMetadata metadata) {
    }

    /** The chain of the tool for the assistant; with no assistant (null) its link is left out: the user's own settings page. */
    Chain chain(Joi joi, ApprovableTool tool) throws Exception;

    /** What the tool is for the assistant now. */
    default ToolPermission effective(Joi joi, ApprovableTool tool) throws Exception {
        return chain(joi, tool).effective();
    }

    /** How the tool comes to be private for the assistant; with no assistant (null) its link is left out. */
    Privacy privacy(Joi joi, ApprovableTool tool) throws Exception;

    /** Whether the tool is private for the assistant now. */
    default boolean isPrivate(Joi joi, ApprovableTool tool) throws Exception {
        return privacy(joi, tool).effective();
    }

    /**
     * Whether the tool may be offered in a turn: it is not denied, and it is not private or the turn is private (privacy mode on, so a
     * model marked private: {@code TurnProperties.privateTurn}). A private tool is left out of every other turn, on a private model too:
     * a reply outside privacy mode is public, so what the tool read would reach an external model later.
     */
    default boolean offered(Joi joi, boolean privateTurn, ApprovableTool tool) throws Exception {
        return effective(joi, tool) != ToolPermission.DENY && (privateTurn || !isPrivate(joi, tool));
    }

    /** The options of the tool: the assistant's, else the user's, else the administrator's. */
    Config config(Joi joi, ApprovableTool tool) throws Exception;
}
