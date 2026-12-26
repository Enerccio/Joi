package com.github.enerccio.joi.domain.tools;

import com.github.enerccio.joi.domain.chat.turn.CoreToolOrder;
import com.github.enerccio.joi.domain.chat.turn.TurnToolProvider;

/**
 * The places of the assistant's functions among those of a turn ({@link TurnToolProvider#order()}), around the core's
 * ({@link CoreToolOrder}). Never change a number: the functions stand at the start of every prompt, and the model server's cache of all
 * of them would start over.
 */
public final class AssistantToolOrder {

    public static final int NODES = 100;
    public static final int WORKSPACE = 200;
    public static final int EXTENSIONS = 300;
    public static final int EXTENSION_TASKS = 400;
    /** Between the core's memories and its privacy mode. */
    public static final int ALERTS = 1000;
    public static final int WEB_TASKS = 1200;
    public static final int DIRECT_WEB = 1300;
    public static final int WEB_RESULTS = 1400;

    private AssistantToolOrder() {
    }
}
