package com.github.enerccio.joi.domain.chat.turn;

/**
 * The places of the core's own functions among those of a turn ({@link TurnToolProvider#order()}). The core takes 500 to 900 and 1100; an
 * application puts its own before (below 500), between or after them. Never change a number: the functions stand at the start of every
 * prompt, and the model server's cache of all of them would start over.
 */
public final class CoreToolOrder {

    public static final int BODY = 500;
    public static final int ANIMATIONS = 600;
    public static final int MOOD = 700;
    public static final int EXPRESSIONS = 800;
    public static final int MEMORIES = 900;
    public static final int PRIVACY = 1100;

    private CoreToolOrder() {
    }
}
